import { useEffect, useMemo, useState } from 'react';
import { Download, FileSpreadsheet, Loader2, Plus, Trash2 } from 'lucide-react';
import { formatDay, formatMoney, formatSigned } from '../lib/format';
import { notify, notifyError } from '../lib/notify';
import {
    createTaxPreset, deleteTaxPreset, exportTaxReport, getTaxPresets, getTaxSummary,
    type Category, type TaxPreset, type TaxSummaryResponse, type Transaction,
} from '../services/api';
import { loadCategories } from '../services/syncService';
import { CategorySelect } from '../components/CategorySelect';
import { Button } from '../components/ui/Button';
import { Card } from '../components/ui/Card';
import { Modal } from '../components/ui/Modal';
import { PageHeader } from '../components/ui/PageHeader';

const INPUT = 'w-full bg-background border border-border rounded-xl px-3.5 py-2.5 text-sm focus:outline-none focus:ring-2 focus:ring-primary';

interface PresetFilters {
    is_income?: boolean;
    categories?: string[];
    aeat_codes?: string[];
    category_id?: number;
    category?: string;
    type?: string;
    has_document?: boolean;
    is_tax_deductible?: boolean;
    min_amount?: number;
    max_amount?: number;
}

/** Movimientos de un preset. Los oficiales se guían por el código AEAT o el nombre de la categoría. */
function matches(t: Transaction, preset: TaxPreset, categories: Map<number, Category & { aeat_code?: string | null }>): boolean {
    if (t.type === 'transfer') return false;
    const f = preset.filters as PresetFilters;
    const category = t.category ? categories.get(t.category) : undefined;
    if (preset.is_system_preset) {
        if (f.is_income !== undefined && (t.type === 'income') !== f.is_income) return false;
        const names = [t.category_name, t.parent_category_name].filter(Boolean).map(n => n!.toLowerCase());
        const wanted = (f.categories ?? []).map(n => n.toLowerCase());
        return names.some(n => wanted.some(w => n === w || n.startsWith(`${w} `)))
            || Boolean(category?.aeat_code && f.aeat_codes?.includes(category.aeat_code));
    }
    const amount = Math.abs(Number(t.amount));
    return (f.category_id === undefined || t.category === f.category_id || category?.parent === f.category_id)
        && (f.category === undefined || t.category_name === f.category)
        && (f.type === undefined || t.type === f.type)
        && (f.has_document === undefined || t.has_document === f.has_document)
        && (!f.is_tax_deductible || t.is_tax_deductible)
        && (f.min_amount === undefined || amount >= f.min_amount)
        && (f.max_amount === undefined || amount <= f.max_amount);
}

