"""
Servicio de Insights IA.
Soporta LM Studio (local) y OpenAI por su API compatible, o reglas heurísticas si no hay modelo.
RGPD: Anonimización de datos antes de envío a LLM + verificación de consentimiento.
"""
import logging
import os
import re
from dataclasses import dataclass
from datetime import datetime, timedelta
from decimal import Decimal
from typing import List, Dict, Any

import requests
from django.db.models import Sum, Avg, Count
from django.db.models.functions import TruncMonth
from django.contrib.auth.models import User

from .models import Transaction, Category, Alert, UserConsent

logger = logging.getLogger('api')



def euros(value) -> str:
    """Importe en formato español: 1922.8 -> '1.922,80 €'."""
    return f'{abs(float(value)):,.2f}'.replace(',', '_').replace('.', ',').replace('_', '.') + ' €'


def clean_llm_response(text: str) -> str:
    """
    Limpia la respuesta del LLM eliminando tokens de razonamiento.
    Los modelos como DeepSeek incluyen <think>...</think> que no deben mostrarse.
    """
    # Remove <think>...</think> blocks (including multiline)
    text = re.sub(r'<think>.*?</think>', '', text, flags=re.DOTALL)
    # Remove any remaining opening/closing think tags
    text = re.sub(r'</?think>', '', text)
    # Clean up extra whitespace
    text = re.sub(r'\n{3,}', '\n\n', text)
    return text.strip()


def anonymize_for_llm(text: str) -> str:
    """
    RGPD: Anonimiza descripciones antes de enviarlas al LLM.
    Elimina/reemplaza datos que podrían identificar o revelar datos sensibles.
    """
    # Posibles nombres propios (dos palabras capitalizadas seguidas)
    text = re.sub(r'\b[A-ZÁÉÍÓÚÑ][a-záéíóúñ]+ [A-ZÁÉÍÓÚÑ][a-záéíóúñ]+\b', '[NOMBRE]', text)
    # DNI/NIE
    text = re.sub(r'\b\d{8}[A-Z]\b', '[DOC_ID]', text)
    text = re.sub(r'\b[XYZ]\d{7}[A-Z]\b', '[DOC_ID]', text)
    # Teléfonos (9 dígitos)
    text = re.sub(r'\b\d{9}\b', '[TELÉFONO]', text)
    # Tarjetas de crédito parciales
    text = re.sub(r'\b\d{4}[X*]+\d{4}\b', '[TARJETA]', text)
    # IBAN
    text = re.sub(r'\b[A-Z]{2}\d{2}[\s]?\d{4}[\s]?\d{4}[\s]?\d{4}[\s]?\d{4}[\s]?\d{4}\b', '[IBAN]', text)
    # Patrones sensibles (salud, religión, política)
    text = re.sub(r'(?i)(dr\.|clínica|hospital|farmacia|consultorio|médico)', '[ESTABLECIMIENTO]', text)
    text = re.sub(r'(?i)(sindicato|partido|iglesia|mezquita|templo)', '[ORGANIZACIÓN]', text)
    text = re.sub(r'(?i)(terapia|psicólog|psiquiat|rehabilitación)', '[SERVICIO]', text)
    return text.strip()


