"""
Sincronización con la app móvil.

Principios:
- La identidad de un movimiento es su `client_id` (o su id de servidor). Dos movimientos con la
  misma fecha, concepto e importe son dos movimientos.
- El móvil envía `base_updated_at`: la versión del servidor sobre la que editó. Si el servidor
  tiene otra más reciente y los datos difieren, se devuelve un conflicto y no se pisa nada.
"""
from datetime import date, datetime
from decimal import Decimal, InvalidOperation

from django.db import transaction as db_transaction
from django.db.models import Q
from django.utils import timezone
from django.utils.dateparse import parse_date, parse_datetime

from .account_service import get_default_account
from .models import Budget, Category, Transaction
from .serializers import SyncTransactionSerializer

PAGE_SIZE = 500
LEGACY_INITIAL_LIMIT = 2000


class SyncError(ValueError):
    pass


# ---------------------------------------------------------------- pull

def pull(user, since=None, cursor=None, paginate=False) -> dict:
    server_time = timezone.now()
    queryset = Transaction.objects.filter(user=user).select_related('category__parent', 'account')
    if since:
        queryset = queryset.filter(updated_at__gte=_parse_timestamp(since))
    if cursor:
        updated_at, _, last_id = str(cursor).partition('|')
        if not last_id.isdigit():
            raise SyncError('Invalid cursor')
        moment = _parse_timestamp(updated_at)
        queryset = queryset.filter(Q(updated_at__gt=moment) | Q(updated_at=moment, id__gt=int(last_id)))

    limit = PAGE_SIZE if (paginate or since) else LEGACY_INITIAL_LIMIT
    page = list(queryset.order_by('updated_at', 'id')[:limit + 1])
    has_more = len(page) > limit
    page = page[:limit]
    deleted = [tx for tx in page if tx.is_deleted]

    return {
        'transactions': SyncTransactionSerializer(page, many=True).data,
        'deleted_ids': [tx.id for tx in deleted],
        'deleted_client_ids': [tx.client_id for tx in deleted if tx.client_id],
        'categories': _categories(user),
        'budgets': current_budgets(user),
        'server_time': server_time.isoformat(),
        'has_more': has_more,
        'next_cursor': f'{page[-1].updated_at.isoformat()}|{page[-1].id}' if has_more else None,
    }


def _categories(user) -> list:
    return [
        {
            'id': c.id,
            'name': c.name,
            'parent_id': c.parent_id,
            'parent_name': c.parent.name if c.parent else None,
            'color': c.color,
            'icon': c.icon,
            'is_income': c.is_income,
        }
        for c in Category.objects.filter(user=user).select_related('parent')
    ]


def current_budgets(user) -> list:
    """Presupuestos del mes en curso: los mismos que muestra la web."""
    month = date.today().replace(day=1)
    return [
        {
            'category_id': str(b.category_id),
            'category_name': b.category.name,
            'amount': float(b.amount),
            'color': b.category.color,
            'month': b.month.isoformat(),
        }
        for b in Budget.objects.filter(user=user, month=month).select_related('category')
    ]


# ---------------------------------------------------------------- push

def push(user, payload: dict) -> dict:
    items = payload.get('transactions', [])
    if not isinstance(items, list):
        raise SyncError('transactions must be a list')

    _soft_delete(user, payload.get('deleted_ids'), payload.get('deleted_client_ids'))

    created, conflicts, errors = [], [], []
    for item in items:
        try:
            with db_transaction.atomic():
                result, conflict = _push_item(user, item)
            if conflict:
                conflicts.append(conflict)
            else:
                created.append(result)
        except Exception as exc:
            local_id = item.get('local_id') if isinstance(item, dict) else None
            errors.append({'local_id': local_id, 'error': str(exc)})

    _push_budgets(user, payload.get('budgets'))
    return {
        'created': created,
        'conflicts': conflicts,
        'errors': errors,
        'server_time': timezone.now().isoformat(),
    }


def _soft_delete(user, ids, client_ids) -> None:
    ids = ids if isinstance(ids, list) else []
    client_ids = client_ids if isinstance(client_ids, list) else []
    numeric = [int(i) for i in ids if str(i).isdigit()]
    textual = [str(i) for i in [*ids, *client_ids] if i and not str(i).isdigit()]
    textual += [str(i) for i in client_ids if i and str(i).isdigit()]
    now = timezone.now()
    deleted = list(
        Transaction.objects.filter(user=user, is_deleted=False)
        .filter(Q(id__in=numeric) | Q(client_id__in=textual)).values_list('id', flat=True)
    )
    if deleted:
        from documents.models import Document
        Transaction.objects.filter(id__in=deleted).update(is_deleted=True, deleted_at=now, updated_at=now)
        # Las facturas se conservan, pero dejan de estar vinculadas.
        Document.objects.filter(transaction_id__in=deleted).update(transaction=None, status='unmatched')
        Document.objects.filter(suggested_transaction_id__in=deleted).update(
            suggested_transaction=None, status='unmatched'
        )


