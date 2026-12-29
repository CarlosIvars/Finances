import { useCallback, useEffect, useState } from 'react';
import { ChevronDown, Loader2, Sparkles, Trash2 } from 'lucide-react';
import { formatDay, formatSigned } from '../lib/format';
import { notify, notifyError } from '../lib/notify';
import type { TabId } from '../lib/routes';
import { dismissAlert, generateInsights, getAlerts, markAlertRead, type Alert, type Transaction } from '../services/api';
import { RichText } from '../components/RichText';
import { Button } from '../components/ui/Button';
import { PageHeader } from '../components/ui/PageHeader';

const ACCENT: Record<string, string> = { anomaly: 'bg-rose-500', insight: 'bg-blue-500', reminder: 'bg-amber-500', goal: 'bg-emerald-500' };

function related(alert: Alert, transactions: Transaction[]): Transaction[] {
    const data = alert.related_data;
    if (!data) return [];
    if (data.anomaly_transaction_id) return transactions.filter(t => t.id === data.anomaly_transaction_id);
    if (data.transaction_ids?.length) return transactions.filter(t => data.transaction_ids!.includes(t.id));
    if (data.category_id) return transactions.filter(t => t.category === data.category_id).slice(0, 10);
    return [];
}

export function InsightsPage({ transactions, onNavigate }: { transactions: Transaction[]; onNavigate: (tab: TabId) => void }) {
    const [alerts, setAlerts] = useState<Alert[] | null>(null);
    const [open, setOpen] = useState<number | null>(null);
    const [generating, setGenerating] = useState(false);

    const load = useCallback(async () => {
        try {
            setAlerts(await getAlerts());
        } catch (error) {
            setAlerts(current => current ?? []);
            notifyError(error, 'No se han podido cargar los análisis.');
        }
    }, []);
    useEffect(() => {
        let active = true;
        getAlerts().then(a => { if (active) setAlerts(a); }).catch(e => { if (active) { setAlerts([]); notifyError(e, 'No se han podido cargar los análisis.'); } });
        return () => { active = false; };
    }, []);

    const changed = () => window.dispatchEvent(new Event('alertsUpdated'));

    const generate = async () => {
        setGenerating(true);
        try {
            await generateInsights();
            await load();
            changed();
            notify('success', 'Análisis listo.');
        } catch (error) {
            notifyError(error, 'No se ha podido generar el análisis.');
        } finally {
            setGenerating(false);
        }
    };

    const toggle = async (alert: Alert) => {
        setOpen(open === alert.id ? null : alert.id);
        if (alert.is_read) return;
        try {
            await markAlertRead(alert.id);
            setAlerts(current => current?.map(a => a.id === alert.id ? { ...a, is_read: true } : a) ?? null);
            changed();
        } catch { /* se volverá a intentar al abrirlo otra vez */ }
    };

    const dismiss = async (id: number) => {
        try {
            await dismissAlert(id);
            setAlerts(current => current?.filter(a => a.id !== id) ?? null);
            changed();
        } catch (error) {
            notifyError(error, 'No se ha podido eliminar.');
        }
    };

    return (
        <div>
            <PageHeader title="Insights IA" description="Avisos y análisis sobre tus gastos">
                <Button icon={<Sparkles size={18} />} loading={generating} onClick={() => void generate()}>{generating ? 'Analizando…' : 'Analizar ahora'}</Button>
            </PageHeader>
            {!alerts && <Loader2 className="w-8 h-8 mx-auto my-20 animate-spin text-primary" />}
            {alerts?.length === 0 && (
                <p className="py-20 text-center text-muted-foreground bg-card border border-border rounded-2xl">Todavía no hay análisis. Pulsa «Analizar ahora» para crear el primero.</p>
            )}
            <ul className="space-y-3">
                {alerts?.map(alert => {
                    const expanded = open === alert.id;
                    const movements = related(alert, transactions);
                    const needsConsent = alert.related_data?.type === 'consent_required';
                    return (
                        <li key={alert.id} className="relative bg-card border border-border rounded-2xl overflow-hidden">
                            <span className={`absolute inset-y-0 left-0 w-1 ${ACCENT[alert.type] ?? 'bg-slate-500'}`} />
                            <div className="flex items-start gap-2 p-4 pl-5">
                                <button onClick={() => void toggle(alert)} aria-expanded={expanded} className="flex-1 min-w-0 text-left">
                                    <span className="flex items-center gap-2">
                                        <span aria-hidden>{alert.icon}</span>
                                        <span className={`text-sm truncate ${alert.is_read ? 'font-medium' : 'font-bold'}`}>{alert.title}</span>
                                        {!alert.is_read && <span className="w-2 h-2 rounded-full bg-primary shrink-0" aria-label="Sin leer" />}
                                        <ChevronDown size={16} className={`shrink-0 text-muted-foreground transition-transform ${expanded ? 'rotate-180' : ''}`} />
                                    </span>
                                    <span className={`block mt-2 text-sm text-muted-foreground whitespace-pre-wrap leading-relaxed ${expanded ? '' : 'line-clamp-3'}`}><RichText text={alert.message} /></span>
                                    <span className="block mt-2 text-xs text-muted-foreground">{formatDay(alert.created_at)}</span>
                                </button>
                                <button onClick={() => void dismiss(alert.id)} aria-label={`Eliminar «${alert.title}»`} className="p-2 rounded-lg text-muted-foreground hover:text-destructive hover:bg-secondary"><Trash2 size={16} /></button>
                            </div>
                            {needsConsent && (
                                <div className="px-5 pb-4"><Button size="sm" variant="outline" onClick={() => onNavigate('privacy')}>Activar en Privacidad</Button></div>
                            )}
                            {expanded && movements.length > 0 && (
                                <ul className="border-t border-border/60 px-5 py-2 divide-y divide-border/60">
                                    {movements.map(t => (
                                        <li key={t.id} className="flex items-center gap-3 py-2.5 text-sm">
                                            <span className="flex-1 min-w-0 truncate font-medium">{t.description}</span>
                                            <span className="text-xs text-muted-foreground whitespace-nowrap">{formatDay(t.date)}</span>
                                            <span className="font-semibold tabular-nums whitespace-nowrap">{formatSigned(t)}</span>
                                        </li>
                                    ))}
                                </ul>
                            )}
                        </li>
                    );
                })}
            </ul>
        </div>
    );
}
