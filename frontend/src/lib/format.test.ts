import { describe, expect, it } from 'vitest';
import { formatMoney, formatSigned, parseAmount, parseDay, toDayString, totals } from './format';

const spaces = (text: string) => text.replace(/\u00a0|\u202f/g, ' ');

describe('importes', () => {
    it.each([
        ['12,50', 12.5], ['12.50', 12.5], ['1.234,56', 1234.56], ['1,234.56', 1234.56], ['1.234', 1234],
        ['1234,56 €', 1234.56], ['0,1', 0.1], ['7', 7],
    ])('lee %s', (text, expected) => expect(parseAmount(text)).toBe(expected));

    it.each(['', 'abc', '-5', '1,2,3x', '.', '5,'])('rechaza «%s»', text => expect(parseAmount(text)).toBeNull());

    it('agrupa los miles también con cuatro cifras', () => expect(spaces(formatMoney(1950))).toBe('1.950,00 €'));
    it('pone el signo según el tipo', () => {
        expect(spaces(formatSigned({ amount: '5', type: 'expense' }))).toBe('-5,00 €');
        expect(spaces(formatSigned({ amount: '-5', type: 'income' }))).toBe('+5,00 €');
    });
});

it('los traspasos no son ingresos ni gastos', () => {
    expect(totals([
        { amount: '100', type: 'income' }, { amount: '-30', type: 'expense' }, { amount: '-500', type: 'transfer' },
    ])).toEqual({ income: 100, expense: 30, balance: 70 });
});

it('las fechas no cambian de día por la zona horaria', () => {
    expect(toDayString(parseDay('2026-12-01'))).toBe('2026-12-01');
});
