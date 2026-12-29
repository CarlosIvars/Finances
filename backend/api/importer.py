"""
Lectura de extractos bancarios (.xls, .xlsx y .csv).

Aísla todo lo que depende del formato del banco: codificación, separador, títulos
previos a la tabla, nombres de columna, importes en formato español y fechas con el
día primero. El resto de la app solo ve una lista de `StatementRow`.
"""
import csv
import io
import os
import re
import unicodedata
from dataclasses import dataclass
from datetime import date, datetime
from decimal import Decimal, InvalidOperation
from typing import List, Optional, Tuple

import pandas as pd


class StatementError(ValueError):
    """Error comprensible para el usuario al leer un extracto."""


@dataclass
class StatementRow:
    date: date
    description: str
    amount: Decimal


DATE_COLUMNS = ('FECHA', 'DATE', 'F OPERA', 'F VALOR', 'F CONTABLE')
DESCRIPTION_COLUMNS = ('CONCEPTO', 'DESCRIPCION', 'DESCRIPTION', 'MOVIMIENTO', 'DETALLE', 'COMERCIO')
AMOUNT_COLUMNS = ('IMPORTE', 'AMOUNT', 'CANTIDAD')
DEBIT_COLUMNS = ('CARGO', 'DEBE', 'DEBIT', 'GASTO')
CREDIT_COLUMNS = ('ABONO', 'HABER', 'CREDIT', 'INGRESO')
MAX_HEADER_SCAN = 40


def normalize_text(value) -> str:
    """Mayúsculas, sin tildes ni signos: 'F. Operación' -> 'F OPERACION'."""
    text = unicodedata.normalize('NFKD', str(value))
    text = ''.join(c for c in text if not unicodedata.combining(c)).upper()
    return re.sub(r'[^A-Z0-9]+', ' ', text).strip()


def is_blank(value) -> bool:
    if value is None:
        return True
    if isinstance(value, str):
        return not value.strip()
    return bool(pd.isna(value))


def parse_amount(value) -> Optional[Decimal]:
    """
    Convierte un importe a Decimal. Acepta números y textos en formato español o inglés:
    '-1.234,56 €', '1234,56', '1.234' (mil doscientos), '1,234.56', '12.5', '(20,00)', '20,00-'.
    """
    if is_blank(value) or isinstance(value, bool):
        return None
    if isinstance(value, Decimal):
        return value.quantize(Decimal('0.01'))
    if not isinstance(value, str):
        try:
            return Decimal(str(value)).quantize(Decimal('0.01'))
        except InvalidOperation:
            return None

    text = value.replace('\u2212', '-').replace('\xa0', ' ')
    negative = '-' in text or (text.strip().startswith('(') and text.strip().endswith(')'))
    digits = re.sub(r'[^\d.,]', '', text)
    if not re.search(r'\d', digits):
        return None

    last_comma, last_dot = digits.rfind(','), digits.rfind('.')
    if last_comma >= 0 and last_dot >= 0:
        decimal_sep = ',' if last_comma > last_dot else '.'
    elif last_comma >= 0:
        decimal_sep = ',' if digits.count(',') == 1 else None
    elif last_dot >= 0:
        # Un punto seguido de exactamente tres cifras es separador de miles en España.
        is_thousands = digits.count('.') > 1 or re.fullmatch(r'\d{1,3}\.\d{3}', digits)
        decimal_sep = None if is_thousands else '.'
    else:
        decimal_sep = None

    if decimal_sep:
        whole, _, fraction = digits.rpartition(decimal_sep)
        number = re.sub(r'[.,]', '', whole) + '.' + fraction
    else:
        number = re.sub(r'[.,]', '', digits)
    try:
        result = Decimal(number).quantize(Decimal('0.01'))
    except InvalidOperation:
        return None
    return -result if negative else result


