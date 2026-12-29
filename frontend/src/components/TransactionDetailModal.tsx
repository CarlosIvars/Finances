import { useCallback, useEffect, useRef, useState } from 'react';
import { Eye, FileText, Loader2, Trash2, Unlink, Upload } from 'lucide-react';
import { formatDay, parseAmount } from '../lib/format';
import { notify, notifyError } from '../lib/notify';
import {
    deleteTransaction, getDocuments, unlinkDocument, updateTransaction, uploadDocument,
    type Category, type DocumentItem, type Transaction,
} from '../services/api';
import { DocumentPreview } from './DocumentPreview';
import { MovementFieldset, type MovementFields } from './TransactionForm';
import { Button } from './ui/Button';
import { Modal } from './ui/Modal';

interface TransactionDetailModalProps {
    transaction: Transaction;
    categories: Category[];
    onClose: () => void;
    onChanged: () => void;
}

export function TransactionDetailModal({ transaction, categories, onClose, onChanged }: TransactionDetailModalProps) {
    const original = Math.abs(Number(transaction.amount));
    const [fields, setFields] = useState<MovementFields>({
        type: transaction.type,
        amount: original.toFixed(2).replace('.', ','),
        description: transaction.description,
        category: transaction.category,
        date: transaction.date,
    });
    const [deductible, setDeductible] = useState(transaction.is_tax_deductible);
    const [taxYear, setTaxYear] = useState(transaction.tax_year ? String(transaction.tax_year) : '');
    const [saving, setSaving] = useState(false);
    const [error, setError] = useState('');

    const save = async (event: React.FormEvent) => {
        event.preventDefault();
        const amount = parseAmount(fields.amount);
        if (!amount) return setError('Escribe un importe mayor que 0.');
        if (!fields.description.trim()) return setError('Escribe un concepto.');
        setSaving(true);
        // El signo lo pone el servidor según el tipo; en un traspaso se conserva el que tenía.
        const sign = fields.type === 'transfer' && Number(transaction.amount) < 0 ? -1 : 1;
        try {
            await updateTransaction(transaction.id, {
                type: fields.type,
                amount: amount * sign,
                description: fields.description.trim(),
                category: fields.category,
                date: fields.date,
                is_tax_deductible: deductible,
                tax_year: taxYear ? Number(taxYear) : null,
            });
            notify('success', 'Cambios guardados.');
            onChanged();
            onClose();
        } catch (e) {
            notifyError(e, 'No se han podido guardar los cambios.');
            setSaving(false);
        }
    };

    const remove = async () => {
        if (!window.confirm(`¿Eliminar «${transaction.description}»?`)) return;
        setSaving(true);
        try {
            await deleteTransaction(transaction.id);
            notify('success', 'Movimiento eliminado.');
            onChanged();
            onClose();
        } catch (e) {
            notifyError(e, 'No se ha podido eliminar el movimiento.');
            setSaving(false);
        }
    };

    const meta = transaction.metadata ?? {};
    const origin: [string, string | undefined][] = [
        ['Origen', meta.source],
        ['Tarjeta', meta.card || meta.card_masked || meta.card_last4],
        ['Hora de la operación', meta.original_date],
        ['Texto recibido', meta.raw_text],
    ];
    const details = origin.filter((entry): entry is [string, string] => Boolean(entry[1]));

    return (
        <Modal
            title="Movimiento"
            size="lg"
            onClose={onClose}
            footer={(
                <>
                    <Button type="button" variant="danger" icon={<Trash2 size={16} />} onClick={() => void remove()} disabled={saving} className="mr-auto">Eliminar</Button>
                    <Button type="submit" form="movement-form" loading={saving}>Guardar cambios</Button>
                </>
            )}
        >
            <form id="movement-form" onSubmit={save} noValidate className="space-y-6">
                <MovementFieldset
                    value={fields}
                    onChange={changes => { setError(''); setFields(current => ({ ...current, ...changes })); }}
                    categories={categories}
                    allowTransfer
                />
                {error && <p role="alert" className="text-sm font-medium text-destructive">{error}</p>}
                <Attachments transaction={transaction} onChanged={onChanged} />
                <section className="space-y-3">
                    <h3 className="font-semibold">Renta (IRPF)</h3>
                    <div className="flex flex-wrap items-center gap-x-6 gap-y-3 text-sm">
                        <label className="flex items-center gap-2.5 cursor-pointer">
                            <input type="checkbox" checked={deductible} onChange={e => setDeductible(e.target.checked)} className="w-4 h-4 accent-primary" />
                            Es deducible
                        </label>
                        <label className="flex items-center gap-2.5">
                            Año fiscal
                            <input
                                type="number" min={2000} max={2100} value={taxYear} onChange={e => setTaxYear(e.target.value)}
                                placeholder={fields.date.slice(0, 4)}
                                className="w-24 bg-background border border-border rounded-xl px-3 py-1.5"
                            />
                        </label>
                    </div>
                </section>
                {details.length > 0 && (
                    <section>
                        <h3 className="font-semibold mb-3">Información del banco</h3>
                        <dl className="grid sm:grid-cols-2 gap-3 text-sm">
                            {details.map(([label, value]) => (
                                <div key={label} className={label === 'Texto recibido' ? 'sm:col-span-2' : ''}>
                                    <dt className="text-muted-foreground">{label}</dt>
                                    <dd className="font-medium break-words">{value}</dd>
                                </div>
                            ))}
                        </dl>
                    </section>
                )}
                <p className="text-xs text-muted-foreground">Guardado el {formatDay(transaction.created_at)}</p>
            </form>
        </Modal>
    );
}