def get_spending_summary(user: User, months: int = 2) -> Dict[str, Any]:
    """Obtiene resumen de gastos para análisis IA"""
    today = datetime.now().date()
    # Desde el día 1: con una ventana móvil el mes anterior salía incompleto en la comparación.
    start_date = today.replace(day=1)
    for _ in range(months - 1):
        start_date = (start_date - timedelta(days=1)).replace(day=1)
    
    transactions = Transaction.objects.filter(
        user=user,
        date__gte=start_date,
        type='expense',
        is_deleted=False
    ).order_by()  # Sin el orden por defecto, que rompería las agrupaciones.
    
    # Gastos por categoría
    by_category = transactions.values('category__name', 'category__id').annotate(
        total=Sum('amount'),
        count=Count('id'),
        avg=Avg('amount')
    ).order_by('total')  # Los gastos son negativos: el mayor gasto es el menor número.
    
    # Gastos por mes
    by_month = transactions.annotate(
        month=TruncMonth('date')
    ).values('month').annotate(
        total=Sum('amount')
    ).order_by('month')
    
    # Totales
    total_expense = transactions.aggregate(total=Sum('amount'))['total'] or Decimal('0')
    transaction_count = transactions.count()
    
    # Detectar gastos recurrentes (posibles suscripciones)
    recurring = transactions.values('description').annotate(
        count=Count('id'),
        total=Sum('amount')
    ).filter(count__gte=2).order_by('-count')[:10]
    
    # RGPD: Anonimizar descripciones de recurrentes antes de enviar al LLM
    anonymized_recurring = [
        {
            **r,
            'description': anonymize_for_llm(r['description'])
        }
        for r in recurring
    ]
    
    return {
        'by_category': list(by_category),
        'by_month': list(by_month),
        'total_expense': float(total_expense),
        'transaction_count': transaction_count,
        'recurring': anonymized_recurring,
        'period_days': (today - start_date).days + 1
    }


def detect_anomalies(user: User) -> List[Dict]:
    """Detecta gastos inusuales (>2x del promedio de esa categoría)"""
    anomalies = []
    
    categories = Category.objects.filter(user=user, is_income=False)
    
    for cat in categories:
        transactions = Transaction.objects.filter(user=user, category=cat, type='expense', is_deleted=False)
        if transactions.count() < 3:
            continue
            
        avg_amount = transactions.aggregate(avg=Avg('amount'))['avg']
        if not avg_amount:
            continue
            
        threshold = abs(float(avg_amount)) * 2
        unusual = transactions.filter(amount__lt=-threshold).order_by('amount')[:5]
        
        for tx in unusual[:3]:
            # Get IDs of related transactions for this category
            related_tx_ids = list(transactions.values_list('id', flat=True)[:20])
            anomalies.append({
                'transaction': tx,
                'category': cat.name,
                'category_id': cat.id,
                'amount': float(tx.amount),
                'avg': float(avg_amount),
                'ratio': abs(float(tx.amount) / float(avg_amount)),
                'transaction_ids': related_tx_ids
            })
    
    return sorted(anomalies, key=lambda x: x['ratio'], reverse=True)[:5]


@dataclass
class LLMClient:
    """Cliente mínimo de la API de chat que comparten LM Studio y OpenAI."""
    base_url: str
    api_key: str
    model: str

    def chat(self, system: str, user: str) -> str:
        response = requests.post(
            f'{self.base_url}/chat/completions',
            headers={'Authorization': f'Bearer {self.api_key}'},
            json={
                'model': self.model,
                'temperature': 0.7,
                'messages': [{'role': 'system', 'content': system}, {'role': 'user', 'content': user}],
            },
            timeout=90,
        )
        response.raise_for_status()
        content = clean_llm_response(response.json()['choices'][0]['message']['content'] or '')
        if not content:
            raise ValueError('Respuesta vacía del modelo')
        return content


def fill_prompt(template: str, **values) -> str:
    """
    Sustituye {clave} por su valor. A diferencia de str.format, no falla si el prompt
    (editable desde el admin) contiene otras llaves. Admite {total:.2f}.
    """
    def replace(match):
        key, spec = match.group(1), match.group(2) or ''
        return format(values[key], spec) if key in values else match.group(0)
    return re.sub(r'\{(\w+)(?::([^{}]*))?\}', replace, template)


