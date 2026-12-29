"""
Categoría inicial de un movimiento a partir de comercios y conceptos conocidos en España.
Solo se usa si el usuario no tiene una regla propia ni movimientos parecidos.
"""
from typing import Dict, Optional

from .models import Category

# Palabra o frase completa -> (categoría preferida, alternativa)
EXPENSES = {
    'mercadona': ('supermercado', 'alimentación'),
    'carrefour': ('supermercado', 'alimentación'),
    'lidl': ('supermercado', 'alimentación'),
    'dia': ('supermercado', 'alimentación'),
    'eroski': ('supermercado', 'alimentación'),
    'alcampo': ('supermercado', 'alimentación'),
    'consum': ('supermercado', 'alimentación'),
    'supercor': ('supermercado', 'alimentación'),
    'glovo': ('restaurantes', 'alimentación'),
    'just eat': ('restaurantes', 'alimentación'),
    'uber eats': ('restaurantes', 'alimentación'),
    'burger king': ('restaurantes', 'alimentación'),
    'mcdonald': ('restaurantes', 'alimentación'),
    'starbucks': ('restaurantes', 'ocio'),
    'repsol': ('gasolina', 'transporte'),
    'cepsa': ('gasolina', 'transporte'),
    'bp': ('gasolina', 'transporte'),
    'galp': ('gasolina', 'transporte'),
    'shell': ('gasolina', 'transporte'),
    'uber': ('transporte', None),
    'cabify': ('transporte', None),
    'renfe': ('transporte', None),
    'metro': ('transporte', None),
    'zara': ('ropa', None),
    'decathlon': ('ropa', 'ocio'),
    'h&m': ('ropa', None),
    'mango': ('ropa', None),
    'pull&bear': ('ropa', None),
    'massimo dutti': ('ropa', None),
    'bershka': ('ropa', None),
    'stradivarius': ('ropa', None),
    'primark': ('ropa', None),
    'netflix': ('suscripciones', 'ocio'),
    'spotify': ('suscripciones', 'ocio'),
    'hbo': ('suscripciones', 'ocio'),
    'disney': ('suscripciones', 'ocio'),
    'amazon prime': ('suscripciones', 'ocio'),
    'amazon': ('otros gastos', 'hogar'),
    'el corte inglés': ('otros gastos', 'hogar'),
    'ikea': ('hogar', None),
    'leroy merlin': ('hogar', None),
    'iberdrola': ('hogar', None),
    'endesa': ('hogar', None),
    'naturgy': ('hogar', None),
    'vodafone': ('hogar', 'suscripciones'),
    'movistar': ('hogar', 'suscripciones'),
    'orange': ('hogar', 'suscripciones'),
    'aldi': ('supermercado', 'alimentación'),
    'supermercado': ('supermercado', 'alimentación'),
    'panaderia': ('supermercado', 'alimentación'),
    'fruteria': ('supermercado', 'alimentación'),
    'restaurante': ('restaurantes', 'ocio'),
    'cafeteria': ('restaurantes', 'ocio'),
    'pizzeria': ('restaurantes', 'ocio'),
    'kfc': ('restaurantes', 'ocio'),
    'gasolinera': ('gasolina', 'transporte'),
    'parking': ('parking', 'transporte'),
    'peaje': ('transporte', None),
    'taxi': ('transporte', None),
    'emt': ('transporte', None),
    'alsa': ('transporte', None),
    'bolt': ('transporte', None),
    'farmacia': ('salud', None),
    'clinica': ('salud', None),
    'dentista': ('salud', None),
    'hospital': ('salud', None),
    'gimnasio': ('salud', 'ocio'),
    'optica': ('salud', None),
    'alquiler': ('hogar', None),
    'hipoteca': ('hogar', None),
    'comunidad': ('hogar', None),
    'digi': ('hogar', 'suscripciones'),
    'ferreteria': ('hogar', None),
    'dazn': ('suscripciones', 'ocio'),
    'youtube': ('suscripciones', 'ocio'),
    'cine': ('ocio', None),
    'cinesa': ('ocio', None),
    'yelmo': ('ocio', None),
    'universidad': ('educación', None),
    'academia': ('educación', None),
}
INCOME = {
    'nomina': ('nómina', None),
    'nóminas': ('nómina', None),
    'sueldo': ('nómina', None),
    'salario': ('nómina', None),
}


def categories_by_name(user) -> Dict[str, Category]:
    return {category.name.lower(): category for category in Category.objects.filter(user=user)}


def guess_category(text: str, is_income: bool, by_name: Dict[str, Category]) -> Optional[Category]:
    from .services import contains_word
    for keyword, targets in (INCOME if is_income else EXPENSES).items():
        if contains_word(text, keyword):
            for target in targets:
                category = by_name.get(target) if target else None
                if category and category.is_income == is_income:
                    return category
    return None
