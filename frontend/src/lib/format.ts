/** Formatos y cálculos comunes. Todas las pantallas muestran importes y fechas igual. */

const money = new Intl.NumberFormat('es-ES', { style: 'currency', currency: 'EUR', useGrouping: 'always' });
const wholeMoney = new Intl.NumberFormat('es-ES', {
    style: 'currency', currency: 'EUR', maximumFractionDigits: 0, useGrouping: 'always',
});

export const formatMoney = (value: number | string): string => money.format(Number(value) || 0);
export const formatMoneyShort = (value: number): string => wholeMoney.format(value);

/** Interpreta 'AAAA-MM-DD' como día local: new Date('2026-12-01') sería el 30 de noviembre en América. */
export function parseDay(value: string): Date {
    const [year, month, day] = value.slice(0, 10).split('-').map(Number);
    return new Date(year, month - 1, day);
}

export function toDayString(date: Date): string {
    const pad = (n: number) => String(n).padStart(2, '0');
    return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`;
}

export const today = (): string => toDayString(new Date());
export const currentMonth = (): string => today().slice(0, 7);

export const formatDay = (value: string): string =>
    parseDay(value).toLocaleDateString('es-ES', { day: 'numeric', month: 'short', year: 'numeric' });

/** 'AAAA-MM' -> 'diciembre de 2026' */
export const formatMonth = (month: string, style: 'long' | 'short' = 'long'): string =>
    parseDay(`${month.slice(0, 7)}-01`).toLocaleDateString('es-ES', { month: style, year: 'numeric' });

/** Admite '12,50', '1.234,56' y '12.50'. Devuelve null si no es un importe. */
export function parseAmount(text: string): number | null {
    const clean = text.replace(/[€\s]/g, '');
    if (!/^\d+([.,]\d+)*$/.test(clean)) return null;
    const lastComma = clean.lastIndexOf(',');
    const lastDot = clean.lastIndexOf('.');
    let normalized: string;
    if (lastComma >= 0 && lastDot >= 0) {
        const decimal = lastComma > lastDot ? ',' : '.';
        const thousands = decimal === ',' ? /\./g : /,/g;
        normalized = clean.replace(thousands, '').replace(decimal, '.');
    } else if (lastComma >= 0) {
        normalized = clean.replace(',', '.');
    } else {
        normalized = /^\d{1,3}(\.\d{3})+$/.test(clean) ? clean.replace(/\./g, '') : clean;
    }
    const value = Number(normalized);
    return Number.isFinite(value) ? Math.round(value * 100) / 100 : null;
}

interface Movement {
    amount: string | number;
    type: string;
}

/** Única definición de ingresos y gastos: los traspasos entre cuentas propias no cuentan. */
export function totals(transactions: Movement[]) {
    let income = 0;
    let expense = 0;
    for (const t of transactions) {
        const amount = Math.abs(Number(t.amount));
        if (t.type === 'income') income += amount;
        else if (t.type === 'expense') expense += amount;
    }
    return { income, expense, balance: income - expense };
}

export const signedAmount = (t: Movement): number => {
    const amount = Math.abs(Number(t.amount));
    if (t.type === 'transfer') return Number(t.amount);
    return t.type === 'income' ? amount : -amount;
};

export const formatSigned = (t: Movement): string => {
    const value = signedAmount(t);
    return `${value > 0 ? '+' : ''}${formatMoney(value)}`;
};
