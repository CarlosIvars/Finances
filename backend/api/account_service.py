"""Cuenta por defecto de cada usuario."""
from .models import Account

DEFAULT_ACCOUNT_NAME = 'Main Account'


def get_default_account(user) -> Account:
    """Cuenta en la que se guarda lo que llega sin cuenta (gasto rápido, móvil, extractos)."""
    account = Account.objects.filter(user=user, name=DEFAULT_ACCOUNT_NAME).order_by('id').first()
    return account or Account.objects.create(user=user, name=DEFAULT_ACCOUNT_NAME, initial_balance=0)
