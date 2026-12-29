import { useDeferredValue, useEffect, useMemo, useState } from 'react';
import { ArrowDown, ArrowUp, Calculator, FileText, Search, SlidersHorizontal, X } from 'lucide-react';
import { formatDay, formatMoney, formatMonth, formatSigned, parseAmount, totals } from '../lib/format';
import { notifyError } from '../lib/notify';
import type { Category, Transaction } from '../services/api';
import { loadCategories } from '../services/syncService';
import { CategoryBadge } from '../components/CategoryBadge';
import { TransactionDetailModal } from '../components/TransactionDetailModal';
import { Button } from '../components/ui/Button';
import { PageHeader } from '../components/ui/PageHeader';

interface TransactionsPageProps {
    transactions: Transaction[];
    onChanged: () => void;
}

const EMPTY = { search: '', month: '', type: '', category: '', document: '', deductible: '', year: '', min: '', max: '' };
type Filters = typeof EMPTY;
type SortField = 'date' | 'amount' | 'description' | 'category';
const PAGE = 100;

const normalize = (text: string) => text.normalize('NFD').replace(/[\u0300-\u036f]/g, '').toLowerCase();
const SELECT = 'bg-card border border-border rounded-xl px-3.5 py-2.5 text-sm text-foreground focus:outline-none focus:ring-2 focus:ring-primary';