def parse_date(value) -> Optional[date]:
    """Fechas de Excel, ISO (2026-12-05) o españolas con el día primero (05-12-2026)."""
    if is_blank(value):
        return None
    if isinstance(value, datetime):
        return value.date()
    if isinstance(value, date):
        return value
    text = str(value).strip().split(' ')[0].split('T')[0]
    for fmt in ('%Y-%m-%d', '%Y/%m/%d', '%d/%m/%Y', '%d-%m-%Y', '%d.%m.%Y', '%d/%m/%y', '%d-%m-%y', '%d.%m.%y', '%Y%m%d'):
        try:
            return datetime.strptime(text, fmt).date()
        except ValueError:
            continue
    return None


def _read_csv(path: str) -> List[list]:
    with open(path, 'rb') as handle:
        raw = handle.read()
    for encoding in ('utf-8-sig', 'cp1252', 'latin-1'):
        try:
            text = raw.decode(encoding)
            break
        except UnicodeDecodeError:
            continue
    # El separador es el que aparece de forma más consistente en las primeras líneas.
    sample = [line for line in text.splitlines()[:MAX_HEADER_SCAN] if line.strip()]
    separator = max((';', '\t', ',', '|'), key=lambda s: sum(1 for line in sample if line.count(s) >= 2))
    return [row for row in csv.reader(io.StringIO(text), delimiter=separator)]


def _read_rows(path: str) -> List[list]:
    extension = os.path.splitext(path)[1].lower()
    if extension == '.csv':
        return _read_csv(path)
    engine = 'xlrd' if extension == '.xls' else 'openpyxl'
    try:
        frame = pd.read_excel(path, engine=engine, header=None, dtype=object)
    except Exception as exc:
        raise StatementError('No se ha podido abrir el archivo. Comprueba que es un Excel válido.') from exc
    return frame.values.tolist()


def _map_columns(row: list) -> dict:
    columns = {}
    for index, cell in enumerate(row):
        if is_blank(cell):
            continue
        name = normalize_text(cell)
        # Una frase larga es un título, no una cabecera de columna.
        if len(name) > 40:
            continue
        for key, options in (
            ('date', DATE_COLUMNS), ('description', DESCRIPTION_COLUMNS), ('amount', AMOUNT_COLUMNS),
            ('debit', DEBIT_COLUMNS), ('credit', CREDIT_COLUMNS),
        ):
            if key not in columns and any(name.startswith(option) for option in options):
                columns[key] = index
                break
    return columns


def _find_header(rows: List[list]) -> Tuple[int, dict]:
    for index, row in enumerate(rows[:MAX_HEADER_SCAN]):
        columns = _map_columns(row)
        if 'date' in columns and ('amount' in columns or 'debit' in columns or 'credit' in columns):
            return index, columns
    raise StatementError(
        'No se han encontrado las columnas de fecha e importe. '
        'El archivo debe tener una fila de cabecera con, al menos, "Fecha" e "Importe".'
    )


def read_statement(path: str) -> Tuple[List[StatementRow], int]:
    """Devuelve (movimientos, filas con datos que no se han podido interpretar)."""
    rows = _read_rows(path)
    header, columns = _find_header(rows)
    result, unreadable = [], 0

    def cell(row, key):
        position = columns.get(key)
        return row[position] if position is not None and position < len(row) else None

    for row in rows[header + 1:]:
        if all(is_blank(value) for value in row):
            continue
        amount = parse_amount(cell(row, 'amount'))
        if amount is None:
            debit, credit = parse_amount(cell(row, 'debit')), parse_amount(cell(row, 'credit'))
            if debit:
                amount = -abs(debit)
            elif credit:
                amount = abs(credit)
        day = parse_date(cell(row, 'date'))
        if day is None or amount is None:
            unreadable += 1
            continue
        raw_description = cell(row, 'description')
        description = 'Sin concepto' if is_blank(raw_description) else str(raw_description).strip()
        result.append(StatementRow(day, description, amount))
    return result, unreadable