def get_llm_client():
    """Prioridad: LM Studio (local) > OpenAI > ninguno (heurístico)."""
    lm_studio_url = os.environ.get('LM_STUDIO_URL', 'http://localhost:1234/v1').rstrip('/')
    try:
        if requests.get(f'{lm_studio_url}/models', timeout=2).status_code == 200:
            model = os.environ.get('LM_STUDIO_MODEL', 'deepseek/deepseek-r1-0528-qwen3-8b')
            return LLMClient(lm_studio_url, 'lm-studio', model), 'LM Studio (local)'
    except requests.RequestException:
        pass

    openai_key = os.environ.get('OPENAI_API_KEY')
    if openai_key:
        model = os.environ.get('OPENAI_MODEL', 'gpt-4o-mini')
        return LLMClient('https://api.openai.com/v1', openai_key, model), 'OpenAI'
    return None, 'Heurístico'


def generate_insights_with_ai(user: User) -> List[Dict]:
    """
    Genera insights usando LLM. Returns list of dicts with message and related_data.
    RGPD: Verifica consentimiento antes de procesar.
    """
    # RGPD: Verificar consentimiento para procesamiento IA
    if not UserConsent.has_consent(user, 'ai_processing'):
        return [{
            'message': '🔒 El análisis con IA está desactivado. '
                       'Actívalo desde Privacidad > Consentimientos para recibir insights personalizados.',
            'related_data': {'type': 'consent_required', 'consent_type': 'ai_processing'}
        }]

    llm, provider = get_llm_client()
    
    if not llm:
        return generate_insights_heuristic(user)

    # RGPD: Si el proveedor es externo (OpenAI), verificar consentimiento adicional
    if provider == 'OpenAI' and not UserConsent.has_consent(user, 'external_ai'):
        return [{
            'message': '🔒 Para usar IA avanzada con proveedor externo, '
                       'activa "Procesamiento por IA externa" en Privacidad > Consentimientos.',
            'related_data': {'type': 'consent_required', 'consent_type': 'external_ai'}
        }]    
    summary = get_spending_summary(user)
    
    category_text = "\n".join([
        f"- {c['category__name'] or 'Sin categoría'}: {abs(c['total']):.2f}€ ({c['count']} transacciones)"
        for c in summary['by_category'][:10]
    ])
    
    recurring_text = "\n".join([
        f"- {r['description'][:50]}: {r['count']} veces, total {abs(r['total']):.2f}€"
        for r in summary['recurring'][:5]
    ])
    
    # Professional prompts for financial analysis
    default_system_prompt = """Eres un asesor financiero personal certificado con más de 15 años de experiencia en gestión de finanzas personales.

## Tu Rol
Analizas los datos financieros del usuario para proporcionar insights accionables y personalizados.

## Formato de Respuesta (OBLIGATORIO)
Estructura tu respuesta EXACTAMENTE así:

### 📊 Resumen Ejecutivo
[2-3 líneas con el estado general de las finanzas]

### 🔍 Análisis por Categoría
[Lista las 3 categorías con mayor gasto, indicando si son elevadas]

### ⚠️ Alertas Importantes
[Si hay gastos inusuales, suscripciones duplicadas, o patrones preocupantes]

### 💡 Recomendaciones Concretas
[2-3 acciones específicas que el usuario puede tomar HOY]

### 🎯 Meta Sugerida
[Una meta de ahorro realista para el próximo mes basada en los datos]

## Reglas
- Responde SOLO en español
- Usa emojis para mejorar legibilidad
- Sé constructivo, nunca crítico o condescendiente
- Basa TODAS tus observaciones en los datos proporcionados
- Máximo 350 palabras
- NO inventes datos que no estén en el contexto"""

    default_user_prompt = """## Datos Financieros del Usuario

**Período analizado:** Últimos {days} días
**Total gastado:** {total:.2f}€
**Número de transacciones:** {count}

### Desglose por Categoría:
{categories}

### Gastos Recurrentes Detectados:
{recurring}

---
Por favor, proporciona tu análisis profesional siguiendo el formato especificado."""

    # Try to get custom prompts from DB, fall back to defaults
    from .models import LLMPrompt
    system_prompt = LLMPrompt.get_prompt('insights_system', default_system_prompt)
    user_prompt = LLMPrompt.get_prompt('insights_user', default_user_prompt)
    
    try:
        clean_response = llm.chat(system_prompt, fill_prompt(
            user_prompt,
            days=summary['period_days'],
            total=abs(summary['total_expense']),
            count=summary['transaction_count'],
            categories=category_text or "Sin datos suficientes",
            recurring=recurring_text or "No se detectaron gastos recurrentes",
        ))
        
        # Get top category IDs for related data
        top_categories = [c['category__id'] for c in summary['by_category'][:5] if c['category__id']]
        
        return [{
            'message': f"🤖 *Análisis generado con {provider}*\n\n{clean_response}",
            'related_data': {
                'type': 'general_analysis',
                'category_ids': top_categories,
                'period_days': summary['period_days']
            }
        }]
    except Exception as e:
        logger.warning('llm_failed provider=%s error=%s', provider, type(e).__name__)
        return generate_insights_heuristic(user)


