import logging

from rest_framework import mixins, viewsets, status
from rest_framework.decorators import action
from rest_framework.exceptions import ValidationError
from rest_framework.response import Response
from rest_framework.permissions import IsAuthenticated, AllowAny, BasePermission
from rest_framework.throttling import AnonRateThrottle, UserRateThrottle
from rest_framework.views import APIView
from decimal import Decimal, InvalidOperation
from django.db import transaction as db_transaction
from django.db.models import Sum, Q
from datetime import date, datetime, timedelta
from collections import defaultdict
from django.utils import timezone
from .account_service import get_default_account
from .importer import StatementError
from .models import Account, Category, Transaction, ImportBatch, ClassificationRule, Alert, Budget, UserConsent, AuditLog
from .serializers import (
    AccountSerializer, CategorySerializer, TransactionSerializer, 
    ImportBatchSerializer, ClassificationRuleSerializer, AlertSerializer, BudgetSerializer,
    SyncTransactionSerializer, RegisterSerializer
)

logger = logging.getLogger('api')


class LoginRateThrottle(AnonRateThrottle):
    """Límite propio para inicio de sesión y registro, separado del resto de llamadas públicas."""
    scope = 'login'


class InsightsThrottle(UserRateThrottle):
    """Límite para las acciones de IA (costosas y sensibles)."""
    scope = 'insights'


def parse_iso_date(value, field):
    """Fecha AAAA-MM-DD o error 400 legible (antes provocaba un error 500)."""
    try:
        return date.fromisoformat(str(value))
    except ValueError:
        raise ValidationError({field: 'Fecha no válida. Usa el formato AAAA-MM-DD.'})


def parse_month(value):
    return parse_iso_date(value, 'month').replace(day=1)


class IsOwner(BasePermission):
    """RGPD: Solo el propietario puede acceder a sus propios datos."""
    def has_object_permission(self, request, view, obj):
        return obj.user == request.user


class RegisterView(APIView):
    """
    Registro de usuario con aceptación obligatoria de T&C.
    POST → Crea usuario, registra consentimiento, devuelve JWT tokens.
    """
    permission_classes = [AllowAny]
    throttle_classes = [LoginRateThrottle]

    def post(self, request):
        serializer = RegisterSerializer(data=request.data)
        if not serializer.is_valid():
            return Response(serializer.errors, status=status.HTTP_400_BAD_REQUEST)

        user = serializer.save()

        # La web usa cookie de sesión HttpOnly; los tokens son para otros clientes.
        from django.contrib.auth import login
        login(request, user, backend='django.contrib.auth.backends.ModelBackend')

        from rest_framework_simplejwt.tokens import RefreshToken
        refresh = RefreshToken.for_user(user)

        # Audit log
        AuditLog.objects.create(
            user=user,
            action='login',
            resource='registration',
            ip_address=_get_client_ip(request),
            details={'method': 'register'}
        )

        logger.info("user_registered", extra={'user_id': user.id, 'username': user.username})

        return Response({
            'access': str(refresh.access_token),
            'refresh': str(refresh),
            'user': {
                'id': user.id,
                'username': user.username,
                'email': user.email,
            }
        }, status=status.HTTP_201_CREATED)



class AccountViewSet(viewsets.ModelViewSet):
    """SECURITY: Filter accounts by authenticated user"""
    serializer_class = AccountSerializer
    permission_classes = [IsAuthenticated]
    
    def get_queryset(self):
        return Account.objects.filter(user=self.request.user)
    
    def perform_create(self, serializer):
        serializer.save(user=self.request.user)


class CategoryViewSet(viewsets.ModelViewSet):
    """SECURITY: Filter categories by authenticated user"""
    serializer_class = CategorySerializer
    permission_classes = [IsAuthenticated]
    
    def get_queryset(self):
        return Category.objects.filter(user=self.request.user)
    
    def perform_create(self, serializer):
        serializer.save(user=self.request.user)

    @action(detail=False, methods=['get'])
    def tree(self, request):
        """Devuelve el árbol jerárquico de categorías (solo nodos raíz con sus subcategorías anidadas)."""
        root_categories = self.get_queryset().filter(parent__isnull=True).prefetch_related('children')
        serializer = self.get_serializer(root_categories, many=True)
        return Response(serializer.data)


