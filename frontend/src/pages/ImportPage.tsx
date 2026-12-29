import { useRef, useState } from 'react';
import { AlertCircle, CheckCircle, Loader2, Upload } from 'lucide-react';
import { errorMessage } from '../lib/notify';
import type { TabId } from '../lib/routes';
import { uploadFile, type ImportResult } from '../services/api';
import { Button } from '../components/ui/Button';
import { PageHeader } from '../components/ui/PageHeader';

interface ImportPageProps {
    onImported: () => void;
    onNavigate: (tab: TabId) => void;
}

const plural = (n: number, one: string, many: string) => `${n} ${n === 1 ? one : many}`;

export function ImportPage({ onImported, onNavigate }: ImportPageProps) {
    const input = useRef<HTMLInputElement>(null);
    const [dragging, setDragging] = useState(false);
    const [loading, setLoading] = useState(false);
    const [result, setResult] = useState<ImportResult | null>(null);
    const [error, setError] = useState('');

    const process = async (file?: File) => {
        if (!file || loading) return;
        setLoading(true);
        setError('');
        setResult(null);
        try {
            setResult(await uploadFile(file));
            onImported();
        } catch (e) {
            setError(errorMessage(e, 'No se ha podido procesar el archivo.'));
        } finally {
            setLoading(false);
            if (input.current) input.current.value = '';
        }
    };

    return (
        <div className="max-w-2xl mx-auto">
            <PageHeader title="Importar extracto" description="Descarga los movimientos desde la web de tu banco y súbelos aquí" />
            <input
                ref={input}
                type="file"
                accept=".xls,.xlsx,.csv"
                className="sr-only"
                tabIndex={-1}
                aria-label="Archivo del extracto"
                onChange={event => void process(event.target.files?.[0])}
            />
            <button
                type="button"
                disabled={loading}
                onClick={() => input.current?.click()}
                onDragEnter={event => { event.preventDefault(); setDragging(true); }}
                onDragOver={event => { event.preventDefault(); setDragging(true); }}
                onDragLeave={() => setDragging(false)}
                onDrop={event => { event.preventDefault(); setDragging(false); void process(event.dataTransfer.files[0]); }}
                className={`w-full px-6 py-14 rounded-2xl border-2 border-dashed text-center transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-primary ${
                    dragging ? 'border-primary bg-primary/10' : 'border-border bg-card hover:border-primary/50'
                }`}
            >
                {loading
                    ? <Loader2 className="w-10 h-10 mx-auto mb-4 text-primary animate-spin" />
                    : <Upload className="w-10 h-10 mx-auto mb-4 text-primary" />}
                <span className="block text-lg font-semibold">{loading ? 'Importando…' : 'Elige un archivo o arrástralo aquí'}</span>
                <span className="block text-sm text-muted-foreground mt-1">Excel (.xls, .xlsx) o CSV, hasta 10 MB</span>
            </button>

            <div aria-live="polite" className="mt-6">
                {result && (
                    <div className="flex gap-4 p-5 rounded-2xl bg-emerald-500/10 border border-emerald-500/30">
                        <CheckCircle className="w-6 h-6 text-emerald-500 shrink-0" />
                        <div className="space-y-1">
                            <p className="font-semibold">
                                {result.transactions_created > 0
                                    ? plural(result.transactions_created, 'movimiento nuevo', 'movimientos nuevos')
                                    : 'No había movimientos nuevos'}
                            </p>
                            {result.duplicates_skipped > 0 && (
                                <p className="text-sm text-muted-foreground">{plural(result.duplicates_skipped, 'ya estaba guardado', 'ya estaban guardados')} y no se {result.duplicates_skipped === 1 ? 'ha' : 'han'} repetido.</p>
                            )}
                            {result.rows_unreadable > 0 && (
                                <p className="text-sm text-muted-foreground">{plural(result.rows_unreadable, 'fila', 'filas')} sin fecha o importe (totales, notas…) {result.rows_unreadable === 1 ? 'no se ha importado' : 'no se han importado'}.</p>
                            )}
                            {result.transactions_created > 0 && (
                                <Button variant="outline" className="mt-3" onClick={() => onNavigate('transactions')}>Ver movimientos</Button>
                            )}
                        </div>
                    </div>
                )}
                {error && (
                    <div role="alert" className="flex gap-4 p-5 rounded-2xl bg-destructive/10 border border-destructive/30">
                        <AlertCircle className="w-6 h-6 text-destructive shrink-0" />
                        <p className="font-medium">{error}</p>
                    </div>
                )}
            </div>
        </div>
    );
}