export function TransactionsPage({ transactions, onChanged }: TransactionsPageProps) {
    const [filters, setFilters] = useState<Filters>(EMPTY);
    const [showMore, setShowMore] = useState(false);
    const [sort, setSort] = useState<{ field: SortField; ascending: boolean }>({ field: 'date', ascending: false });
    const [limit, setLimit] = useState(PAGE);
    const [categories, setCategories] = useState<Category[]>([]);
    const [selected, setSelected] = useState<Transaction | null>(null);
    const applied = useDeferredValue(filters);

    useEffect(() => {
        loadCategories().then(setCategories).catch(e => notifyError(e, 'No se han podido cargar las categorías.'));
    }, []);

    const set = (changes: Partial<Filters>) => {
        setFilters(current => ({ ...current, ...changes }));
        setLimit(PAGE);
    };

    const months = useMemo(() => [...new Set(transactions.map(t => t.date.slice(0, 7)))].sort().reverse(), [transactions]);
    const years = useMemo(() => [...new Set(transactions.map(t => t.effective_tax_year))].sort((a, b) => b - a), [transactions]);

    const visible = useMemo(() => {
        const search = normalize(applied.search.trim());
        const min = parseAmount(applied.min);
        const max = parseAmount(applied.max);
        // Elegir una categoría principal incluye sus subcategorías.
        const wanted = applied.category && applied.category !== 'none'
            ? new Set(categories.filter(c => String(c.id) === applied.category || String(c.parent) === applied.category).map(c => c.id))
            : null;

        const result = transactions.filter(t => {
            const amount = Math.abs(Number(t.amount));
            return (!search || normalize(`${t.description} ${t.category_name ?? ''} ${t.parent_category_name ?? ''} ${amount.toFixed(2).replace('.', ',')}`).includes(search))
                && (!applied.month || t.date.startsWith(applied.month))
                && (!applied.type || t.type === applied.type)
                && (applied.category !== 'none' || (!t.category && t.type !== 'transfer'))
                && (!wanted || (t.category !== null && wanted.has(t.category)))
                && (!applied.document || t.has_document === (applied.document === 'yes'))
                && (!applied.deductible || t.is_tax_deductible === (applied.deductible === 'yes'))
                && (!applied.year || String(t.effective_tax_year) === applied.year)
                && (min === null || amount >= min)
                && (max === null || amount <= max);
        });
        const direction = sort.ascending ? 1 : -1;
        return result.sort((a, b) => {
            const order = sort.field === 'amount' ? Math.abs(Number(a.amount)) - Math.abs(Number(b.amount))
                : sort.field === 'description' ? a.description.localeCompare(b.description, 'es')
                : sort.field === 'category' ? (a.category_name ?? '\uffff').localeCompare(b.category_name ?? '\uffff', 'es')
                : a.date.localeCompare(b.date);
            return (order || a.id - b.id) * direction;
        });
    }, [transactions, applied, categories, sort]);

    const sums = totals(visible);
    const uncategorized = useMemo(() => transactions.filter(t => !t.category && t.type !== 'transfer').length, [transactions]);
    const active = Object.values(filters).some(Boolean);
    const moreActive = [filters.document, filters.deductible, filters.year, filters.min, filters.max].filter(Boolean).length;
    const toggleSort = (field: SortField) => setSort(current => ({ field, ascending: current.field === field ? !current.ascending : false }));

    const header = (field: SortField, label: string, right = false) => {
        const on = sort.field === field;
        return (
            <th scope="col" aria-sort={on ? (sort.ascending ? 'ascending' : 'descending') : undefined} className={`px-5 py-3 ${right ? 'text-right' : ''}`}>
                <button onClick={() => toggleSort(field)} className="inline-flex items-center gap-1 font-semibold hover:text-foreground">
                    {label}{on && (sort.ascending ? <ArrowUp size={14} /> : <ArrowDown size={14} />)}
                </button>
            </th>
        );
    };

    return (
        <div>
            <PageHeader
                title="Movimientos"
                description={active ? `${visible.length} de ${transactions.length}: ${formatMoney(sums.income)} de ingresos y ${formatMoney(sums.expense)} de gastos` : `${transactions.length} en total`}
            />

            {uncategorized > 0 && filters.category !== 'none' && (
                <button onClick={() => set({ ...EMPTY, category: 'none' })} className="w-full mb-4 px-4 py-3 rounded-xl bg-amber-500/10 border border-amber-500/30 text-left text-sm">
                    <strong>{uncategorized} movimientos sin categoría.</strong> <span className="text-primary font-semibold">Revisarlos</span>
                </button>
            )}

            <div className="space-y-3 mb-5">
                <div className="grid grid-cols-2 lg:flex gap-3">
                    <div className="relative col-span-2 lg:flex-1">
                        <Search className="absolute left-3.5 top-1/2 -translate-y-1/2 text-muted-foreground" size={16} />
                        <input
                            type="search" aria-label="Buscar" placeholder="Buscar por concepto, categoría o importe"
                            value={filters.search} onChange={e => set({ search: e.target.value })} className={`${SELECT} w-full pl-10`}
                        />
                    </div>
                    <select aria-label="Mes" value={filters.month} onChange={e => set({ month: e.target.value })} className={SELECT}>
                        <option value="">Todos los meses</option>
                        {months.map(m => <option key={m} value={m}>{formatMonth(m)}</option>)}
                    </select>
                    <select aria-label="Tipo" value={filters.type} onChange={e => set({ type: e.target.value })} className={SELECT}>
                        <option value="">Todos los tipos</option>
                        <option value="expense">Gastos</option>
                        <option value="income">Ingresos</option>
                        <option value="transfer">Traspasos</option>
                    </select>
                    <select aria-label="Categoría" value={filters.category} onChange={e => set({ category: e.target.value })} className={`${SELECT} min-w-0 lg:max-w-52`}>
                        <option value="">Todas las categorías</option>
                        <option value="none">Sin categoría</option>
                        {categories.filter(c => !c.parent).sort((a, b) => a.name.localeCompare(b.name, 'es')).map(root => [
                            <option key={root.id} value={root.id}>{root.name}</option>,
                            ...categories.filter(c => c.parent === root.id).map(c => <option key={c.id} value={c.id}>{`\u00a0\u00a0\u00a0${c.name}`}</option>),
                        ])}
                    </select>
                    <Button variant="outline" aria-expanded={showMore} icon={<SlidersHorizontal size={16} />} onClick={() => setShowMore(!showMore)}>
                        Más filtros{moreActive > 0 && ` (${moreActive})`}
                    </Button>
                </div>
                {showMore && (
                    <div className="grid grid-cols-2 md:grid-cols-5 gap-3">
                        <select aria-label="Factura" value={filters.document} onChange={e => set({ document: e.target.value })} className={SELECT}>
                            <option value="">Con o sin factura</option><option value="yes">Con factura</option><option value="no">Sin factura</option>
                        </select>
                        <select aria-label="Deducible" value={filters.deductible} onChange={e => set({ deductible: e.target.value })} className={SELECT}>
                            <option value="">Deducible o no</option><option value="yes">Deducible</option><option value="no">No deducible</option>
                        </select>
                        <select aria-label="Año fiscal" value={filters.year} onChange={e => set({ year: e.target.value })} className={SELECT}>
                            <option value="">Cualquier año fiscal</option>
                            {years.map(y => <option key={y} value={y}>{y}</option>)}
                        </select>
                        <input aria-label="Importe mínimo" inputMode="decimal" placeholder="Desde (€)" value={filters.min} onChange={e => set({ min: e.target.value })} className={SELECT} />
                        <input aria-label="Importe máximo" inputMode="decimal" placeholder="Hasta (€)" value={filters.max} onChange={e => set({ max: e.target.value })} className={SELECT} />
                    </div>
                )}
                {active && (
                    <button onClick={() => set(EMPTY)} className="inline-flex items-center gap-1.5 text-sm font-semibold text-primary hover:underline">
                        <X size={14} /> Quitar filtros
                    </button>
                )}
            </div>

            {visible.length === 0 ? (
                <p className="py-20 text-center text-muted-foreground bg-card border border-border rounded-2xl">
                    {active ? 'Ningún movimiento coincide con los filtros.' : 'Todavía no hay movimientos.'}
                </p>
            ) : (
                <>
                    {/* Escritorio: tabla */}
                    <div className="hidden md:block bg-card border border-border rounded-2xl overflow-hidden">
                        <table className="w-full text-left text-sm">
                            <thead className="bg-secondary/50 text-muted-foreground border-b border-border">
                                <tr>{header('date', 'Fecha')}{header('description', 'Concepto')}{header('category', 'Categoría')}{header('amount', 'Importe', true)}</tr>
                            </thead>
                            <tbody className="divide-y divide-border/60">
                                {visible.slice(0, limit).map(t => (
                                    <tr key={t.id} onClick={() => setSelected(t)} className="cursor-pointer hover:bg-secondary/40">
                                        <td className="px-5 py-3 whitespace-nowrap text-muted-foreground">{formatDay(t.date)}</td>
                                        <td className="px-5 py-3 max-w-0 w-1/2">
                                            <button onClick={e => { e.stopPropagation(); setSelected(t); }} className="flex items-center gap-2 max-w-full font-medium text-left">
                                                <span className="truncate">{t.description}</span><Tags transaction={t} />
                                            </button>
                                        </td>
                                        <td className="px-5 py-3"><Badge transaction={t} /></td>
                                        <td className={`px-5 py-3 text-right font-semibold tabular-nums whitespace-nowrap ${amountColor(t)}`}>{formatSigned(t)}</td>
                                    </tr>
                                ))}
                            </tbody>
                        </table>
                    </div>
                    {/* Móvil: lista */}
                    <ul className="md:hidden bg-card border border-border rounded-2xl divide-y divide-border/60">
                        {visible.slice(0, limit).map(t => (
                            <li key={t.id}>
                                <button onClick={() => setSelected(t)} className="w-full flex items-center gap-3 p-3.5 text-left">
                                    <CategoryBadge categoryName={t.category_name} categoryColor={t.category_color} categoryIcon={t.category_icon} variant="icon-only" size="md" />
                                    <span className="flex-1 min-w-0">
                                        <span className="flex items-center gap-1.5 text-sm font-semibold"><span className="truncate">{t.description}</span><Tags transaction={t} /></span>
                                        <span className="block text-xs text-muted-foreground truncate">{formatDay(t.date)} · {t.type === 'transfer' ? 'Traspaso' : t.category_name || 'Sin categoría'}</span>
                                    </span>
                                    <span className={`text-sm font-semibold tabular-nums whitespace-nowrap ${amountColor(t)}`}>{formatSigned(t)}</span>
                                </button>
                            </li>
                        ))}
                    </ul>
                    {visible.length > limit && (
                        <div className="text-center mt-5">
                            <Button variant="outline" onClick={() => setLimit(limit + PAGE)}>Mostrar más ({visible.length - limit})</Button>
                        </div>
                    )}
                </>
            )}

            {selected && <TransactionDetailModal transaction={selected} categories={categories} onClose={() => setSelected(null)} onChanged={onChanged} />}
        </div>
    );
}

const amountColor = (t: Transaction) => t.type === 'income' ? 'text-emerald-600 dark:text-emerald-400' : t.type === 'transfer' ? 'text-muted-foreground' : 'text-foreground';

function Tags({ transaction: t }: { transaction: Transaction }) {
    return (
        <>
            {t.has_document && <FileText size={14} className="shrink-0 text-primary" aria-label="Con factura" />}
            {t.is_tax_deductible && <Calculator size={14} className="shrink-0 text-emerald-500" aria-label="Deducible" />}
        </>
    );
}

function Badge({ transaction: t }: { transaction: Transaction }) {
    if (t.type === 'transfer') return <span className="text-xs text-muted-foreground font-medium">Traspaso</span>;
    return <CategoryBadge categoryName={t.category_name} parentCategoryName={t.parent_category_name} categoryColor={t.category_color} categoryIcon={t.category_icon} />;
}