class TransactionViewSet(viewsets.ModelViewSet):
    """SECURITY: Filter transactions by authenticated user"""
    serializer_class = TransactionSerializer
    permission_classes = [IsAuthenticated]
    
    def get_queryset(self):
        queryset = Transaction.objects.filter(
            user=self.request.user, is_deleted=False
        ).select_related('category__parent', 'account').prefetch_related('documents')
        
        # Search filter
        search = self.request.query_params.get('search')
        if search:
            queryset = queryset.filter(
                Q(description__icontains=search) |
                Q(raw_data__icontains=search) |
                Q(category__name__icontains=search)
            )

        # Tax year filter
        tax_year = self.request.query_params.get('tax_year')
        if tax_year:
            try:
                yr = int(tax_year)
                queryset = queryset.filter(Q(tax_year=yr) | (Q(tax_year__isnull=True) & Q(date__year=yr)))
            except ValueError:
                pass

        # Deductible filter
        is_deductible = self.request.query_params.get('is_tax_deductible')
        if is_deductible is not None:
            if is_deductible.lower() in ('true', '1'):
                queryset = queryset.filter(Q(is_tax_deductible=True) | Q(category__tax_deductible=True))
            elif is_deductible.lower() in ('false', '0'):
                queryset = queryset.filter(is_tax_deductible=False, category__tax_deductible=False)

        # Has attached document filter
        has_document = self.request.query_params.get('has_document')
        if has_document is not None:
            if has_document.lower() in ('true', '1'):
                queryset = queryset.filter(documents__isnull=False).distinct()
            elif has_document.lower() in ('false', '0'):
                queryset = queryset.filter(documents__isnull=True)

        # Category filter (single or comma-separated)
        category_in = self.request.query_params.get('category_in')
        if category_in:
            cat_ids = [int(cid.strip()) for cid in category_in.split(',') if cid.strip().isdigit()]
            if cat_ids:
                queryset = queryset.filter(category_id__in=cat_ids)

        # Date range
        date_after = self.request.query_params.get('date_after')
        if date_after:
            queryset = queryset.filter(date__gte=parse_iso_date(date_after, 'date_after'))

        date_before = self.request.query_params.get('date_before')
        if date_before:
            queryset = queryset.filter(date__lte=parse_iso_date(date_before, 'date_before'))

        # Amount range
        min_amount = self.request.query_params.get('min_amount')
        if min_amount:
            try:
                queryset = queryset.filter(amount__gte=float(min_amount))
            except ValueError:
                pass

        max_amount = self.request.query_params.get('max_amount')
        if max_amount:
            try:
                queryset = queryset.filter(amount__lte=float(max_amount))
            except ValueError:
                pass

        return queryset
    
    def create(self, request, *args, **kwargs):
        logger.info(
            "transaction_create_attempt",
            extra={
                'user_id': request.user.id,
                'has_category': bool(request.data.get('category')),
                'has_amount': bool(request.data.get('amount')),
            }
        )
        return super().create(request, *args, **kwargs)
    
    def perform_create(self, serializer):
        import uuid
        user = self.request.user
        account = serializer.validated_data.get('account') or get_default_account(user)
        serializer.save(
            user=user, account=account, client_id=f'web_{uuid.uuid4().hex}',
            is_pending=serializer.validated_data.get('category') is None,
        )
    
    def perform_destroy(self, instance):
        instance.is_deleted = True
        instance.deleted_at = timezone.now()
        instance.save(update_fields=['is_deleted', 'deleted_at', 'updated_at'])
        # Sus facturas se conservan, pero dejan de estar vinculadas.
        instance.documents.update(transaction=None, status='unmatched')
        instance.suggested_documents.update(suggested_transaction=None, status='unmatched')
    
    def partial_update(self, request, *args, **kwargs):
        response = super().partial_update(request, *args, **kwargs)
        
        # If category was updated, trigger learning
        if 'category' in request.data and request.data['category']:
            from .services import learn_from_categorization
            learn_from_categorization(kwargs.get('pk'), user=request.user)
            response.data['is_pending'] = False
        
        return response


