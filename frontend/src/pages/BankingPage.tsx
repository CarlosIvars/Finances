import { useCallback, useEffect, useState } from 'react';
import {
    Landmark,
    Plus,
    RefreshCw,
    Trash2,
    ShieldCheck,
    Building2,
    ArrowUpRight,
    ArrowDownRight,
    ChevronDown,
    ChevronUp,
} from 'lucide-react';
import { formatDay } from '../lib/format';
import { notify, notifyError } from '../lib/notify';
import { Modal } from '../components/ui/Modal';
import { PageHeader } from '../components/ui/PageHeader';
import { Card } from '../components/ui/Card';
import { Button } from '../components/ui/Button';
import {
    getBankInstitutions,
    getBankConnections,
    connectBank,
    disconnectBank,
    syncBankConnection,
    type BankInstitution,
    type BankConnectionItem,
} from '../services/api';

export function BankingPage({ onChanged }: { onChanged: () => void }) {
    const [institutions, setInstitutions] = useState<BankInstitution[]>([]);
    const [connections, setConnections] = useState<BankConnectionItem[]>([]);
    const [loading, setLoading] = useState(true);
    const [connecting, setConnecting] = useState(false);
    const [syncingId, setSyncingId] = useState<number | null>(null);
    const [disconnectingId, setDisconnectingId] = useState<number | null>(null);
    const [showModal, setShowModal] = useState(false);
    const [selectedInstitution, setSelectedInstitution] = useState<BankInstitution | null>(null);
    const [expandedAccount, setExpandedAccount] = useState<number | null>(null);

    const loadData = useCallback(async () => {
        try {
            const [instList, connList] = await Promise.all([getBankInstitutions(), getBankConnections()]);
            setInstitutions(instList);
            setConnections(connList.filter(c => c.status !== 'revoked'));
        } catch (err) {
            notifyError(err, 'No se han podido cargar tus bancos.');
        } finally {
            setLoading(false);
        }
    }, []);

    useEffect(() => {
        // Vuelta desde la web del banco
        if (new URLSearchParams(window.location.search).get('status') === 'success') {
            notify('success', 'Banco conectado.');
            window.history.replaceState({}, '', '/bancos');
        }
        void loadData();
    }, [loadData]);

    const isDemo = institutions.some(i => i.is_demo);
    const unavailable = !loading && institutions.length === 0;

    const handleConnect = async (institution: BankInstitution) => {
        try {
            setConnecting(true);
            setSelectedInstitution(institution);
            const callbackUrl = window.location.origin + '/api/banking/callback/';
            const result = await connectBank(institution.id, callbackUrl);

            // En modo Mock o Sandbox, si se recibe authorization_url:
            if (result.authorization_url) {
                // En el MockProvider simulamos la autorización llamando al callback directamente
                // o redirigiendo según corresponda
                if (result.provider_connection_id && result.authorization_url.includes('mock-bank.local')) {
                    // Simular retorno exitoso del banco de forma inmediata
                    window.location.href = `/api/banking/callback/?state=${result.provider_connection_id}&status=success`;
                } else {
                    window.location.href = result.authorization_url;
                }
            } else {
                notify('success', 'Solicitud de conexión enviada.');
                setShowModal(false);
                loadData();
            }
        } catch (err) {
            notifyError(err, 'Error al conectar con la entidad bancaria.');
            setConnecting(false);
        }
    };

    const handleSync = async (connectionId: number) => {
        try {
            setSyncingId(connectionId);
            await syncBankConnection(connectionId);
            notify('success', 'Movimientos actualizados con éxito.');
            await loadData();
            onChanged();
        } catch (err) {
            notifyError(err, 'No se pudo sincronizar la cuenta bancaria.');
        } finally {
            setSyncingId(null);
        }
    };

    const handleDisconnect = async (connectionId: number) => {
        const text = isDemo
            ? '¿Desconectar este banco de prueba? Sus movimientos inventados se eliminarán.'
            : '¿Desconectar este banco? Los movimientos ya guardados se conservan.';
        if (!window.confirm(text)) {
            return;
        }
        try {
            setDisconnectingId(connectionId);
            await disconnectBank(connectionId);
            notify('success', 'Entidad bancaria desconectada y consentimiento revocado.');
            await loadData();
            onChanged();
        } catch (err) {
            notifyError(err, 'Error al revocar la conexión bancaria.');
        } finally {
            setDisconnectingId(null);
        }
    };

    const formatCurrency = (amount: string | number, currency: string = 'EUR') => {
        const num = typeof amount === 'string' ? parseFloat(amount) : amount;
        return new Intl.NumberFormat('es-ES', {
            style: 'currency',
            currency: currency || 'EUR',
        }).format(num);
    };

    return (
        <div className="space-y-6 max-w-7xl mx-auto p-2 sm:p-4">
            <PageHeader title="Bancos" description="Conecta tu banco para traer los movimientos automáticamente">
                {!unavailable && connections.length > 0 && <Button icon={<Plus size={18} />} onClick={() => setShowModal(true)}>Añadir banco</Button>}
            </PageHeader>

            {isDemo && (
                <div role="note" className="p-4 rounded-xl bg-amber-500/10 border border-amber-500/40 text-sm">
                    <strong>Modo de demostración.</strong> Los bancos de esta lista no son reales y añaden movimientos inventados
                    a los tuyos. Al desconectarlos, esos movimientos se eliminan.
                </div>
            )}

            {/* Conexiones existentes */}
            {loading ? (
                <div className="text-center py-12 text-muted-foreground">
                    <RefreshCw className="w-8 h-8 animate-spin mx-auto mb-2 text-primary" />
                    Cargando conexiones bancarias...
                </div>
            ) : unavailable ? (
                <Card className="p-8 text-center">
                    <Building2 className="w-12 h-12 mx-auto text-muted-foreground/50 mb-4" />
                    <h2 className="text-lg font-semibold mb-1">La conexión con bancos todavía no está disponible</h2>
                    <p className="text-sm text-muted-foreground max-w-md mx-auto">Mientras tanto, puedes importar el extracto de tu banco o usar la app Android, que anota las compras a partir de sus avisos.</p>
                </Card>
            ) : connections.length === 0 ? (
                <Card className="p-12 text-center border-dashed border-2">
                    <Building2 className="w-12 h-12 mx-auto text-muted-foreground/50 mb-4" />
                    <h3 className="text-lg font-semibold text-foreground mb-1">
                        No tienes ninguna cuenta bancaria conectada
                    </h3>
                    <p className="text-sm text-muted-foreground max-w-md mx-auto mb-6">
                        Conecta Banco Sabadell u otra entidad bancaria para importar tus cuentas y transacciones de forma automática.
                    </p>
                    <Button onClick={() => setShowModal(true)} className="gap-2">
                        <Plus size={18} />
                        Conectar primera cuenta
                    </Button>
                </Card>
            ) : (
                <div className="space-y-6">
                    {connections.map((conn) => (
                        <Card key={conn.id} className="overflow-hidden border border-border shadow-sm">
                            {/* Cabecera de la entidad */}
                            <div className="p-5 bg-card border-b border-border flex flex-col sm:flex-row sm:items-center justify-between gap-4">
                                <div className="flex items-center gap-3.5">
                                    <div className="w-10 h-10 rounded-xl bg-primary/10 border border-primary/20 flex items-center justify-center font-bold text-primary">
                                        <Landmark className="w-5 h-5" />
                                    </div>
                                    <div>
                                        <div className="flex items-center gap-2">
                                            <h2 className="text-lg font-bold text-foreground">
                                                {conn.institution_name}
                                            </h2>
                                            <span
                                                className={`text-[11px] font-semibold px-2 py-0.5 rounded-full border ${
                                                    conn.status === 'active'
                                                        ? 'bg-emerald-500/10 text-emerald-600 border-emerald-500/20'
                                                        : 'bg-amber-500/10 text-amber-600 border-amber-500/20'
                                                }`}
                                            >
                                                {conn.status === 'active' ? 'Conectado' : conn.status}
                                            </span>
                                        </div>
                                        <p className="text-xs text-muted-foreground mt-0.5">
                                            {conn.last_synced_at
                                                ? `Última sincronización: ${new Date(conn.last_synced_at).toLocaleString('es-ES')}`
                                                : 'Pendiente de sincronizar'}
                                        </p>
                                    </div>
                                </div>

                                <div className="flex items-center gap-2 shrink-0">
                                    <Button
                                        variant="secondary"
                                        size="sm"
                                        onClick={() => handleSync(conn.id)}
                                        disabled={syncingId === conn.id}
                                        className="gap-1.5 text-xs"
                                    >
                                        <RefreshCw size={14} className={syncingId === conn.id ? 'animate-spin' : ''} />
                                        {syncingId === conn.id ? 'Sincronizando...' : 'Sincronizar'}
                                    </Button>
                                    <Button
                                        variant="secondary"
                                        size="sm"
                                        onClick={() => handleDisconnect(conn.id)}
                                        disabled={disconnectingId === conn.id}
                                        className="gap-1.5 text-xs text-destructive hover:bg-destructive/10"
                                    >
                                        <Trash2 size={14} />
                                        Desconectar
                                    </Button>
                                </div>
                            </div>

                            {/* Cuentas de esta conexión */}
                            <div className="p-5 space-y-4">
                                <h3 className="text-xs font-bold uppercase tracking-wider text-muted-foreground">
                                    Cuentas asociadas ({(conn.accounts || []).length})
                                </h3>

                                <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-4">
                                    {(conn.accounts || []).map((account) => {
                                        const isExpanded = expandedAccount === account.id;
                                        const txList = account.recent_transactions || [];
                                        return (
                                            <div
                                                key={account.id}
                                                className="bg-accent/40 rounded-xl p-4 border border-border/80 flex flex-col justify-between"
                                            >
                                                <div>
                                                    <div className="flex items-start justify-between gap-2 mb-2">
                                                        <div>
                                                            <h4 className="font-semibold text-sm text-foreground">
                                                                {account.name}
                                                            </h4>
                                                            <p className="text-xs text-muted-foreground font-mono">
                                                                {account.iban || account.external_account_id}
                                                            </p>
                                                        </div>
                                                        <span className="text-[10px] uppercase font-bold px-1.5 py-0.5 bg-background rounded border border-border text-muted-foreground">
                                                            {account.account_type || 'Cuenta'}
                                                        </span>
                                                    </div>

                                                    <div className="mt-3 mb-2">
                                                        <div className="text-xs text-muted-foreground">Saldo disponible</div>
                                                        <div
                                                            className={`text-xl font-bold font-mono ${
                                                                parseFloat(account.balance || '0') >= 0
                                                                    ? 'text-foreground'
                                                                    : 'text-destructive'
                                                            }`}
                                                        >
                                                            {formatCurrency(account.balance || '0', account.currency)}
                                                        </div>
                                                    </div>
                                                </div>

                                                <button
                                                    onClick={() => setExpandedAccount(isExpanded ? null : account.id)}
                                                    className="mt-3 pt-3 border-t border-border/60 text-xs font-semibold text-primary flex items-center justify-between w-full hover:underline"
                                                >
                                                    <span>
                                                        {isExpanded ? 'Ocultar movimientos' : 'Ver movimientos recientes'}
                                                    </span>
                                                    {isExpanded ? <ChevronUp size={14} /> : <ChevronDown size={14} />}
                                                </button>

                                                {/* Desplegable de movimientos */}
                                                {isExpanded && (
                                                    <div className="mt-3 pt-3 border-t border-border space-y-2 max-h-64 overflow-y-auto pr-1">
                                                        {txList.length === 0 ? (
                                                            <p className="text-xs text-muted-foreground italic py-2">
                                                                Sin movimientos recientes registrados.
                                                            </p>
                                                        ) : (
                                                            txList.map((tx) => {
                                                                const isPositive = parseFloat(tx.amount || '0') > 0;
                                                                return (
                                                                    <div
                                                                        key={tx.id}
                                                                        className="flex items-center justify-between gap-2 text-xs py-1.5 border-b border-border/40 last:border-0"
                                                                    >
                                                                        <div className="min-w-0">
                                                                            <p className="font-medium text-foreground truncate">
                                                                                {tx.description}
                                                                            </p>
                                                                            <p className="text-[10px] text-muted-foreground">
                                                                                {formatDay(tx.booking_date)}
                                                                                {tx.merchant_name && ` • ${tx.merchant_name}`}
                                                                            </p>
                                                                        </div>
                                                                        <div
                                                                            className={`font-mono font-semibold shrink-0 flex items-center gap-0.5 ${
                                                                                isPositive ? 'text-emerald-600' : 'text-foreground'
                                                                            }`}
                                                                        >
                                                                            {isPositive ? (
                                                                                <ArrowUpRight size={12} />
                                                                            ) : (
                                                                                <ArrowDownRight size={12} className="text-muted-foreground" />
                                                                            )}
                                                                            {formatCurrency(tx.amount || '0', tx.currency)}
                                                                        </div>
                                                                    </div>
                                                                );
                                                            })
                                                        )}
                                                    </div>
                                                )}
                                            </div>
                                        );
                                    })}
                                </div>
                            </div>
                        </Card>
                    ))}
                </div>
            )}

            {/* Modal: Seleccionar entidad bancaria */}
            {showModal && (
                <Modal title="Elige tu banco" size="lg" onClose={() => { if (!connecting) setShowModal(false); }}>
                    <div className="grid grid-cols-2 sm:grid-cols-3 gap-3">
                        {institutions.map((inst) => (
                            <button
                                key={inst.id}
                                onClick={() => void handleConnect(inst)}
                                disabled={connecting}
                                className="p-4 rounded-xl border border-border hover:border-primary flex flex-col items-center gap-2.5 text-sm font-semibold disabled:opacity-50"
                            >
                                <Landmark className="w-6 h-6 text-primary" />
                                {inst.name}{inst.is_demo && ' (demo)'}
                            </button>
                        ))}
                    </div>
                    {connecting ? (
                        <p className="flex items-center justify-center gap-2 mt-5 text-sm font-medium text-primary" role="status">
                            <RefreshCw className="w-4 h-4 animate-spin" /> Conectando con {selectedInstitution?.name}…
                        </p>
                    ) : (
                        <p className="flex gap-2 mt-5 text-sm text-muted-foreground">
                            <ShieldCheck size={18} className="text-emerald-500 shrink-0" />
                            {isDemo ? 'Es una simulación: no se conecta con ningún banco.' : 'Autorizas la lectura en la web de tu banco. Aquí nunca se piden sus claves.'}
                        </p>
                    )}
                </Modal>
            )}
        </div>
    );
}