def generate_insights_heuristic(user: User) -> List[Dict]:
    """
    Genera insights usando reglas heurísticas. Returns dicts with related_data.
    """
    insights = []
    summary = get_spending_summary(user)
    
    # Insight 1: Categoría con más gasto
    if summary['by_category']:
        top = summary['by_category'][0]
        cat_id = top.get('category__id')
        # Get transaction IDs for this category
        tx_ids = list(Transaction.objects.filter(
            user=user, 
            category_id=cat_id,
            is_deleted=False
        ).values_list('id', flat=True)[:20]) if cat_id else []
        
        insights.append({
            'message': f"💰 Tu mayor gasto es en **{top['category__name'] or 'Sin categoría'}**: "
                      f"{euros(top['total'])} en {top['count']} transacciones.",
            'related_data': {
                'type': 'top_category',
                'category_id': cat_id,
                'transaction_ids': tx_ids
            }
        })
    
    # Insight 2: Comparar meses
    months = summary['by_month']
    if len(months) >= 2:
        prev = abs(float(months[-2]['total']))
        curr = abs(float(months[-1]['total']))
        diff = curr - prev
        pct = (diff / prev * 100) if prev > 0 else 0
        
        if abs(pct) < 1:
            msg = f"⚖️ Este mes llevas gastado casi lo mismo que en todo el anterior ({euros(curr)} vs {euros(prev)})."
        elif diff > 0:
            msg = f"📈 Este mes llevas gastado un **{pct:.0f}% más** que en todo el anterior ({euros(curr)} vs {euros(prev)})."
        else:
            msg = f"📉 Este mes llevas gastado un **{abs(pct):.0f}% menos** que en todo el anterior ({euros(curr)} vs {euros(prev)})."
        
        insights.append({
            'message': msg,
            'related_data': {
                'type': 'month_comparison',
                'current_month': str(months[-1]['month']),
                'previous_month': str(months[-2]['month'])
            }
        })
    
    # Insight 3: Gastos recurrentes
    if summary['recurring']:
        total_recurring = sum(abs(r['total']) for r in summary['recurring'][:5])
        recurring_descs = [r['description'] for r in summary['recurring'][:5]]
        
        insights.append({
            'message': f"🔄 Tienes gastos recurrentes que suman **{euros(total_recurring)}**. "
                      f"Revisa si todos son necesarios.",
            'related_data': {
                'type': 'recurring',
                'descriptions': recurring_descs
            }
        })
    
    return insights