class TaxViewSet(viewsets.ViewSet):
    """Endpoints para Declaración de la Renta (IRPF), Presets AEAT, Resúmenes y Exportación."""
    permission_classes = [IsAuthenticated]

    @action(detail=False, methods=['get', 'post'])
    def presets(self, request):
        from .tax_service import ensure_system_presets
        from .models import TaxFilterPreset
        from .serializers import TaxFilterPresetSerializer
        
        ensure_system_presets(request.user)

        if request.method == 'GET':
            presets = TaxFilterPreset.objects.filter(
                Q(user=request.user) | Q(is_system_preset=True)
            ).order_by('-is_system_preset', 'name')
            return Response(TaxFilterPresetSerializer(presets, many=True).data)

        elif request.method == 'POST':
            name = request.data.get('name')
            if not name:
                return Response({'error': 'name es obligatorio.'}, status=status.HTTP_400_BAD_REQUEST)
            name = str(name).strip()[:150]
            if TaxFilterPreset.objects.filter(user=request.user, name=name).exists():
                return Response({'error': 'Ya tienes un preset con ese nombre.'}, status=status.HTTP_400_BAD_REQUEST)
            preset = TaxFilterPreset.objects.create(
                user=request.user,
                name=name,
                aeat_box=request.data.get('aeat_box', ''),
                filters=request.data.get('filters', {}),
                is_system_preset=False
            )
            return Response(TaxFilterPresetSerializer(preset).data, status=status.HTTP_201_CREATED)

    @action(detail=True, methods=['delete'])
    def delete_preset(self, request, pk=None):
        from .models import TaxFilterPreset
        try:
            preset = TaxFilterPreset.objects.get(id=pk, user=request.user, is_system_preset=False)
            preset.delete()
            return Response({'status': 'deleted'})
        except TaxFilterPreset.DoesNotExist:
            return Response({'error': 'Preset no encontrado o es del sistema.'}, status=status.HTTP_404_NOT_FOUND)

    @action(detail=False, methods=['get'])
    def summary(self, request):
        from .tax_service import get_tax_summary
        year_str = request.query_params.get('year')
        try:
            year = int(year_str) if year_str else (date.today().year - 1 if date.today().month < 7 else date.today().year)
        except ValueError:
            year = date.today().year

        summary_data = get_tax_summary(request.user, year)
        return Response(summary_data)

    @action(detail=False, methods=['get'])
    def export(self, request):
        from .tax_service import export_tax_excel, export_tax_csv
        from django.http import HttpResponse

        year_str = request.query_params.get('year')
        try:
            year = int(year_str) if year_str else (date.today().year - 1 if date.today().month < 7 else date.today().year)
        except ValueError:
            year = date.today().year

        # 'format' está reservado por DRF para elegir el formato de respuesta y daba 404.
        export_format = request.query_params.get('file_format', 'xlsx').lower()

        if export_format == 'csv':
            csv_buffer = export_tax_csv(request.user, year)
            response = HttpResponse(csv_buffer.getvalue(), content_type='text/csv; charset=utf-8')
            response['Content-Disposition'] = f'attachment; filename="IRPF_Declaracion_Renta_{year}.csv"'
            return response
        else:
            try:
                excel_buffer = export_tax_excel(request.user, year)
                response = HttpResponse(
                    excel_buffer.getvalue(),
                    content_type='application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'
                )
                response['Content-Disposition'] = f'attachment; filename="IRPF_Declaracion_Renta_{year}.xlsx"'
                return response
            except Exception:
                logger.exception('tax_export_failed')
                return Response({'error': 'No se ha podido generar el Excel.'}, status=status.HTTP_500_INTERNAL_SERVER_ERROR)


