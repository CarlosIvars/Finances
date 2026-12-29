import { useMemo, useState } from 'react';
import { Plus, Upload } from 'lucide-react';
import { Bar, BarChart, CartesianGrid, Cell, Pie, PieChart, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts';
import { useBudgetComparison } from '../hooks/useBudgetComparison';
import { currentMonth, formatDay, formatMoney, formatMoneyShort, formatMonth, formatSigned, totals } from '../lib/format';
import type { TabId } from '../lib/routes';
import type { Transaction } from '../services/api';
import { CategoryBadge } from '../components/CategoryBadge';
import { Button } from '../components/ui/Button';
import { Card } from '../components/ui/Card';
import { AXIS, TOOLTIP_STYLE } from '../components/ui/chart';
import { PageHeader } from '../components/ui/PageHeader';
import { StatCard } from '../components/ui/StatCard';

interface DashboardProps {
    transactions: Transaction[];
    onNavigate: (tab: TabId) => void;
    onAdd: () => void;
}

const FALLBACK_COLORS = ['#6366f1', '#ec4899', '#f97316', '#eab308', '#10b981', '#0ea5e9', '#8b5cf6', '#64748b'];

export function Dashboard({ transactions, onNavigate, onAdd }: DashboardProps) {
    const [period, setPeriod] = useState(currentMonth);

    const months = useMemo(() => {
        const found = new Set(transactions.map(t => t.date.slice(0, 7)));
        found.add(currentMonth());
        return [...found].sort().reverse();
    }, [transactions]);

    const inPeriod = useMemo(
        () => period === 'all' ? transactions : transactions.filter(t => t.date.startsWith(period)),
        [transactions, period],
    );
    const stats = totals(inPeriod);
    const monthly = useMemo(() => lastSixMonths(transactions, period), [transactions, period]);
    const byCategory = useMemo(() => spendingByCategory(inPeriod), [inPeriod]);

    if (transactions.length === 0) {
        return (
            <div className="max-w-xl mx-auto py-16 text-center">
                <h1 className="text-2xl font-bold mb-2">Empieza a ver en qué se va tu dinero</h1>
                <p className="text-muted-foreground mb-8">
                    Importa el extracto de tu banco para tener todo tu historial de una vez, o anota tu primer movimiento.
                </p>
                <div className="flex flex-col sm:flex-row justify-center gap-3">
                    <Button size="lg" icon={<Upload size={18} />} onClick={() => onNavigate('import')}>Importar extracto</Button>
                    <Button size="lg" variant="outline" icon={<Plus size={18} />} onClick={onAdd}>Añadir movimiento</Button>
                </div>
            </div>
        );
    }

    return (
        <div className="space-y-6">
            <PageHeader title="Resumen">
                <select
                    aria-label="Periodo"
                    value={period}
                    onChange={event => setPeriod(event.target.value)}
                    className="bg-card border border-border rounded-xl px-3.5 py-2 text-sm font-medium"
                >
                    {months.map(m => <option key={m} value={m}>{m === currentMonth() ? `Este mes (${formatMonth(m)})` : formatMonth(m)}</option>)}
                    <option value="all">Todo el historial</option>
                </select>
            </PageHeader>

            <div className="grid grid-cols-1 sm:grid-cols-3 gap-4">
                <StatCard title={period === 'all' ? 'Balance total' : 'Balance del mes'} value={stats.balance} type="balance" />
                <StatCard title="Ingresos" value={stats.income} type="income" />
                <StatCard title="Gastos" value={stats.expense} type="expense" />
            </div>

            {period !== 'all' && <BudgetSummary month={period} transactions={transactions} onNavigate={onNavigate} />}

            <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
                <Card>
                    <h2 className="font-semibold text-lg mb-4">Ingresos y gastos por mes</h2>
                    <div className="h-72">
                        <ResponsiveContainer width="100%" height="100%">
                            <BarChart data={monthly} margin={{ top: 5, right: 5, left: 5, bottom: 5 }}>
                                <CartesianGrid strokeDasharray="3 3" stroke="hsl(var(--border))" vertical={false} />
                                <XAxis dataKey="label" {...AXIS} />
                                <YAxis {...AXIS} width={64} tickFormatter={formatMoneyShort} />
                                <Tooltip contentStyle={TOOLTIP_STYLE} formatter={value => formatMoney(Number(value))} cursor={{ opacity: 0.15 }} />
                                <Bar dataKey="income" name="Ingresos" fill="#10b981" radius={[4, 4, 0, 0]} maxBarSize={36} />
                                <Bar dataKey="expense" name="Gastos" fill="#f43f5e" radius={[4, 4, 0, 0]} maxBarSize={36} />
                            </BarChart>
                        </ResponsiveContainer>
                    </div>
                </Card>

                <Card>
                    <h2 className="font-semibold text-lg mb-4">En qué has gastado</h2>
                    {byCategory.length === 0 ? (
                        <p className="py-24 text-center text-muted-foreground">No hay gastos en este periodo</p>
                    ) : (
                        <div className="flex flex-col sm:flex-row items-center gap-4">
                            <div className="w-44 h-44 shrink-0">
                                <ResponsiveContainer width="100%" height="100%">
                                    <PieChart>
                                        <Pie data={byCategory} dataKey="value" nameKey="name" innerRadius="60%" outerRadius="100%" stroke="none">
                                            {byCategory.map(item => <Cell key={item.name} fill={item.color} />)}
                                        </Pie>
                                        <Tooltip contentStyle={TOOLTIP_STYLE} formatter={value => formatMoney(Number(value))} />
                                    </PieChart>
                                </ResponsiveContainer>
                            </div>
                            <ul className="w-full space-y-2 text-sm">
                                {byCategory.map(item => (
                                    <li key={item.name} className="flex items-center gap-2.5">
                                        <span className="w-2.5 h-2.5 rounded-full shrink-0" style={{ backgroundColor: item.color }} />
                                        <span className="truncate flex-1">{item.name}</span>
                                        <span className="font-semibold tabular-nums">{formatMoney(item.value)}</span>
                                        <span className="w-10 text-right text-muted-foreground tabular-nums">
                                            {Math.round((item.value / stats.expense) * 100)}%
                                        </span>
                                    </li>
                                ))}
                            </ul>
                        </div>
                    )}
                </Card>
            </div>

            <Card>
                <div className="flex justify-between items-center mb-2">
                    <h2 className="font-semibold text-lg">Últimos movimientos</h2>
                    <button onClick={() => onNavigate('transactions')} className="text-sm font-semibold text-primary hover:underline">Ver todos</button>
                </div>
                <ul className="divide-y divide-border/60">
                    {inPeriod.slice(0, 8).map(t => (
                        <li key={t.id} className="py-3 flex items-center gap-3.5">
                            <CategoryBadge
                                categoryName={t.category_name}
                                categoryColor={t.category_color}
                                categoryIcon={t.category_icon}
                                variant="icon-only"
                                size="md"
                            />
                            <div className="min-w-0 flex-1">
                                <p className="text-sm font-semibold truncate">{t.description}</p>
                                <p className="text-xs text-muted-foreground truncate">
                                    {formatDay(t.date)} · {t.type === 'transfer' ? 'Traspaso' : t.category_name || 'Sin categoría'}
                                </p>
                            </div>
                            <span className={`text-sm font-semibold whitespace-nowrap tabular-nums ${t.type === 'income' ? 'text-emerald-600 dark:text-emerald-400' : ''}`}>
                                {formatSigned(t)}
                            </span>
                        </li>
                    ))}
                </ul>
                {inPeriod.length === 0 && <p className="text-center py-8 text-muted-foreground">No hay movimientos en este periodo</p>}
            </Card>
        </div>
    );
}

function BudgetSummary({ month, transactions, onNavigate }: { month: string; transactions: Transaction[]; onNavigate: (tab: TabId) => void }) {
    const { data } = useBudgetComparison(month, transactions);
    if (!data) return null;
    const budgeted = data.comparison.filter(c => c.budgeted > 0).sort((a, b) => b.percentage - a.percentage);
    if (budgeted.length === 0) {
        return (
            <Card>
                <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
                    <div>
                        <h2 className="font-semibold text-lg">Ponle un límite a tus gastos</h2>
                        <p className="text-sm text-muted-foreground">Todavía no tienes presupuesto para {formatMonth(month)}.</p>
                    </div>
                    <Button variant="outline" onClick={() => onNavigate('budget')}>Crear presupuesto</Button>
                </div>
            </Card>
        );
    }
    // Solo se compara lo gastado en categorías con presupuesto: el resto no tiene límite que superar.
    const spent = budgeted.reduce((sum, c) => sum + c.spent, 0);
    const limit = budgeted.reduce((sum, c) => sum + c.budgeted, 0);
    const left = limit - spent;
    const outside = data.total_spent - spent;

    return (
        <Card>
            <div className="flex flex-wrap justify-between items-baseline gap-2 mb-4">
                <h2 className="font-semibold text-lg">Presupuesto</h2>
                <p className={`text-sm font-semibold ${left >= 0 ? 'text-emerald-600 dark:text-emerald-400' : 'text-destructive'}`}>
                    {left >= 0 ? `Te quedan ${formatMoney(left)}` : `Te has pasado ${formatMoney(-left)}`} de {formatMoney(limit)}
                </p>
            </div>
            <ul className="space-y-4">
                {budgeted.map(c => {
                    const over = c.spent > c.budgeted;
                    return (
                        <li key={c.category_id}>
                            <div className="flex justify-between gap-3 text-sm mb-1.5">
                                <span className="font-medium truncate">{c.category_name}</span>
                                <span className={`tabular-nums whitespace-nowrap ${over ? 'text-destructive font-semibold' : 'text-muted-foreground'}`}>
                                    {formatMoney(c.spent)} de {formatMoney(c.budgeted)}
                                </span>
                            </div>
                            <div className="h-2 rounded-full bg-secondary overflow-hidden">
                                <div className={`h-full rounded-full ${over ? 'bg-destructive' : 'bg-primary'}`} style={{ width: `${Math.min(c.percentage, 100)}%` }} />
                            </div>
                        </li>
                    );
                })}
            </ul>
            {outside > 0.005 && (
                <p className="text-sm text-muted-foreground mt-4">
                    Además has gastado {formatMoney(outside)} en categorías sin presupuesto.
                </p>
            )}
        </Card>
    );
}

/** Seis meses consecutivos hasta el elegido, aunque alguno no tenga movimientos. */
function lastSixMonths(transactions: Transaction[], period: string) {
    const [year, month] = (period === 'all' ? currentMonth() : period).split('-').map(Number);
    const keys = Array.from({ length: 6 }, (_, i) => {
        const date = new Date(year, month - 6 + i, 1);
        return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}`;
    });
    return keys.map(key => {
        const { income, expense } = totals(transactions.filter(t => t.date.startsWith(key)));
        return { label: formatMonth(key, 'short').replace(' de ', ' '), income, expense };
    });
}

/** Agrupa por categoría principal; a partir de la séptima se suman en «Resto». */
function spendingByCategory(transactions: Transaction[]) {
    const groups = new Map<string, { value: number; color?: string | null }>();
    for (const t of transactions) {
        if (t.type !== 'expense') continue;
        const name = t.parent_category_name || t.category_name || 'Sin categoría';
        const group = groups.get(name) ?? { value: 0, color: t.category_color };
        group.value += Math.abs(Number(t.amount));
        groups.set(name, group);
    }
    const sorted = [...groups].map(([name, g]) => ({ name, ...g })).sort((a, b) => b.value - a.value);
    const top = sorted.slice(0, 7);
    const rest = sorted.slice(7).reduce((sum, g) => sum + g.value, 0);
    if (rest > 0) top.push({ name: 'Resto', value: rest, color: '#94a3b8' });
    const used = new Set<string>();
    return top.map((item, index) => {
        const own = item.name === 'Sin categoría' ? '#94a3b8' : item.color;
        const color = own && !used.has(own) ? own : FALLBACK_COLORS[index % FALLBACK_COLORS.length];
        used.add(color);
        return { ...item, color };
    });
}