export function TaxPage({ transactions }: { transactions: Transaction[] }) {
    const thisYear = new Date().getFullYear();
    // Hasta julio se está declarando el ejercicio anterior.
    const [year, setYear] = useState(new Date().getMonth() < 6 ? thisYear - 1 : thisYear);
    const [summary, setSummary] = useState<TaxSummaryResponse | null>(null);
    const [failed, setFailed] = useState(false);
    const [presets, setPresets] = useState<TaxPreset[]>([]);
    const [selected, setSelected] = useState<TaxPreset | null>(null);
    const [categories, setCategories] = useState<Category[]>([]);
    const [creating, setCreating] = useState(false);
    const [exporting, setExporting] = useState<'xlsx' | 'csv' | null>(null);

    useEffect(() => {
        let active = true;
        getTaxSummary(year)
            .then(data => { if (active) { setSummary(data); setFailed(false); } })
            .catch(error => { if (active) { setFailed(true); notifyError(error, 'No se ha podido cargar el resumen fiscal.'); } });
        return () => { active = false; };
    }, [year, transactions]);

    useEffect(() => {
        getTaxPresets().then(setPresets).catch(e => notifyError(e, 'No se han podido cargar los apartados.'));
        loadCategories().then(setCategories).catch(() => { /* el selector queda vacío */ });
    }, []);

    const years = useMemo(() => {
        const all = new Set(transactions.map(t => t.effective_tax_year));
        all.add(thisYear).add(thisYear - 1);
        return [...all].sort((a, b) => b - a);
    }, [transactions, thisYear]);

    const byId = useMemo(() => new Map(categories.map(c => [c.id, c])), [categories]);
    const ofYear = useMemo(() => transactions.filter(t => t.effective_tax_year === year), [transactions, year]);
    const listed = selected ? ofYear.filter(t => matches(t, selected, byId)) : [];

    const download = async (format: 'xlsx' | 'csv') => {
        setExporting(format);
        try {
            await exportTaxReport(year, format);
        } catch (error) {
            notifyError(error, 'No se ha podido generar el archivo.');
        } finally {
            setExporting(null);
        }
    };

    const removePreset = async (preset: TaxPreset) => {
        if (!window.confirm(`¿Eliminar «${preset.name}»? Los movimientos no se borran.`)) return;
        try {
            await deleteTaxPreset(preset.id);
            setPresets(current => current.filter(p => p.id !== preset.id));
            setSelected(null);
        } catch (error) {
            notifyError(error, 'No se ha podido eliminar.');
        }
    };

    const metrics = summary?.tax_year === year ? summary.metrics : null;

    return (
        <div>
            <PageHeader title="Renta (IRPF)" description="Reúne lo que necesitas para la declaración">
                <select aria-label="Ejercicio" value={year} onChange={e => setYear(Number(e.target.value))} className="bg-card border border-border rounded-xl px-3.5 py-2 text-sm font-semibold">
                    {years.map(y => <option key={y} value={y}>Ejercicio {y}</option>)}
                </select>
                <Button variant="outline" icon={<FileSpreadsheet size={16} />} loading={exporting === 'xlsx'} disabled={exporting !== null} onClick={() => void download('xlsx')}>Excel</Button>
                <Button variant="outline" icon={<Download size={16} />} loading={exporting === 'csv'} disabled={exporting !== null} onClick={() => void download('csv')}>CSV</Button>
            </PageHeader>

            {!metrics ? (
                failed
                    ? <p className="py-20 text-center text-muted-foreground">No se ha podido cargar el ejercicio {year}.</p>
                    : <Loader2 className="w-8 h-8 mx-auto my-20 animate-spin text-primary" />
            ) : (
                <div className="space-y-8">
                    <p className="text-sm text-muted-foreground">
                        Los cálculos son orientativos y dependen de cómo hayas categorizado los movimientos. Los ingresos son lo que
                        llegó a tu cuenta, no el bruto de tu certificado. Contrasta siempre con el borrador de la Agencia Tributaria.
                    </p>
                    <div className="grid grid-cols-2 lg:grid-cols-4 gap-4">
                        <Figure label="Nóminas recibidas" value={formatMoney(metrics.work_income)} />
                        <Figure label="Donativos" value={formatMoney(metrics.donations_base)} note={`Deducción estimada: ${formatMoney(metrics.donations_deduction)}`} />
                        <Figure label="Hipoteca (anterior a 2013)" value={formatMoney(metrics.mortgage_base)} note={`Deducción estimada: ${formatMoney(metrics.mortgage_deduction)}`} />
                        <Figure label="Con factura" value={`${metrics.document_coverage_percentage.toLocaleString('es-ES')} %`} note={`${metrics.total_with_document} de ${metrics.total_transactions} movimientos`} />
                    </div>

                    <section>
                        <div className="flex items-center justify-between gap-3 mb-3">
                            <h2 className="font-semibold text-lg">Apartados</h2>
                            <Button size="sm" variant="outline" icon={<Plus size={14} />} onClick={() => setCreating(true)}>Nuevo apartado</Button>
                        </div>
                        <div className="grid sm:grid-cols-2 lg:grid-cols-3 gap-3">
                            {presets.map(preset => {
                                const found = ofYear.filter(t => matches(t, preset, byId));
                                const total = found.reduce((sum, t) => sum + Math.abs(Number(t.amount)), 0);
                                const on = selected?.id === preset.id;
                                return (
                                    <button
                                        key={preset.id} aria-pressed={on} onClick={() => setSelected(on ? null : preset)}
                                        className={`p-4 rounded-2xl border text-left bg-card ${on ? 'border-primary ring-1 ring-primary' : 'border-border hover:border-primary/50'}`}
                                    >
                                        <span className="block text-sm font-semibold">{preset.name}</span>
                                        <span className="block text-xs text-muted-foreground mt-1">{preset.aeat_box || 'Apartado propio'}</span>
                                        <span className="block text-sm font-bold tabular-nums mt-2">{formatMoney(total)} <span className="font-normal text-muted-foreground">· {found.length} mov.</span></span>
                                    </button>
                                );
                            })}
                        </div>
                    </section>

                    {selected && (
                        <Card>
                            <div className="flex items-center justify-between gap-3 mb-2">
                                <h2 className="font-semibold text-lg">{selected.name}</h2>
                                {!selected.is_system_preset && <Button size="sm" variant="danger" icon={<Trash2 size={14} />} onClick={() => void removePreset(selected)}>Eliminar</Button>}
                            </div>
                            {listed.length === 0 ? (
                                <p className="py-6 text-sm text-muted-foreground">
                                    No hay movimientos de {year}.{selected.is_system_preset && ` Se incluyen los de estas categorías: ${((selected.filters as PresetFilters).categories ?? []).join(', ')}.`}
                                </p>
                            ) : (
                                <ul className="divide-y divide-border/60 max-h-96 overflow-y-auto">
                                    {listed.map(t => (
                                        <li key={t.id} className="flex items-center gap-4 py-2.5 text-sm">
                                            <span className="w-24 shrink-0 text-muted-foreground">{formatDay(t.date)}</span>
                                            <span className="flex-1 min-w-0 truncate font-medium">{t.description}</span>
                                            <span className="font-semibold tabular-nums">{formatSigned(t)}</span>
                                        </li>
                                    ))}
                                </ul>
                            )}
                        </Card>
                    )}

                    <Card>
                        <h2 className="font-semibold text-lg mb-3">Por categoría</h2>
                        <div className="overflow-x-auto">
                            <table className="w-full text-sm">
                                <thead className="text-left text-muted-foreground border-b border-border">
                                    <tr>{['Categoría', 'Tipo', 'Deducible', 'Con factura', 'Importe'].map((h, i) => <th key={h} scope="col" className={`pb-2 pr-4 font-semibold ${i === 4 ? 'text-right pr-0' : ''}`}>{h}</th>)}</tr>
                                </thead>
                                <tbody className="divide-y divide-border/60">
                                    {summary!.categories_breakdown.map(c => (
                                        <tr key={`${c.category_name}-${c.is_income}`}>
                                            <td className="py-2.5 pr-4 font-medium whitespace-nowrap">
                                                <span className="inline-block w-2.5 h-2.5 rounded-full mr-2" style={{ backgroundColor: c.category_color }} />{c.category_name}
                                            </td>
                                            <td className="py-2.5 pr-4">{c.is_income ? 'Ingreso' : 'Gasto'}</td>
                                            <td className="py-2.5 pr-4">{c.is_deductible ? 'Sí' : 'No'}</td>
                                            <td className="py-2.5 pr-4 tabular-nums">{c.with_document_count} de {c.count}</td>
                                            <td className="py-2.5 text-right font-semibold tabular-nums whitespace-nowrap">{formatMoney(c.total_amount)}</td>
                                        </tr>
                                    ))}
                                </tbody>
                            </table>
                        </div>
                    </Card>
                </div>
            )}
            {creating && (
                <PresetForm
                    categories={categories}
                    onClose={() => setCreating(false)}
                    onCreated={preset => { setPresets(current => [...current, preset]); setSelected(preset); setCreating(false); }}
                />
            )}
        </div>
    );
}

