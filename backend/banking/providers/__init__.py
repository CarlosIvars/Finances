import os

from django.conf import settings

from .base import BankingProvider

class BankingUnavailable(Exception):
    """No hay un proveedor de Open Banking real configurado."""


def is_demo() -> bool:
    return os.environ.get('BANKING_PROVIDER', 'mock').lower() == 'mock'


def get_provider() -> BankingProvider:
    """Devuelve la instancia del proveedor de open banking configurado."""
    provider_name = os.environ.get('BANKING_PROVIDER', 'mock').lower()
    
    if provider_name == 'mock':
        if not settings.BANKING_DEMO_ENABLED:
            raise BankingUnavailable('La conexión con bancos todavía no está disponible.')
        from .mock import MockProvider
        return MockProvider()
    
    # Aquí se podrían añadir más proveedores (ej. 'gocardless', 'saltedge', etc.)
    raise ValueError(f"Proveedor de banking desconocido: {provider_name}")
