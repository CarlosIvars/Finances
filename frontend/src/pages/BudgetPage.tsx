import { useEffect, useMemo, useRef, useState } from 'react';
import { ChevronLeft, ChevronRight, Copy, Loader2, Sparkles } from 'lucide-react';
import { useBudgetComparison } from '../hooks/useBudgetComparison';
import { currentMonth, formatMoney, formatMonth, parseAmount } from '../lib/format';
import { errorMessage, notify, notifyError } from '../lib/notify';
import { getBudgetAdvice, getBudgets, saveBudgets, type BudgetComparison, type Transaction } from '../services/api';
import { CategoryBadge } from '../components/CategoryBadge';
import { RichText } from '../components/RichText';
import { Button } from '../components/ui/Button';
import { Card } from '../components/ui/Card';
import { PageHeader } from '../components/ui/PageHeader';

function shiftMonth(month: string, by: number): string {
    const [year, m] = month.split('-').map(Number);
    const date = new Date(year, m - 1 + by, 1);
    return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}`;
}

const asText = (amount: number) => amount ? String(amount).replace('.', ',') : '';

export function BudgetPage({ transactions }: { transactions: Transaction[] }) {
    const [month, setMonth] = useState(currentMonth);
    const { data, reload } = useBudgetComparison(month, transactions);
    /** Solo lo que el usuario ha escrito y aún no ha guardado. */
    const [draft, setDraft] = useState<Record<number, string>>({});
    const [saving, setSaving] = useState(false);
    const [advice, setAdvice] = useState('');
    const [advising, setAdvising] = useState(false);

    const saved = useMemo(() => {
        const map: Record<number, number> = {};
        for (const root of data?.comparison ?? []) {
            map[root.category_id] = root.direct_budgeted ?? 0;
            for (const child of root.subcategories ?? []) map[child.category_id] = child.budgeted;
        }
        return map;
    }, [data]);
    const changes = Object.entries(draft).filter(([id, text]) => (parseAmount(text) ?? 0) !== (saved[Number(id)] ?? 0));
    const invalid = Object.values(draft).some(text => text.trim() !== '' && parseAmount(text) === null);
    const dirty = changes.length > 0 || invalid;

    const goTo = (next: string) => {
        if (dirty && !window.confirm('Tienes cambios sin guardar. ¿Quieres descartarlos?')) return;
        setDraft({});
        setAdvice('');
        setMonth(next);
    };

    // Aviso del navegador al cerrar con cambios sin guardar.
    const dirtyRef = useRef(dirty);
    useEffect(() => { dirtyRef.current = dirty; });
    useEffect(() => {
        const warn = (event: BeforeUnloadEvent) => { if (dirtyRef.current) event.preventDefault(); };
        window.addEventListener('beforeunload', warn);
        return () => window.removeEventListener('beforeunload', warn);
    }, []);

    const save = async () => {
        setSaving(true);
        try {
            await saveBudgets(changes.map(([id, text]) => ({ category_id: Number(id), amount: parseAmount(text) ?? 0 })), `${month}-01`);
            await reload();
            setDraft({});
            notify('success', 'Presupuesto guardado.');
        } catch (error) {
            notifyError(error, 'No se ha podido guardar el presupuesto.');
        } finally {
            setSaving(false);
        }
    };

    const copyPrevious = async () => {
        try {
            const previous = await getBudgets(`${shiftMonth(month, -1)}-01`);
            if (previous.length === 0) return notify('info', `No hay presupuesto en ${formatMonth(shiftMonth(month, -1))}.`);
            setDraft(Object.fromEntries(previous.map(b => [b.category, asText(Number(b.amount))])));
            notify('info', 'Copiado. Revísalo y pulsa Guardar.');
        } catch (error) {
            notifyError(error, 'No se ha podido copiar el presupuesto.');
        }
    };

    const askAdvice = async () => {
        setAdvising(true);
        try {
            setAdvice(await getBudgetAdvice(`${month}-01`));
        } catch (error) {
            setAdvice(errorMessage(error, 'No se han podido generar los consejos.'));
        } finally {
            setAdvising(false);
        }
    };

    const left = data ? data.total_budgeted - data.total_spent : 0;
    const input = (id: number, name: string, placeholder = '0') => (
        <span className="relative shrink-0">
            <input
                inputMode="decimal"
                aria-label={`Presupuesto de ${name}`}
                aria-invalid={Boolean(draft[id]?.trim()) && parseAmount(draft[id]) === null}
                placeholder={placeholder}
                value={draft[id] ?? asText(saved[id] ?? 0)}
                onChange={event => setDraft(current => ({ ...current, [id]: event.target.value }))}
                className="w-28 bg-background border border-border rounded-xl pl-3 pr-7 py-2 text-right text-sm font-semibold tabular-nums focus:outline-none focus:ring-2 focus:ring-primary aria-[invalid=true]:border-destructive"
            />
            <span className="absolute right-3 top-1/2 -translate-y-1/2 text-sm text-muted-foreground">€</span>
        </span>
    );

    return (
        <div>
            <PageHeader title="Presupuesto" description="Pon un límite mensual a las categorías que quieras controlar">
                <div className="flex items-center bg-card border border-border rounded-xl">
                    <button onClick={() => goTo(shiftMonth(month, -1))} aria-label="Mes anterior" className="p-2.5"><ChevronLeft size={18} /></button>
                    <span className="min-w-40 text-center text-sm font-semibold" aria-live="polite">{formatMonth(month)}</span>
                    <button onClick={() => goTo(shiftMonth(month, 1))} aria-label="Mes siguiente" className="p-2.5"><ChevronRight size={18} /></button>
                </div>
                <Button onClick={() => void save()} loading={saving} disabled={!dirty || invalid}>Guardar</Button>
            </PageHeader>

            {!data ? <Loader2 className="w-8 h-8 mx-auto my-20 animate-spin text-primary" /> : (
                <div className="space-y-6">
                    <Card>
                        <dl className="grid grid-cols-3 gap-4 text-center">
                            {([['Presupuesto', data.total_budgeted, ''], ['Gastado', data.total_spent, ''], [left >= 0 ? 'Te quedan' : 'Te has pasado', Math.abs(left), data.total_budgeted === 0 ? '' : left >= 0 ? 'text-emerald-600 dark:text-emerald-400' : 'text-destructive']] as const).map(([label, value, color]) => (
                                <div key={label}>
                                    <dt className="text-xs sm:text-sm text-muted-foreground mb-1">{label}</dt>
                                    <dd className={`text-base sm:text-2xl font-bold tabular-nums ${color}`}>{formatMoney(value)}</dd>
                                </div>
                            ))}
                        </dl>
                    </Card>

                    {data.total_budgeted === 0 && Object.keys(draft).length === 0 && (
                        <Button variant="outline" icon={<Copy size={16} />} onClick={() => void copyPrevious()}>Copiar el del mes anterior</Button>
                    )}

                    <ul className="space-y-3">
                        {data.comparison.map(root => <BudgetRow key={root.category_id} root={root} input={input} />)}
                    </ul>
                    {data.uncategorized_spent > 0 && (
                        <p className="text-sm text-muted-foreground">El total gastado incluye {formatMoney(data.uncategorized_spent)} sin categoría.</p>
                    )}

                    <Card>
                        <div className="flex flex-wrap items-center justify-between gap-3">
                            <div>
                                <h2 className="font-semibold text-lg">Consejos</h2>
                                <p className="text-sm text-muted-foreground">Dónde te estás pasando y cómo ajustarlo</p>
                            </div>
                            <Button variant="outline" icon={<Sparkles size={16} />} loading={advising} onClick={() => void askAdvice()}>Pedir consejo</Button>
                        </div>
                        {advice && <p className="mt-4 whitespace-pre-wrap text-sm leading-relaxed"><RichText text={advice} /></p>}
                    </Card>
                </div>
            )}
        </div>
    );
}

function BudgetRow({ root, input }: { root: BudgetComparison; input: (id: number, name: string, placeholder?: string) => React.ReactNode }) {
    const [open, setOpen] = useState(false);
    const children = root.subcategories ?? [];
    const over = root.budgeted > 0 && root.spent > root.budgeted;

    return (
        <li className={`bg-card border rounded-2xl ${over ? 'border-destructive/40' : 'border-border'}`}>
            <div className="flex items-center gap-3 p-4">
                <CategoryBadge categoryName={root.category_name} categoryColor={root.category_color} categoryIcon={root.category_icon} variant="icon-only" size="md" />
                <div className="flex-1 min-w-0">
                    <p className="font-semibold text-sm truncate">{root.category_name}</p>
                    <p className={`text-xs tabular-nums ${over ? 'text-destructive font-semibold' : 'text-muted-foreground'}`}>
                        {formatMoney(root.spent)} gastados{over && ` · ${formatMoney(root.spent - root.budgeted)} de más`}
                    </p>
                </div>
                {input(root.category_id, root.category_name, root.children_budgeted ? asText(root.children_budgeted) : '0')}
            </div>
            {root.budgeted > 0 && (
                <div className="mx-4 mb-4 h-2 rounded-full bg-secondary overflow-hidden" role="progressbar" aria-valuenow={Math.round(root.percentage)} aria-valuemin={0} aria-valuemax={100} aria-label={`${root.category_name}: ${Math.round(root.percentage)} % gastado`}>
                    <div className={`h-full ${over ? 'bg-destructive' : 'bg-primary'}`} style={{ width: `${Math.min(root.percentage, 100)}%` }} />
                </div>
            )}
            {children.length > 0 && (
                <div className="border-t border-border/60">
                    <button onClick={() => setOpen(!open)} aria-expanded={open} className="w-full flex items-center gap-1.5 px-4 py-2.5 text-xs font-semibold text-primary">
                        <ChevronRight size={14} className={`transition-transform ${open ? 'rotate-90' : ''}`} />
                        {children.length} {children.length === 1 ? 'subcategoría' : 'subcategorías'}
                    </button>
                    {open && (
                        <ul className="px-4 pb-4 space-y-3">
                            {children.map(child => (
                                <li key={child.category_id} className="flex items-center gap-3">
                                    <div className="flex-1 min-w-0">
                                        <p className="text-sm font-medium truncate">{child.category_name}</p>
                                        <p className={`text-xs tabular-nums ${child.budgeted > 0 && child.spent > child.budgeted ? 'text-destructive font-semibold' : 'text-muted-foreground'}`}>{formatMoney(child.spent)} gastados</p>
                                    </div>
                                    {input(child.category_id, child.category_name)}
                                </li>
                            ))}
                        </ul>
                    )}
                </div>
            )}
        </li>
    );
}