class ImportBatchViewSet(
    mixins.CreateModelMixin, mixins.ListModelMixin, mixins.RetrieveModelMixin, viewsets.GenericViewSet
):
    """SECURITY: Filter import batches by authenticated user"""
    serializer_class = ImportBatchSerializer
    permission_classes = [IsAuthenticated]
    
    def get_queryset(self):
        return ImportBatch.objects.filter(user=self.request.user)

    def perform_create(self, serializer):
        serializer.save(user=self.request.user)

    @action(detail=True, methods=['post'])
    def process_file(self, request, pk=None):
        from .services import process_import
        batch = self.get_object()
        try:
            return Response({'status': 'processed', **process_import(batch.id)})
        except StatementError as exc:
            return Response({'error': str(exc)}, status=status.HTTP_400_BAD_REQUEST)
        except Exception:
            logger.exception('import_failed')
            return Response(
                {'error': 'No se ha podido procesar el archivo.'}, status=status.HTTP_400_BAD_REQUEST
            )


class ClassificationRuleViewSet(viewsets.ModelViewSet):
    """SECURITY: Filter classification rules by authenticated user"""
    serializer_class = ClassificationRuleSerializer
    permission_classes = [IsAuthenticated]
    
    def get_queryset(self):
        return ClassificationRule.objects.filter(user=self.request.user)
    
    def perform_create(self, serializer):
        serializer.save(user=self.request.user)


class AlertViewSet(viewsets.ModelViewSet):
    """Sistema de alertas con IA insights"""
    serializer_class = AlertSerializer
    permission_classes = [IsAuthenticated]
    
    def get_queryset(self):
        return Alert.objects.filter(user=self.request.user, is_dismissed=False)
    
    def perform_create(self, serializer):
        serializer.save(user=self.request.user)
    
    @action(detail=False, methods=['get'])
    def unread_count(self, request):
        """Obtener número de alertas no leídas"""
        count = self.get_queryset().filter(is_read=False).count()
        return Response({'count': count})
    
    @action(detail=True, methods=['post'])
    def mark_read(self, request, pk=None):
        """Marcar alerta como leída"""
        alert = self.get_object()
        alert.is_read = True
        alert.save()
        return Response({'status': 'marked_read'})
    
    @action(detail=False, methods=['post'])
    def mark_all_read(self, request):
        """Marcar todas las alertas como leídas"""
        self.get_queryset().update(is_read=True)
        return Response({'status': 'all_marked_read'})
    
    @action(detail=True, methods=['post'])
    def dismiss(self, request, pk=None):
        """Descartar alerta"""
        alert = self.get_object()
        alert.is_dismissed = True
        alert.save()
        return Response({'status': 'dismissed'})
    
    @action(detail=False, methods=['post'], throttle_classes=[InsightsThrottle])
    def generate_insights(self, request):
        """Generar nuevos insights con IA"""
        from .insights import create_alerts_from_insights
        try:
            count = create_alerts_from_insights(request.user)
            return Response({'status': 'generated', 'alerts_created': count})
        except Exception:
            logger.exception('insights_failed')
            return Response({'error': 'No se ha podido generar el análisis.'}, status=status.HTTP_400_BAD_REQUEST)