def _push_item(user, item: dict) -> tuple:
    if not isinstance(item, dict):
        raise SyncError('Invalid transaction')
    client_id = item.get('client_id') or item.get('local_id')
    client_id = str(client_id)[:64] if client_id else None
    category = _own_category(user, item.get('category_id'))
    existing = _find_existing(user, item, client_id)

    if existing is None:
        return _create(user, item, client_id, category), None
    if existing.is_deleted:
        return _ack(item, existing, 'deleted'), None

    changes = _changes(existing, item, category)
    if changes and _changed_since(existing, item.get('base_updated_at')):
        return None, {
            'local_id': item.get('local_id'),
            'server': SyncTransactionSerializer(existing).data,
        }

    if client_id and not existing.client_id:
        changes['client_id'] = client_id
    if item.get('metadata') and not existing.metadata:
        changes['metadata'] = item['metadata']
    if changes:
        for field, value in changes.items():
            setattr(existing, field, value)
        existing.save(update_fields=[*changes, 'updated_at'])
    return _ack(item, existing, 'updated' if changes else 'exists'), None


def _find_existing(user, item, client_id):
    mine = Transaction.objects.filter(user=user).select_related('category__parent')
    server_id = item.get('server_id')
    if server_id and str(server_id).isdigit():
        found = mine.filter(id=int(server_id)).first()
        if found:
            return found
    if client_id:
        return mine.filter(client_id=client_id).first()
    # Clientes sin identificador: única forma de no duplicar en un reintento.
    return mine.filter(
        description=item.get('description', ''), date=item.get('date'), amount=item.get('amount'),
    ).first()


def _changes(existing, item, category) -> dict:
    changes = {}
    description = item.get('description')
    if description and description[:255] != existing.description:
        changes['description'] = description[:255]

    if item.get('amount') is not None:
        kind = existing.type if existing.type == 'transfer' and not item.get('base_updated_at') else None
        amount, kind = _signed_amount(item, kind)
        if amount != existing.amount:
            changes['amount'] = amount
        if kind != existing.type and not (existing.type == 'transfer' and amount == existing.amount):
            changes['type'] = kind

    # Versiones antiguas de la app enviaban como fecha el momento de la descarga. No permitían
    # editarla, así que un cambio de fecha sin `base_updated_at` siempre es un error.
    if item.get('date') and item.get('base_updated_at'):
        day = _parse_day(item['date'])
        if day != existing.date:
            changes['date'] = day

    if category and category.id != existing.category_id:
        changes['category'] = category
        changes['is_pending'] = False
    elif category and existing.is_pending and item.get('base_updated_at'):
        # Confirmado en el móvil: solo envía la categoría cuando ya no está por revisar.
        changes['is_pending'] = False
    return changes


def _create(user, item, client_id, category) -> dict:
    amount, kind = _signed_amount(item)
    tx = Transaction.objects.create(
        user=user,
        account=get_default_account(user),
        category=category,
        client_id=client_id,
        date=_parse_day(item.get('date')),
        description=(item.get('description') or 'Sin concepto')[:255],
        amount=amount,
        type=kind,
        raw_data=_raw_text(item.get('raw_data')),
        metadata=item.get('metadata') or {},
        is_pending=category is None,
    )
    return _ack(item, tx, 'created')


def _ack(item, tx, status) -> dict:
    return {
        'local_id': item.get('local_id'),
        'client_id': tx.client_id,
        'server_id': tx.id,
        'updated_at': tx.updated_at.isoformat(),
        'status': status,
    }


def _push_budgets(user, budgets) -> None:
    if not isinstance(budgets, list):
        return
    month = date.today().replace(day=1)
    for item in budgets:
        if not isinstance(item, dict):
            continue
        category = _own_category(user, item.get('category_id'))
        if category is None and item.get('category_name'):
            category = Category.objects.filter(
                user=user, is_income=False, name__iexact=item['category_name']
            ).first()
        amount = _decimal(item.get('amount'))
        if category is not None and amount is not None:
            save_budget(user, category, month, amount)


def save_budget(user, category, month, amount: Decimal) -> str:
    """Un importe de 0 (o menos) elimina el presupuesto. Devuelve created/updated/deleted."""
    if amount <= 0:
        Budget.objects.filter(user=user, category=category, month=month).delete()
        return 'deleted'
    _, was_created = Budget.objects.update_or_create(
        user=user, category=category, month=month, defaults={'amount': amount}
    )
    return 'created' if was_created else 'updated'


# ---------------------------------------------------------------- utilidades

def _own_category(user, category_id):
    if not category_id or not str(category_id).isdigit():
        return None
    return Category.objects.filter(user=user, id=int(category_id)).first()


def _changed_since(tx, base) -> bool:
    return bool(base) and tx.updated_at > _parse_timestamp(base)


def _parse_timestamp(value) -> datetime:
    try:
        moment = parse_datetime(str(value))
    except ValueError:
        moment = None
    if moment is None:
        raise SyncError('Invalid timestamp format')
    return moment if timezone.is_aware(moment) else timezone.make_aware(moment)


def _parse_day(value) -> date:
    try:
        day = parse_date(str(value)[:10])
    except ValueError:
        day = None
    if day is None:
        raise SyncError('Fecha no válida')
    return day


def _decimal(value):
    try:
        number = Decimal(str(value)).quantize(Decimal('0.01'))
    except (InvalidOperation, TypeError):
        return None
    return number if number.is_finite() else None


def _signed_amount(item, forced_kind=None) -> tuple:
    amount = _decimal(item.get('amount'))
    if not amount:
        raise SyncError('Importe no válido')
    kind = forced_kind or item.get('type')
    if kind == 'income':
        return abs(amount), kind
    if kind == 'expense':
        return -abs(amount), kind
    if kind == 'transfer':
        return amount, kind
    return amount, 'income' if amount > 0 else 'expense'


def _raw_text(raw) -> str:
    if isinstance(raw, dict):
        return str(raw.get('text') or raw.get('raw_text') or '')
    return str(raw or '')