function Figure({ label, value, note }: { label: string; value: string; note?: string }) {
    return (
        <Card>
            <p className="text-sm text-muted-foreground mb-1">{label}</p>
            <p className="text-lg sm:text-2xl font-bold tabular-nums">{value}</p>
            {note && <p className="text-xs text-muted-foreground mt-1.5">{note}</p>}
        </Card>
    );
}

function PresetForm({ categories, onClose, onCreated }: { categories: Category[]; onClose: () => void; onCreated: (preset: TaxPreset) => void }) {
    const [name, setName] = useState('');
    const [box, setBox] = useState('');
    const [category, setCategory] = useState<number | null>(null);
    const [onlyDeductible, setOnlyDeductible] = useState(false);
    const [saving, setSaving] = useState(false);

    const submit = async (event: React.FormEvent) => {
        event.preventDefault();
        setSaving(true);
        try {
            const preset = await createTaxPreset({
                name: name.trim(), aeat_box: box.trim(),
                filters: { category_id: category ?? undefined, is_tax_deductible: onlyDeductible || undefined },
            });
            notify('success', 'Apartado creado.');
            onCreated(preset);
        } catch (error) {
            notifyError(error, 'No se ha podido crear el apartado.');
            setSaving(false);
        }
    };

    return (
        <Modal title="Nuevo apartado" onClose={onClose}>
            <form onSubmit={submit} className="space-y-4">
                <label className="block text-sm font-medium">Nombre
                    <input data-autofocus required maxLength={150} value={name} onChange={e => setName(e.target.value)} placeholder="Ej.: guardería" className={`${INPUT} mt-1.5`} />
                </label>
                <label className="block text-sm font-medium">Casilla (opcional)
                    <input maxLength={150} value={box} onChange={e => setBox(e.target.value)} className={`${INPUT} mt-1.5`} />
                </label>
                <div>
                    <label htmlFor="preset-category" className="block text-sm font-medium mb-1.5">Categoría</label>
                    <CategorySelect id="preset-category" categories={categories} value={category} onChange={setCategory} emptyLabel="Todas" />
                </div>
                <label className="flex items-center gap-2.5 text-sm">
                    <input type="checkbox" checked={onlyDeductible} onChange={e => setOnlyDeductible(e.target.checked)} className="w-4 h-4 accent-primary" />
                    Solo movimientos marcados como deducibles
                </label>
                <Button type="submit" size="lg" className="w-full" loading={saving} disabled={!name.trim() || (category === null && !onlyDeductible)}>Crear</Button>
            </form>
        </Modal>
    );
}