class BudgetViewSet(viewsets.ModelViewSet):
    """Gestión de presupuestos mensuales por categoría"""
    serializer_class = BudgetSerializer
    permission_classes = [IsAuthenticated]
    
    def get_queryset(self):
        queryset = Budget.objects.filter(user=self.request.user).select_related('category')
        # Filter by month if provided
        month = self.request.query_params.get('month')
        if month:
            queryset = queryset.filter(month=parse_month(month))
        return queryset
    
    def perform_create(self, serializer):
        serializer.save(user=self.request.user)
    
    @action(detail=False, methods=['post'])
    def bulk_save(self, request):
        """Guardar múltiples presupuestos de una vez"""
        from .sync_service import save_budget
        budgets_data = request.data.get('budgets', [])
        month = request.data.get('month')

        if not month:
            return Response({'error': 'month is required'}, status=status.HTTP_400_BAD_REQUEST)
        if not isinstance(budgets_data, list):
            raise ValidationError({'budgets': 'Debe ser una lista.'})
        month = parse_month(month)

        # SECURITY: solo categorías del propio usuario. Se valida todo antes de guardar nada.
        own = {c.id: c for c in Category.objects.filter(user=request.user, is_income=False)}
        to_save = []
        for item in budgets_data:
            try:
                category = own[int(item.get('category_id'))]
                amount = Decimal(str(item.get('amount', 0)))
                if not amount.is_finite():
                    raise ValueError
            except (KeyError, TypeError, ValueError, AttributeError, InvalidOperation):
                raise ValidationError({'budgets': 'Categoría o importe no válidos.'})
            to_save.append((category, amount))

        counts = {'created': 0, 'updated': 0, 'deleted': 0}
        with db_transaction.atomic():
            for category, amount in to_save:
                counts[save_budget(request.user, category, month, amount)] += 1
        return Response({'status': 'saved', **counts})

    @action(detail=False, methods=['get'])
    def comparison(self, request):
        """Comparar presupuesto vs gasto real del mes con desglose jerárquico (árbol) y rollup"""
        month_str = request.query_params.get('month')
        if month_str:
            month = parse_month(month_str)
        else:
            today = date.today()
            month = today.replace(day=1)
        
        # Calculate next month boundary
        next_month = (month.replace(day=28) + timedelta(days=4)).replace(day=1)
        
        # All expense transactions for the month
        expense_txs = Transaction.objects.filter(
            user=request.user,
            is_deleted=False,
            type='expense',
            date__gte=month,
            date__lt=next_month
        ).order_by()
        
        # Total real spent for the month across all transactions (avoids double counting)
        total_spent_agg = expense_txs.aggregate(total=Sum('amount'))['total']
        total_spent_global = abs(float(total_spent_agg or 0))
        
        # Spending by category
        spending_records = expense_txs.values('category').annotate(spent=Sum('amount'))
        uncategorized_spent = sum(abs(float(s['spent'])) for s in spending_records if s['category'] is None)
        direct_spending_map = {s['category']: abs(float(s['spent'])) for s in spending_records if s['category'] is not None}
        
        # Budgets for the month
        budgets = Budget.objects.filter(
            user=request.user,
            month=month
        ).select_related('category')
        budget_map = {b.category_id: float(b.amount) for b in budgets}
        
        # Get all expense categories for user
        categories = Category.objects.filter(
            user=request.user,
            is_income=False
        ).select_related('parent')
        
        children_by_parent = defaultdict(list)
        root_categories = []
        
        for cat in categories:
            if cat.parent_id:
                children_by_parent[cat.parent_id].append(cat)
            else:
                root_categories.append(cat)
        
        tree = []
        flat_comparison = []
        
        for root in root_categories:
            root_direct_spent = direct_spending_map.get(root.id, 0.0)
            root_budget = budget_map.get(root.id, 0.0)
            
            children_items = []
            children_spent_sum = 0.0
            children_budget_sum = 0.0
            
            for child in children_by_parent.get(root.id, []):
                child_spent = direct_spending_map.get(child.id, 0.0)
                child_budget = budget_map.get(child.id, 0.0)
                children_spent_sum += child_spent
                children_budget_sum += child_budget
                
                diff = child_budget - child_spent if child_budget > 0 else -child_spent
                child_pct = (child_spent / child_budget * 100) if child_budget > 0 else 0.0
                
                child_item = {
                    'category_id': child.id,
                    'category_name': child.name,
                    'category_color': child.color,
                    'category_icon': child.icon,
                    'parent_id': root.id,
                    'parent_name': root.name,
                    'budgeted': child_budget,
                    'spent': child_spent,
                    'difference': diff,
                    'percentage': child_pct,
                    'percentage_of_parent': 0.0
                }
                children_items.append(child_item)
                
                flat_comparison.append({
                    'category_id': child.id,
                    'category_name': child.name,
                    'category_color': child.color,
                    'category_icon': child.icon,
                    'parent_id': root.id,
                    'parent_name': root.name,
                    'budgeted': child_budget,
                    'spent': child_spent,
                    'difference': diff,
                    'percentage': child_pct,
                    'is_child': True
                })
            
            # Rollup: Root total spent is direct spent on parent + sum of all children's spent
            root_total_spent = root_direct_spent + children_spent_sum
            effective_budget = root_budget if root_budget > 0 else children_budget_sum
            
            for child_item in children_items:
                if root_total_spent > 0:
                    child_item['percentage_of_parent'] = round((child_item['spent'] / root_total_spent) * 100, 1)
                else:
                    child_item['percentage_of_parent'] = 0.0
            
            root_diff = effective_budget - root_total_spent
            root_pct = (root_total_spent / effective_budget * 100) if effective_budget > 0 else 0.0
            
            root_node = {
                'category_id': root.id,
                'category_name': root.name,
                'category_color': root.color,
                'category_icon': root.icon,
                'parent_id': None,
                'budgeted': effective_budget,
                'direct_budgeted': root_budget,
                'children_budgeted': children_budget_sum,
                'spent': root_total_spent,
                'spent_direct': root_direct_spent,
                'children_spent': children_spent_sum,
                'difference': root_diff,
                'percentage': root_pct,
                'has_subcategories': len(children_items) > 0,
                'subcategories': children_items
            }
            tree.append(root_node)
            
            flat_comparison.append({
                'category_id': root.id,
                'category_name': root.name,
                'category_color': root.color,
                'category_icon': root.icon,
                'parent_id': None,
                'budgeted': effective_budget,
                'spent': root_total_spent,
                'difference': root_diff,
                'percentage': root_pct,
                'is_child': False
            })
        
        # Calculate total budgeted as sum of effective budgets of root categories (avoids double counting)
        total_budgeted = sum(r['budgeted'] for r in tree)
        
        return Response({
            'month': month.isoformat(),
            'comparison': tree,
            'tree': tree,
            'flat': flat_comparison,
            'total_budgeted': total_budgeted,
            'total_spent': total_spent_global,
            # Gasto sin categoría: forma parte de total_spent aunque no esté en el árbol.
            'uncategorized_spent': uncategorized_spent,
        })
    
    @action(detail=False, methods=['post'], throttle_classes=[InsightsThrottle])
    def get_advice(self, request):
        """Obtener consejos IA sobre cómo reducir gastos"""
        from .insights import generate_budget_advice
        month_str = request.data.get('month')
        
        if month_str:
            month = parse_month(month_str)
        else:
            today = date.today()
            month = today.replace(day=1)
        
        try:
            advice = generate_budget_advice(request.user, month)
            return Response({'advice': advice})
        except Exception:
            logger.exception('budget_advice_failed')
            return Response({'error': 'No se han podido generar los consejos.'}, status=status.HTTP_400_BAD_REQUEST)


