import { useEffect, useState } from 'react';
import { WifiOff } from 'lucide-react';
import { useOnlineStatus } from '../hooks/useOnlineStatus';
import { parseAmount, today } from '../lib/format';
import { notify, notifyError } from '../lib/notify';
import { createTransaction, type Category, type Transaction } from '../services/api';
import { loadCategories, saveOffline } from '../services/syncService';
import { CategorySelect } from './CategorySelect';
import { Button } from './ui/Button';
import { Modal } from './ui/Modal';

interface TransactionFormProps {
    onClose: () => void;
    onSaved: () => void;
}

export interface MovementFields {
    type: Transaction['type'];
    amount: string;
    description: string;
    category: number | null;
    date: string;
}

interface FieldsProps {
    value: MovementFields;
    onChange: (changes: Partial<MovementFields>) => void;
    categories: Category[];
    allowTransfer?: boolean;
    autoFocus?: boolean;
}

const LABEL = 'block text-sm font-medium text-foreground mb-1.5';
const INPUT = 'w-full bg-background border border-border rounded-xl px-3.5 py-2.5 text-sm text-foreground focus:outline-none focus:ring-2 focus:ring-primary';

/** Campos comunes para añadir y editar un movimiento. */
export function MovementFieldset({ value, onChange, categories, allowTransfer, autoFocus }: FieldsProps) {
    const kinds: [Transaction['type'], string][] = [['expense', 'Gasto'], ['income', 'Ingreso']];
    if (allowTransfer) kinds.push(['transfer', 'Traspaso']);

    const changeKind = (type: Transaction['type']) => {
        const current = categories.find(c => c.id === value.category);
        const keeps = type !== 'transfer' && (!current || current.is_income === (type === 'income'));
        onChange({ type, category: keeps ? value.category : null });
    };

    return (
        <div className="space-y-4">
            <div role="radiogroup" aria-label="Tipo de movimiento" className="flex gap-1 p-1 rounded-xl bg-secondary border border-border/60">
                {kinds.map(([kind, label]) => (
                    <button
                        key={kind}
                        type="button"
                        role="radio"
                        aria-checked={value.type === kind}
                        onClick={() => changeKind(kind)}
                        className={`flex-1 py-2 rounded-lg text-sm font-semibold transition-colors ${
                            value.type === kind ? 'bg-card text-foreground shadow-sm' : 'text-muted-foreground hover:text-foreground'
                        }`}
                    >
                        {label}
                    </button>
                ))}
            </div>
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
                <div>
                    <label htmlFor="movement-amount" className={LABEL}>Importe (€)</label>
                    <input
                        id="movement-amount"
                        data-autofocus={autoFocus || undefined}
                        inputMode="decimal"
                        autoComplete="off"
                        placeholder="0,00"
                        required
                        value={value.amount}
                        onChange={event => onChange({ amount: event.target.value })}
                        className={`${INPUT} text-lg font-bold`}
                    />
                </div>
                <div>
                    <label htmlFor="movement-date" className={LABEL}>Fecha</label>
                    <input
                        id="movement-date"
                        type="date"
                        required
                        value={value.date}
                        onChange={event => onChange({ date: event.target.value })}
                        className={`${INPUT} h-[46px]`}
                    />
                </div>
            </div>
            <div>
                <label htmlFor="movement-description" className={LABEL}>Concepto</label>
                <input
                    id="movement-description"
                    maxLength={255}
                    placeholder="Ej.: café con amigos"
                    value={value.description}
                    onChange={event => onChange({ description: event.target.value })}
                    className={INPUT}
                />
            </div>
            {value.type !== 'transfer' && (
                <div>
                    <label htmlFor="movement-category" className={LABEL}>Categoría</label>
                    <CategorySelect
                        id="movement-category"
                        categories={categories}
                        income={value.type === 'income'}
                        value={value.category}
                        onChange={category => onChange({ category })}
                    />
                </div>
            )}
            {value.type === 'transfer' && (
                <p className="text-sm text-muted-foreground">
                    Un traspaso mueve dinero entre tus cuentas: no cuenta como gasto ni como ingreso.
                </p>
            )}
        </div>
    );
}

export function TransactionForm({ onClose, onSaved }: TransactionFormProps) {
    const online = useOnlineStatus();
    const [categories, setCategories] = useState<Category[]>([]);
    const [saving, setSaving] = useState(false);
    const [error, setError] = useState('');
    const [fields, setFields] = useState<MovementFields>({ type: 'expense', amount: '', description: '', category: null, date: today() });

    useEffect(() => {
        loadCategories().then(setCategories).catch(e => notifyError(e, 'No se han podido cargar las categorías.'));
    }, []);

    const submit = async (event: React.FormEvent) => {
        event.preventDefault();
        const amount = parseAmount(fields.amount);
        if (!amount) {
            setError('Escribe un importe mayor que 0. Por ejemplo: 12,50');
            return;
        }
        setError('');
        setSaving(true);
        const type = fields.type === 'income' ? 'income' : 'expense';
        const data = {
            description: fields.description.trim() || (type === 'income' ? 'Ingreso' : 'Gasto'),
            amount: type === 'income' ? amount : -amount,
            date: fields.date,
            type: type as 'income' | 'expense',
        };
        try {
            if (online) {
                await createTransaction({ ...data, category: fields.category });
                notify('success', type === 'income' ? 'Ingreso guardado.' : 'Gasto guardado.');
                onSaved();
            } else {
                await saveOffline({ ...data, category_id: fields.category });
                notify('info', 'Guardado en este dispositivo. Se subirá al recuperar la conexión.');
            }
            onClose();
        } catch (e) {
            notifyError(e, 'No se ha podido guardar el movimiento.');
        } finally {
            setSaving(false);
        }
    };

    return (
        <Modal title="Añadir movimiento" onClose={onClose}>
            <form onSubmit={submit} className="space-y-5" noValidate>
                <MovementFieldset
                    value={fields}
                    onChange={changes => { setError(''); setFields(current => ({ ...current, ...changes })); }}
                    categories={categories}
                    autoFocus
                />
                {error && <p role="alert" className="text-sm font-medium text-destructive">{error}</p>}
                {!online && (
                    <p className="flex items-center gap-2 text-sm text-amber-700 dark:text-amber-400">
                        <WifiOff size={16} /> Sin conexión: se guardará aquí y se subirá después.
                    </p>
                )}
                <Button type="submit" size="lg" className="w-full" loading={saving}>Guardar</Button>
            </form>
        </Modal>
    );
}