def create_alerts_from_insights(user: User) -> int:
    """
    Genera alertas basadas en insights con transacciones relacionadas.
    """
    insights = generate_insights_with_ai(user)
    
    created = 0
    for insight in insights:
        Alert.objects.create(
            user=user,
            type='insight',
            icon='💡',
            title='Análisis de tus finanzas',
            message=insight['message'],
            related_data=insight.get('related_data')
        )
        created += 1
    
    # Detectar anomalías con transacciones relacionadas
    for anomaly in detect_anomalies(user)[:2]:
        Alert.objects.create(
            user=user,
            type='anomaly',
            icon='⚠️',
            title=f'Gasto inusual en {anomaly["category"]}',
            message=f'Detectamos un gasto de {euros(anomaly["amount"])}, '
                    f'que es {anomaly["ratio"]:.1f}x tu media de {euros(anomaly["avg"])}.',
            related_data={
                'type': 'anomaly',
                'category_id': anomaly['category_id'],
                'transaction_ids': anomaly['transaction_ids'],
                'anomaly_transaction_id': anomaly['transaction'].id
            }
        )
        created += 1
    
    # Recordatorio de fin de mes
    today = datetime.now()
    last_day = (today.replace(day=28) + timedelta(days=4)).replace(day=1) - timedelta(days=1)
    if today.day >= last_day.day - 2:
        Alert.objects.get_or_create(
            user=user,
            type='reminder',
            title='Fin de mes',
            defaults={
                'icon': '📅',
                'message': '¡Es fin de mes! Recuerda subir tu extracto bancario.',
                'related_data': {'type': 'reminder'}
            }
        )
        created += 1
    
    return created


def spending_by_budget(user, budgets, month) -> Dict[int, float]:
    """Gasto del mes por presupuesto. El de una categoría principal incluye sus subcategorías."""
    next_month = (month.replace(day=28) + timedelta(days=4)).replace(day=1)
    direct = {
        row['category']: abs(float(row['spent']))
        for row in Transaction.objects.filter(
            user=user, type='expense', is_deleted=False, date__gte=month, date__lt=next_month,
        ).order_by().values('category').annotate(spent=Sum('amount'))
    }
    children = {}
    for category_id, parent_id in Category.objects.filter(
        user=user, parent__isnull=False
    ).values_list('id', 'parent_id'):
        children.setdefault(parent_id, []).append(category_id)
    return {
        b.category_id: sum(direct.get(c, 0.0) for c in [b.category_id, *children.get(b.category_id, [])])
        for b in budgets
    }