class SyncViewSet(viewsets.ViewSet):
    """
    Mobile sync API - Pull/Push transactions for offline-first mobile app.
    """
    permission_classes = [IsAuthenticated]
    
    @action(detail=False, methods=['get'])
    def status(self, request):
        """Get sync status for the user"""
        transactions_count = Transaction.objects.filter(user=request.user, is_deleted=False).count()
        categories_count = Category.objects.filter(user=request.user).count()
        
        return Response({
            'transactions_count': transactions_count,
            'categories_count': categories_count,
            'server_time': timezone.now().isoformat(),
        })
    
    @action(detail=False, methods=['post'])
    def pull(self, request):
        """
        Pull transactions from server since a given timestamp.
        Used by mobile to get new/updated transactions.
        """
        from .sync_service import SyncError, pull
        try:
            return Response(pull(
                request.user,
                since=request.data.get('since'),
                cursor=request.data.get('cursor'),
                paginate=bool(request.data.get('paginate')),
            ))
        except SyncError as exc:
            return Response({'error': str(exc)}, status=status.HTTP_400_BAD_REQUEST)

    @action(detail=False, methods=['post'])
    def push(self, request):
        """
        Push transactions from mobile to server.
        Creates new transactions or updates existing ones.
        Also accepts deleted_ids and deleted_client_ids for soft deletion.
        """
        from .sync_service import SyncError, push
        try:
            return Response(push(request.user, request.data))
        except SyncError as exc:
            return Response({'error': str(exc)}, status=status.HTTP_400_BAD_REQUEST)


