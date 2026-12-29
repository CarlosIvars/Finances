import re
import unicodedata
from collections import Counter

from django.db import transaction as db_transaction

from .account_service import get_default_account
from .importer import read_statement
from .merchants import categories_by_name, guess_category
from .models import Transaction, ImportBatch, Category, ClassificationRule


def clean_description(text: str) -> str:
    """
    Remove sensitive data from transaction descriptions:
    - Card numbers like "TARJ. 5402XXXXXXXX8016"
    - Reference numbers
    - Other PII patterns
    """
    # Remove card patterns: "TARJ. XXXXXXXXXXXX1234" or similar
    text = re.sub(r'TARJ\.\s*\d{4}X+\d{4}', '', text)
    
    # Remove standalone masked card numbers
    text = re.sub(r'\b\d{4}X+\d{4}\b', '', text)
    
    # Remove reference patterns like "REF: 123456789"
    text = re.sub(r'REF[:\s]*\d+', '', text)
    
    # Clean up extra spaces
    text = re.sub(r'\s+', ' ', text).strip()
    
    return text


def normalize_words(text: str) -> str:
    """Mayúsculas y sin tildes, para comparar comercios: 'Panadería' -> 'PANADERIA'."""
    text = unicodedata.normalize('NFKD', text or '')
    return ''.join(c for c in text if not unicodedata.combining(c)).upper()


def contains_word(text: str, keyword: str) -> bool:
    """True si `keyword` aparece como palabra completa: 'DIA' no está en 'MEDIAMARKT'."""
    keyword = normalize_words(keyword).strip()
    if not keyword:
        return False
    return re.search(rf'(?<![A-Z0-9]){re.escape(keyword)}(?![A-Z0-9])', normalize_words(text)) is not None


# Palabras que aparecen en cualquier movimiento y no identifican al comercio.
STOPWORDS = {
    'COMPRA', 'COMPRAS', 'PAGO', 'PAGOS', 'ADEUDO', 'RECIBO', 'TARJ', 'TARJETA', 'TRANSFER', 'TRANSFERENCIA',
    'VISA', 'MASTERCARD', 'DEBITO', 'CREDITO', 'EUR', 'EUROS', 'COMERCIO', 'BIZUM', 'CARGO', 'ABONO', 'CUENTA',
    'MADRID', 'BARCELONA', 'VALENCIA', 'SEVILLA', 'ALICANTE', 'SPAIN', 'ESPANA', 'SLU', 'SAU', 'CON', 'DEL', 'LOS',
    'LAS', 'POR', 'PARA', 'UNA', 'SIN', 'NUM', 'REF', 'CONCEPTO', 'GASTO', 'RAPIDO', 'BAR', 'RESTAURANTE',
    'CAFETERIA', 'SUPER', 'SUPERMERCADO', 'TIENDA', 'ONLINE', 'INTERNET', 'TPV',
}


def extract_keywords(description: str) -> list:
    """Palabras que identifican al comercio, en el orden en que aparecen."""
    words = re.findall(r'[A-Z]{3,}', normalize_words(description))
    return list(dict.fromkeys(word for word in words if word not in STOPWORDS))


def find_category_by_learning(user, description: str, rules) -> Category:
    """
    1. Reglas del usuario (la palabra clave más específica primero).
    2. Movimientos parecidos que el usuario ya categorizó.
    """
    for rule in sorted(rules, key=lambda rule: len(rule.keyword), reverse=True):
        if contains_word(description, rule.keyword):
            return rule.category

    for keyword in extract_keywords(description):
        candidates = Transaction.objects.filter(
            user=user,
            description__icontains=keyword,
            category__isnull=False,
            is_pending=False,
            is_deleted=False
        ).select_related('category')[:20]
        for similar in candidates:
            if contains_word(similar.description, keyword):
                return similar.category
    return None


def process_import(import_batch_id) -> dict:
    """
    Importa un extracto. Devuelve cuántos movimientos se crean, cuántos ya existían
    y cuántas filas no se han podido leer.
    """
    batch = ImportBatch.objects.get(id=import_batch_id)
    try:
        rows, unreadable = read_statement(batch.file.path)
        with db_transaction.atomic():
            created, duplicates = _store_rows(batch, rows)
            batch.status = 'processed'
            batch.save(update_fields=['status'])
    except Exception:
        batch.status = 'error'
        batch.save(update_fields=['status'])
        raise
    return {
        'transactions_created': created,
        'duplicates_skipped': duplicates,
        'rows_unreadable': unreadable,
    }


def _store_rows(batch, rows) -> tuple:
    account = get_default_account(batch.user)
    rules = list(ClassificationRule.objects.filter(user=batch.user).select_related('category'))
    by_name = categories_by_name(batch.user)
    already_saved = {}
    seen = Counter()
    created = duplicates = 0

    for row in rows:
        if row.amount == 0:
            continue
        description = (clean_description(row.description) or 'Sin concepto')[:255]
        key = (row.date, row.amount, description)

        # Dos cafés iguales el mismo día son dos movimientos: solo se descartan
        # tantas repeticiones como hubiera ya guardadas antes de este archivo.
        if key not in already_saved:
            already_saved[key] = Transaction.objects.filter(
                user=batch.user, date=row.date, amount=row.amount, description=description, is_deleted=False,
            ).count()
        seen[key] += 1
        if seen[key] <= already_saved[key]:
            duplicates += 1
            continue

        is_income = row.amount > 0
        category = find_category_by_learning(batch.user, description, rules)
        # Una regla de gasto no debe categorizar una devolución o un ingreso, ni al revés.
        if category is None or category.is_income != is_income:
            category = guess_category(description, is_income, by_name)
        Transaction.objects.create(
            user=batch.user,
            account=account,
            date=row.date,
            description=description,
            amount=row.amount,
            type='income' if is_income else 'expense',
            raw_data=description,
            import_batch=batch,
            category=category,
            is_pending=category is None,
        )
        created += 1
    return created, duplicates


def learn_from_categorization(transaction_id: int, user=None) -> int:
    """
    Al categorizar a mano, aprende la palabra que identifica al comercio.
    Si ya había una regla para ella, la corrige. No toca movimientos anteriores.
    """
    transactions = Transaction.objects.filter(id=transaction_id)
    if user is not None:
        transactions = transactions.filter(user=user)
    tx = transactions.select_related('category').first()
    if not tx or not tx.category:
        return 0

    Transaction.objects.filter(pk=tx.pk).update(is_pending=False)
    keywords = extract_keywords(tx.description)
    if not keywords:
        return 0
    rule = ClassificationRule.objects.filter(user=tx.user, keyword=keywords[0]).first()
    if rule:
        if rule.category_id != tx.category_id:
            rule.category = tx.category
            rule.save(update_fields=['category'])
        return 0
    ClassificationRule.objects.create(user=tx.user, keyword=keywords[0], category=tx.category)
    return 1