function Attachments({ transaction, onChanged }: { transaction: Transaction; onChanged: () => void }) {
    const input = useRef<HTMLInputElement>(null);
    const [documents, setDocuments] = useState<DocumentItem[] | null>(null);
    const [uploading, setUploading] = useState(false);
    const [preview, setPreview] = useState<DocumentItem | null>(null);

    const load = useCallback(() => getDocuments({ transaction_id: transaction.id }), [transaction.id]);
    useEffect(() => {
        let active = true;
        load().then(d => { if (active) setDocuments(d); }).catch(e => { if (active) { setDocuments([]); notifyError(e, 'No se han podido cargar las facturas.'); } });
        return () => { active = false; };
    }, [load]);

    const upload = async (file?: File) => {
        if (!file) return;
        setUploading(true);
        try {
            await uploadDocument(file, transaction.id);
            setDocuments(await load());
            notify('success', 'Factura adjuntada.');
            onChanged();
        } catch (e) {
            notifyError(e, 'No se ha podido adjuntar la factura.');
        } finally {
            setUploading(false);
            if (input.current) input.current.value = '';
        }
    };

    const unlink = async (id: number) => {
        try {
            await unlinkDocument(id);
            setDocuments(await load());
            notify('success', 'Factura desvinculada. Sigue en la sección Facturas.');
            onChanged();
        } catch (e) {
            notifyError(e, 'No se ha podido desvincular la factura.');
        }
    };

    return (
        <section>
            <div className="flex items-center justify-between gap-3 mb-3">
                <h3 className="font-semibold">Facturas</h3>
                <input ref={input} type="file" accept=".pdf,.png,.jpg,.jpeg" className="hidden" onChange={e => void upload(e.target.files?.[0])} />
                <Button type="button" size="sm" variant="outline" loading={uploading} icon={<Upload size={14} />} onClick={() => input.current?.click()}>Adjuntar</Button>
            </div>
            {!documents && <Loader2 size={18} className="animate-spin text-muted-foreground" />}
            {documents?.length === 0 && <p className="text-sm text-muted-foreground">Sin facturas. Puedes adjuntar un PDF o una foto (JPG o PNG).</p>}
            <ul className="space-y-2">
                {documents?.map(doc => (
                    <li key={doc.id} className="flex items-center gap-3 p-2.5 rounded-xl border border-border">
                        <FileText size={18} className="text-primary shrink-0" />
                        <span className="flex-1 min-w-0 truncate text-sm font-medium">{doc.file_name}</span>
                        <button type="button" onClick={() => setPreview(doc)} aria-label={`Ver ${doc.file_name}`} className="p-2 rounded-lg hover:bg-secondary"><Eye size={16} /></button>
                        <button type="button" onClick={() => void unlink(doc.id)} aria-label={`Desvincular ${doc.file_name}`} className="p-2 rounded-lg hover:bg-secondary"><Unlink size={16} /></button>
                    </li>
                ))}
            </ul>
            {preview && <DocumentPreview document={preview} onClose={() => setPreview(null)} />}
        </section>
    );
}