# ==========================================
# RGPD Compliance Views
# ==========================================

def _get_client_ip(request):
    """IP del cliente. Solo se fía de X-Forwarded-For si hay proxies de confianza configurados."""
    return LoginRateThrottle().get_ident(request)


class UserDataView(APIView):
    """
    RGPD Art. 15 (Acceso) + Art. 17 (Supresión) + Art. 20 (Portabilidad).
    GET  → Exportar todos los datos del usuario en JSON.
    DELETE → Borrar cuenta y TODOS los datos permanentemente.
    """
    permission_classes = [IsAuthenticated]

    def get(self, request):
        """Derecho de acceso y portabilidad: exportar todos los datos."""
        from documents.models import Document
        user = request.user

        data = {
            'user': {
                'id': user.id,
                'username': user.username,
                'email': user.email,
                'date_joined': user.date_joined.isoformat(),
                'last_login': user.last_login.isoformat() if user.last_login else None,
            },
            'accounts': list(Account.objects.filter(user=user).values(
                'id', 'name', 'bank_name', 'initial_balance', 'currency', 'created_at'
            )),
            'categories': list(Category.objects.filter(user=user).values(
                'id', 'name', 'color', 'is_income'
            )),
            'documents': list(Document.objects.filter(user=user).values(
                'id', 'file_name', 'file_size', 'mime_type', 'email_subject', 'email_sender', 'created_at'
            )),
            'alerts': list(Alert.objects.filter(user=user).values('type', 'title', 'message', 'created_at')),
            'transactions': list(Transaction.objects.filter(user=user).values(
                'id', 'date', 'description', 'amount', 'type',
                'category__name', 'account__name', 'created_at'
            )),
            'budgets': list(Budget.objects.filter(user=user).values(
                'category__name', 'amount', 'month'
            )),
            'classification_rules': list(ClassificationRule.objects.filter(user=user).values(
                'keyword', 'category__name'
            )),
            'consents': list(UserConsent.objects.filter(user=user).values(
                'consent_type', 'granted', 'timestamp', 'version'
            )),
        }

        # Audit log
        AuditLog.objects.create(
            user=user,
            action='export',
            resource='user_data_complete',
            ip_address=_get_client_ip(request),
            details={'format': 'json', 'record_counts': {
                k: len(v) for k, v in data.items() if isinstance(v, list)
            }}
        )

        logger.info("user_data_export", extra={'user_id': user.id})
        return Response(data)

    def delete(self, request):
        """
        Derecho de supresión: borrar cuenta y TODOS los datos.
        Los consentimientos se conservan anonimizados (prueba legal).
        """
        user = request.user
        user_id = user.id

        # Audit log BEFORE deletion
        AuditLog.objects.create(
            user=None,  # Will be orphaned after deletion (intentional)
            action='delete',
            resource='user_account_complete',
            ip_address=_get_client_ip(request),
            details={'deleted_user_id': user_id}
        )

        # Los archivos se borran antes que los registros: después ya no se sabría cuáles son.
        from documents.models import Document
        from documents.storage import get_storage_manager
        storage = get_storage_manager()
        failed_files = 0
        for document in Document.objects.filter(user=user):
            failed_files += not storage.delete_file(document)
        for batch in ImportBatch.objects.filter(user=user):
            try:
                batch.file.delete(save=False)
            except OSError:
                failed_files += 1
        if failed_files:
            logger.error('user_files_not_deleted user=%s count=%s', user_id, failed_files)

        # Anonimizar consentimientos (prueba legal, sin referencia al usuario)
        UserConsent.objects.filter(user=user).update(user=None)

        # Borrar datos en orden (respeta foreign keys)
        Alert.objects.filter(user=user).delete()
        Budget.objects.filter(user=user).delete()
        Transaction.objects.filter(user=user).delete()
        ClassificationRule.objects.filter(user=user).delete()
        Category.objects.filter(user=user).delete()
        ImportBatch.objects.filter(user=user).delete()
        Account.objects.filter(user=user).delete()

        # Borrar usuario (invalida todos los tokens JWT)
        user.delete()
        from django.contrib.auth import logout
        logout(request)

        logger.info("user_account_deleted", extra={'deleted_user_id': user_id})
        return Response(
            {'message': 'Cuenta y todos los datos eliminados permanentemente.'},
            status=status.HTTP_200_OK
        )


