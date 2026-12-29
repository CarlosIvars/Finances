import { useMemo, useState } from 'react';
import { Area, AreaChart, CartesianGrid, ReferenceLine, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts';
import { formatDay, formatMoney, formatMoneyShort, signedAmount, toDayString, today, totals } from '../lib/format';
import type { Transaction } from '../services/api';
import { Card } from '../components/ui/Card';
import { AXIS, TOOLTIP_STYLE } from '../components/ui/chart';
import { PageHeader } from '../components/ui/PageHeader';

type Period = 'all' | '12' | '6' | '3' | '1';
const PERIODS: [Period, string][] = [['1', '1 mes'], ['3', '3 meses'], ['6', '6 meses'], ['12', '1 año'], ['all', 'Todo']];

export function AnalyticsPage({ transactions }: { transactions: Transaction[] }) {
    const [period, setPeriod] = useState<Period>('6');

    const view = useMemo(() => {
        const cutoff = new Date();
        if (period !== 'all') cutoff.setMonth(cutoff.getMonth() - Number(period));
        const from = period === 'all' ? '' : toDayString(cutoff);

        // Los traspasos entre cuentas propias no cambian lo que tienes.
        const sorted = transactions.filter(t => t.type !== 'transfer').sort((a, b) => a.date.localeCompare(b.date));
        const before = sorted.filter(t => t.date < from).reduce((sum, t) => sum + signedAmount(t), 0);
        const inside = sorted.filter(t => t.date >= from);

        const days = new Map<string, number>();
        let balance = before;
        for (const t of inside) {
            balance += signedAmount(t);
            days.set(t.date, balance);
        }
        const points = [...days].map(([date, value]) => ({ date, balance: Math.round(value * 100) / 100 }));
        if (from && points.length > 0 && points[0].date !== from) points.unshift({ date: from, balance: Math.round(before * 100) / 100 });
        if (points.length > 0 && points[points.length - 1].date < today()) points.push({ date: today(), balance: points[points.length - 1].balance });
        const values = points.map(p => p.balance);
        return { points, start: before, end: balance, max: Math.max(before, ...values), min: Math.min(before, ...values), ...totals(inside) };
    }, [transactions, period]);

    const change = view.end - view.start;
    const color = change >= 0 ? '#10b981' : '#ef4444';

    return (
        <div>
            <PageHeader title="Análisis" description="Cómo evoluciona lo que ingresas menos lo que gastas" />
            <div role="group" aria-label="Periodo" className="flex gap-1 mb-6 p-1 w-fit max-w-full overflow-x-auto bg-secondary rounded-xl border border-border/60">
                {PERIODS.map(([id, label]) => (
                    <button
                        key={id}
                        aria-pressed={period === id}
                        onClick={() => setPeriod(id)}
                        className={`px-3 py-2 rounded-lg text-sm font-medium whitespace-nowrap ${period === id ? 'bg-card text-foreground shadow-sm' : 'text-muted-foreground hover:text-foreground'}`}
                    >
                        {label}
                    </button>
                ))}
            </div>

            {view.points.length === 0 ? (
                <Card><p className="py-20 text-center text-muted-foreground">No hay movimientos en este periodo</p></Card>
            ) : (
                <div className="space-y-6">
                    <div className="grid grid-cols-2 lg:grid-cols-4 gap-4">
                        <Metric label="Al empezar" value={formatMoney(view.start)} />
                        <Metric label="Ahora" value={formatMoney(view.end)} />
                        <Metric label="Diferencia" value={`${change > 0 ? '+' : ''}${formatMoney(change)}`} tone={change >= 0 ? 'good' : 'bad'} />
                        <Metric label="Ahorro sobre ingresos" value={view.income > 0 ? `${Math.round((view.balance / view.income) * 100)} %` : '—'} />
                    </div>
                    <Card>
                        <h2 className="font-semibold text-lg mb-4">Evolución</h2>
                        <div className="h-80">
                            <ResponsiveContainer width="100%" height="100%">
                                <AreaChart data={view.points} margin={{ top: 10, right: 10, left: 5, bottom: 0 }}>
                                    <defs>
                                        <linearGradient id="balance" x1="0" y1="0" x2="0" y2="1">
                                            <stop offset="5%" stopColor={color} stopOpacity={0.3} />
                                            <stop offset="95%" stopColor={color} stopOpacity={0} />
                                        </linearGradient>
                                    </defs>
                                    <CartesianGrid strokeDasharray="3 3" stroke="hsl(var(--border))" vertical={false} />
                                    <XAxis dataKey="date" {...AXIS} minTickGap={48} tickFormatter={d => formatDay(d).replace(/ \d{4}$/, '')} />
                                    <YAxis {...AXIS} width={72} tickFormatter={formatMoneyShort} />
                                    <Tooltip contentStyle={TOOLTIP_STYLE} labelFormatter={d => formatDay(String(d))} formatter={v => [formatMoney(Number(v)), 'Balance']} />
                                    <ReferenceLine y={0} stroke="hsl(var(--muted-foreground))" strokeDasharray="3 3" />
                                    <Area type="stepAfter" dataKey="balance" stroke={color} strokeWidth={2} fill="url(#balance)" />
                                </AreaChart>
                            </ResponsiveContainer>
                        </div>
                    </Card>
                    <div className="grid grid-cols-2 gap-4">
                        <Metric label="Punto más alto" value={formatMoney(view.max)} />
                        <Metric label="Punto más bajo" value={formatMoney(view.min)} />
                    </div>
                </div>
            )}
        </div>
    );
}

function Metric({ label, value, tone }: { label: string; value: string; tone?: 'good' | 'bad' }) {
    const color = tone === 'good' ? 'text-emerald-600 dark:text-emerald-400' : tone === 'bad' ? 'text-destructive' : 'text-foreground';
    return (
        <Card>
            <p className="text-muted-foreground text-sm mb-1">{label}</p>
            <p className={`text-lg sm:text-2xl font-bold tabular-nums ${color}`}>{value}</p>
        </Card>
    );
}