def generate_budget_advice(user, month) -> str:
    """
    Genera consejos IA sobre cómo reducir gastos basándose en el presupuesto.
    Usa prompts de la base de datos si están configurados.
    RGPD: Verifica consentimiento antes de procesar.
    """
    from .models import Budget, LLMPrompt

    # RGPD: Verificar consentimiento para procesamiento IA
    if not UserConsent.has_consent(user, 'ai_processing'):
        return ('🔒 El análisis con IA está desactivado. '
                'Actívalo desde Privacidad > Consentimientos.')
    
    llm, provider = get_llm_client()
    
    if not llm:
        return generate_budget_advice_heuristic(user, month)
    if provider == 'OpenAI' and not UserConsent.has_consent(user, 'external_ai'):
        return generate_budget_advice_heuristic(user, month)
    
    budgets = Budget.objects.filter(user=user, month=month).select_related('category')
    
    spending_map = spending_by_budget(user, budgets, month)
    
    # Build comparison text
    comparison_text = []
    over_budget = []
    for budget in budgets:
        spent = spending_map.get(budget.category_id, 0)
        diff = float(budget.amount) - spent
        status = "✅ bajo presupuesto" if diff >= 0 else "⚠️ EXCEDIDO"
        comparison_text.append(
            f"- {budget.category.name}: Presupuesto {budget.amount}€, Gastado {spent:.2f}€ → {status}"
        )
        if diff < 0:
            over_budget.append({
                'category': budget.category.name,
                'budgeted': float(budget.amount),
                'spent': spent,
                'excess': abs(diff)
            })
    
    if not comparison_text:
        return "No tienes presupuestos definidos para este mes. ¡Define uno primero!"
    
    # Professional prompts for budget advice
    default_system = """Eres un coach financiero personal especializado en gestión de presupuestos familiares.

## Tu Misión
Ayudar al usuario a optimizar sus gastos y cumplir sus metas de ahorro de forma realista y sostenible.

## Formato de Respuesta (OBLIGATORIO)

### 📊 Estado del Presupuesto
[Resumen en 1-2 líneas: ¿está dentro o fuera del presupuesto? ¿Por cuánto?]

### ⚠️ Categorías Críticas
[Lista las categorías excedidas ordenadas por gravedad, con el % de exceso]

### 💡 Plan de Acción (3 pasos)
1. **Acción inmediata:** [Algo que pueda hacer HOY]
2. **Esta semana:** [Ajuste a implementar en los próximos 7 días]
3. **Para el próximo mes:** [Estrategia preventiva]

### 🎯 Ahorro Potencial
[Calcula cuánto podría ahorrar si implementa las recomendaciones]

## Reglas Importantes
- Responde SOLO en español
- Sé específico: menciona categorías y cantidades exactas
- Prioriza consejos prácticos sobre teóricos
- Nunca juzgues ni critiques los hábitos del usuario
- Máximo 250 palabras
- Usa emojis con moderación para mejorar legibilidad"""

    default_user = """## Mi Presupuesto de {month}

### Comparativa por Categoría:
{comparison}

### Categorías Excedidas:
{over_budget}

---
Necesito un plan concreto para reducir mis gastos y cumplir mi presupuesto el próximo mes."""

    system_prompt = LLMPrompt.get_prompt('budget_advice_system', default_system)
    user_prompt = LLMPrompt.get_prompt('budget_advice_user', default_user)
    
    try:
        over_budget_text = "\n".join([
            f"- {ob['category']}: excedido en {euros(ob['excess'])}"
            for ob in over_budget
        ]) or "Ninguna (¡bien hecho!)"
        
        return llm.chat(system_prompt, fill_prompt(
            user_prompt,
            month=month.strftime('%m/%Y'),
            comparison="\n".join(comparison_text),
            over_budget=over_budget_text,
        ))
    except Exception as e:
        logger.warning('llm_failed provider=%s error=%s', provider, type(e).__name__)
        return generate_budget_advice_heuristic(user, month)


def generate_budget_advice_heuristic(user, month) -> str:
    """Genera consejos heurísticos cuando no hay LLM disponible"""
    from .models import Budget

    budgets = Budget.objects.filter(user=user, month=month).select_related('category')
    
    spending_map = spending_by_budget(user, budgets, month)
    
    over_budget = []
    for budget in budgets:
        spent = spending_map.get(budget.category_id, 0)
        diff = float(budget.amount) - spent
        if diff < 0:
            over_budget.append({
                'category': budget.category.name,
                'excess': abs(diff),
                'percentage': (spent / float(budget.amount) * 100) - 100
            })
    
    if not budgets:
        return 'No tienes presupuestos definidos para este mes. ¡Define uno primero!'

    if not over_budget:
        return "🎉 ¡Excelente! Estás dentro del presupuesto en todas las categorías. ¡Sigue así!"
    
    # Sort by excess amount
    over_budget.sort(key=lambda x: x['excess'], reverse=True)
    
    advice = ["📊 **Análisis de tu presupuesto:**\n"]
    for ob in over_budget[:3]:
        advice.append(f"⚠️ **{ob['category']}**: Excedido en {euros(ob['excess'])} ({ob['percentage']:.0f} % sobre el presupuesto)")
    
    advice.append("\n💡 **Consejos:**")
    advice.append("1. Revisa los gastos de las categorías excedidas")
    advice.append("2. Considera ajustar el presupuesto si es muy restrictivo")
    advice.append("3. Busca alternativas más económicas para tus gastos habituales")
    
    return "\n".join(advice)