class UserConsentView(APIView):
    """
    RGPD Art. 7: Gestión de consentimientos del usuario.
    GET  → Estado actual de todos los consentimientos.
    POST → Actualizar consentimientos (registra historial auditable).
    """
    permission_classes = [IsAuthenticated]

    def get(self, request):
        """Devuelve estado actual de todos los consentimientos."""
        consents = UserConsent.get_all_consents(request.user)
        return Response({
            'consents': consents,
            'available_types': [
                {
                    'key': key,
                    'label': label,
                    'description': self._get_description(key),
                }
                for key, label in UserConsent.CONSENT_TYPES
            ]
        })

    def post(self, request):
        """
        Actualizar consentimientos. Espera: { "consents": { "ai_processing": true, ... } }
        Cada cambio se registra como entrada independiente para auditoría.
        """
        consents_data = request.data.get('consents', {})
        valid_types = dict(UserConsent.CONSENT_TYPES)
        updated = []

        for consent_type, granted in consents_data.items():
            if consent_type not in valid_types:
                continue

            UserConsent.objects.create(
                user=request.user,
                consent_type=consent_type,
                granted=bool(granted),
            )
            updated.append(consent_type)

        # Audit log
        AuditLog.objects.create(
            user=request.user,
            action='consent_change',
            resource='user_consents',
            ip_address=_get_client_ip(request),
            details={'updated_types': updated}
        )

        logger.info("consent_updated", extra={
            'user_id': request.user.id,
            'types': updated
        })

        return Response({
            'status': 'updated',
            'consents': UserConsent.get_all_consents(request.user)
        })

    @staticmethod
    def _get_description(consent_type: str) -> str:
        descriptions = {
            'ai_processing': 'Permite generar insights, predicciones y recomendaciones '
                             'personalizadas basadas en tus gastos utilizando inteligencia artificial.',
            'external_ai': 'Permite que tus datos anonimizados sean procesados por un proveedor '
                           'de IA externo (ej. OpenAI) para análisis avanzado. Tus datos se '
                           'anonimizan antes del envío.',
            'analytics': 'Permite recopilar datos de uso de la aplicación para mejorar '
                         'la experiencia de usuario.',
            'open_banking': 'Permite leer los movimientos y saldos de los bancos que conectes. '
                            'Se activa al conectar un banco.',
        }
        return descriptions.get(consent_type, '')


class UserProfileInsightsView(APIView):
    """
    RGPD Art. 22: Transparencia sobre decisiones automatizadas y perfilado.
    Informa al usuario sobre qué datos se procesan y cómo.
    """
    permission_classes = [IsAuthenticated]

    def get(self, request):
        consents = UserConsent.get_all_consents(request.user)

        return Response({
            'automated_processing': {
                'description': 'Analizamos tus transacciones para generar insights, '
                               'detectar anomalías de gasto y sugerir presupuestos.',
                'data_used': [
                    'Categoría de gasto',
                    'Importe de transacción',
                    'Fecha de transacción',
                    'Frecuencia de gastos recurrentes',
                ],
                'data_NOT_used': [
                    'Concepto bancario original (se anonimiza antes de enviar a IA)',
                    'Datos de identificación personal',
                    'IBAN o números de cuenta',
                ],
                'purpose': 'Ayudarte a gestionar mejor tus finanzas personales.',
                'impact': 'Te mostramos alertas y recomendaciones. NUNCA se toman '
                          'decisiones que te afecten jurídica o significativamente.',
                'opt_out': 'Puedes desactivar el análisis IA desde Privacidad > Consentimientos.',
                'ai_enabled': consents.get('ai_processing', False),
                'external_ai_enabled': consents.get('external_ai', False),
            }
        })

