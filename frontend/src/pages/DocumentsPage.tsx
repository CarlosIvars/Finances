import { useCallback, useEffect, useRef, useState } from 'react';
import { Card } from '../components/ui/Card';
import {
    getDocuments, confirmDocumentMatch, rejectDocumentSuggestion,
    linkDocument, unlinkDocument, uploadDocument, deleteDocument,
    getGmailAuthUrl, getGmailStatus, syncGmail, disconnectGmail
} from '../services/api';
import { formatDay, formatMoney, formatSigned } from '../lib/format';
import { notify, notifyError } from '../lib/notify';
import { DocumentPreview } from '../components/DocumentPreview';
import { Modal } from '../components/ui/Modal';
import { PageHeader } from '../components/ui/PageHeader';
import type { DocumentItem, GmailStatusResponse, Transaction } from '../services/api';
import {
    FileText, Mail, RefreshCw, Check, X, Link, Unlink, Trash2,
    Upload, Search, ExternalLink, Eye,
    Loader2, CheckCircle2, ArrowRight, Sparkles, Layers
} from 'lucide-react';

interface DocumentsPageProps {
    transactions: Transaction[];
    onChanged: () => void;
}

export function DocumentsPage({ transactions, onChanged }: DocumentsPageProps) {
    const [documents, setDocuments] = useState<DocumentItem[]>([]);
    const [gmailStatus, setGmailStatus] = useState<GmailStatusResponse | null>(null);
    const [loading, setLoading] = useState(true);
    const [syncingGmail, setSyncingGmail] = useState(false);
    const [activeTab, setActiveTab] = useState<'suggestions' | 'all' | 'upload'>('all');

    // Filtros
    const [searchTerm, setSearchTerm] = useState('');
    const [statusFilter, setStatusFilter] = useState('all');

    // Modal visor
    const [previewDoc, setPreviewDoc] = useState<DocumentItem | null>(null);

    // Modal vinculación manual
    const [linkingDoc, setLinkingDoc] = useState<DocumentItem | null>(null);
    const [txSearchTerm, setTxSearchTerm] = useState('');

    // Subida manual
    const [uploading, setUploading] = useState(false);
    const fileInputRef = useRef<HTMLInputElement>(null);

    const loadData = useCallback(async () => {
        try {
            const [docsData, statusData] = await Promise.all([getDocuments(), getGmailStatus()]);
            setDocuments(docsData);
            setGmailStatus(statusData);
        } catch (err) {
            notifyError(err, 'No se han podido cargar las facturas.');
        } finally {
            setLoading(false);
        }
    }, []);

    useEffect(() => {
        const params = new URLSearchParams(window.location.search);
        if (params.has('gmail_connected')) notify('success', 'Gmail conectado. Ya puedes buscar facturas.');
        if (params.has('gmail_error')) notify('error', 'No se ha conectado Gmail.');
        if (params.size > 0) window.history.replaceState({}, '', '/facturas');
        void loadData();
    }, [loadData]);

    /** Ejecuta una acción sobre facturas y refresca facturas y movimientos. */
    const act = async (action: () => Promise<unknown>, done: string, failed: string) => {
        try {
            await action();
            notify('success', done);
            await loadData();
            onChanged();
        } catch (err) {
            notifyError(err, failed);
        }
    };

    const handleConnectGmail = async () => {
        try {
            window.location.href = await getGmailAuthUrl();
        } catch (err) {
            notifyError(err, 'La conexión con Gmail no está disponible.');
        }
    };

    const handleSyncGmail = async () => {
        setSyncingGmail(true);
        try {
            const res = await syncGmail();
            notify('success', res.synced_count === 0 ? 'No hay facturas nuevas en Gmail.' : `Facturas nuevas: ${res.synced_count}.`);
            await loadData();
            onChanged();
        } catch (err) {
            notifyError(err, 'No se han podido buscar facturas en Gmail.');
        } finally {
            setSyncingGmail(false);
        }
    };

    const handleDisconnectGmail = () => {
        if (!window.confirm('¿Desconectar Gmail? Las facturas ya guardadas se conservan.')) return;
        void act(disconnectGmail, 'Gmail desconectado.', 'No se ha podido desconectar Gmail.');
    };
    const handleConfirmMatch = (id: number) => void act(() => confirmDocumentMatch(id), 'Factura vinculada.', 'No se ha podido vincular la factura.');
    const handleRejectSuggestion = (id: number) => void act(() => rejectDocumentSuggestion(id), 'Sugerencia descartada.', 'No se ha podido descartar.');
    const handleUnlink = (id: number) => void act(() => unlinkDocument(id), 'Factura desvinculada.', 'No se ha podido desvincular la factura.');
    const handleDeleteDoc = (id: number) => {
        if (!window.confirm('¿Eliminar este documento para siempre?')) return;
        void act(() => deleteDocument(id), 'Documento eliminado.', 'No se ha podido eliminar el documento.');
    };
    const handleLinkTransaction = async (txId: number) => {
        if (!linkingDoc) return;
        await act(() => linkDocument(linkingDoc.id, txId), 'Factura vinculada.', 'No se ha podido vincular la factura.');
        setLinkingDoc(null);
        setTxSearchTerm('');
    };

    const handleFileUpload = async (e: React.ChangeEvent<HTMLInputElement>) => {
        const file = e.target.files?.[0];
        if (!file) return;
        setUploading(true);
        await act(() => uploadDocument(file), 'Factura subida.', 'No se ha podido subir el archivo.');
        setUploading(false);
        if (fileInputRef.current) fileInputRef.current.value = '';
    };

    const pendingSuggestions = documents.filter(d => d.status === 'suggested');

    const filteredDocs = documents.filter(doc => {
        const matchesSearch = doc.file_name.toLowerCase().includes(searchTerm.toLowerCase()) ||
            (doc.email_subject && doc.email_subject.toLowerCase().includes(searchTerm.toLowerCase())) ||
            (doc.email_sender && doc.email_sender.toLowerCase().includes(searchTerm.toLowerCase())) ||
            (doc.transaction_description && doc.transaction_description.toLowerCase().includes(searchTerm.toLowerCase()));

        if (!matchesSearch) return false;

        if (statusFilter === 'matched') {
            return doc.status === 'auto_matched' || doc.status === 'confirmed';
        } else if (statusFilter === 'unmatched') {
            return doc.status === 'unmatched';
        } else if (statusFilter === 'suggested') {
            return doc.status === 'suggested';
        }
        return true;
    });

    const formatBytes = (bytes: number) => {
        if (bytes === 0) return '0 B';
        const k = 1024;
        const sizes = ['B', 'KB', 'MB', 'GB'];
        const i = Math.floor(Math.log(bytes) / Math.log(k));
        return parseFloat((bytes / Math.pow(k, i)).toFixed(1)) + ' ' + sizes[i];
    };

    return (
        <div className="space-y-8 animate-in fade-in duration-300">
            <PageHeader title="Facturas" description="Guarda tus facturas y vincúlalas a sus movimientos" />

            {/* Banner de Conexión con Gmail */}
            <div className="glass-card border border-border/80 rounded-2xl p-6 shadow-sm relative overflow-hidden">
                <div className="flex flex-col md:flex-row items-start md:items-center justify-between gap-4">
                    <div className="flex items-center gap-4">
                        <div className={`w-12 h-12 rounded-2xl flex items-center justify-center border shadow-inner ${
                            gmailStatus?.is_connected
                                ? 'bg-emerald-500/10 border-emerald-500/30 text-emerald-500'
                                : 'bg-primary/10 border-primary/20 text-primary'
                        }`}>
                            <Mail size={24} />
                        </div>
                        <div>
                            <div className="flex items-center gap-2">
                                <h2 className="text-lg font-bold text-foreground">
                                    {gmailStatus?.is_connected ? 'Gmail conectado' : 'Conecta tu Gmail'}
                                </h2>
                                <span className={`px-2.5 py-0.5 rounded-full text-xs font-semibold ${
                                    gmailStatus?.is_connected
                                        ? 'bg-emerald-500/15 text-emerald-600 dark:text-emerald-400 border border-emerald-500/30'
                                        : 'bg-muted text-muted-foreground'
                                }`}>
                                    {gmailStatus?.is_connected ? 'Activo' : 'Sin conectar'}
                                </span>
                            </div>
                            <p className="text-xs text-muted-foreground mt-0.5">
                                {gmailStatus?.is_connected
                                    ? `Cuenta: ${gmailStatus.email} • Último escaneo: ${gmailStatus.last_sync_at ? new Date(gmailStatus.last_sync_at).toLocaleString('es-ES') : 'Nunca'}`
                                    : 'Busca facturas en los adjuntos de tu correo y las vincula a tus movimientos. Solo lectura.'}
                            </p>
                        </div>
                    </div>

                    <div className="flex flex-wrap items-center gap-3 w-full md:w-auto justify-end">
                        {gmailStatus?.is_connected ? (
                            <>
                                <button
                                    onClick={handleSyncGmail}
                                    disabled={syncingGmail}
                                    className="flex items-center gap-2 px-4 py-2 bg-primary text-primary-foreground text-sm font-medium rounded-xl hover:bg-primary/90 transition-all shadow-sm disabled:opacity-50"
                                >
                                    <RefreshCw size={15} className={syncingGmail ? 'animate-spin' : ''} />
                                    <span>{syncingGmail ? 'Buscando…' : 'Buscar facturas'}</span>
                                </button>
                                <button
                                    onClick={handleDisconnectGmail}
                                    className="px-3 py-2 bg-destructive/10 hover:bg-destructive/20 text-destructive text-sm font-medium rounded-xl transition-all border border-destructive/20"
                                >
                                    Desconectar
                                </button>
                            </>
                        ) : (
                            <button
                                onClick={handleConnectGmail}
                                className="flex items-center gap-2 px-5 py-2.5 bg-primary text-primary-foreground font-semibold text-sm rounded-xl hover:bg-primary/90 transition-all shadow-md"
                            >
                                <Mail size={16} />
                                <span>Conectar Gmail</span>
                            </button>
                        )}
                    </div>
                </div>
            </div>

            {/* Pestañas de Navegación */}
            <div className="flex border-b border-border/80 gap-2 overflow-x-auto [&>button]:whitespace-nowrap">
                <button
                    onClick={() => setActiveTab('suggestions')}
                    className={`flex items-center gap-2 px-4 py-3 font-semibold text-sm border-b-2 transition-all ${
                        activeTab === 'suggestions'
                            ? 'border-primary text-primary'
                            : 'border-transparent text-muted-foreground hover:text-foreground'
                    }`}
                >
                    <Sparkles size={16} />
                    <span>Por revisar</span>
                    {pendingSuggestions.length > 0 && (
                        <span className="px-2 py-0.5 rounded-full text-xs font-bold bg-primary text-primary-foreground">
                            {pendingSuggestions.length}
                        </span>
                    )}
                </button>

                <button
                    onClick={() => setActiveTab('all')}
                    className={`flex items-center gap-2 px-4 py-3 font-semibold text-sm border-b-2 transition-all ${
                        activeTab === 'all'
                            ? 'border-primary text-primary'
                            : 'border-transparent text-muted-foreground hover:text-foreground'
                    }`}
                >
                    <Layers size={16} />
                    <span>Todas ({documents.length})</span>
                </button>

                <button
                    onClick={() => setActiveTab('upload')}
                    className={`flex items-center gap-2 px-4 py-3 font-semibold text-sm border-b-2 transition-all ${
                        activeTab === 'upload'
                            ? 'border-primary text-primary'
                            : 'border-transparent text-muted-foreground hover:text-foreground'
                    }`}
                >
                    <Upload size={16} />
                    <span>Subir</span>
                </button>
            </div>

            {/* Contenido según pestaña */}
            {loading ? (
                <div className="h-64 flex items-center justify-center text-primary">
                    <Loader2 className="animate-spin w-10 h-10" />
                </div>
            ) : (
                <>
                    {/* PESTAÑA 1: Por revisar */}
                    {activeTab === 'suggestions' && (
                        <div className="space-y-4">
                            {pendingSuggestions.length === 0 ? (
                                <div className="text-center py-16 text-muted-foreground border border-dashed border-border rounded-2xl">
                                    <CheckCircle2 size={40} className="mx-auto text-emerald-500/80 mb-3" />
                                    <h3 className="text-base font-bold text-foreground">¡Todo al día!</h3>
                                    <p className="text-sm mt-1">No hay sugerencias de facturas pendientes de confirmar.</p>
                                </div>
                            ) : (
                                <div className="grid grid-cols-1 gap-4">
                                    {pendingSuggestions.map((doc) => (
                                        <div
                                            key={doc.id}
                                            className="glass-card border border-border/80 rounded-2xl p-5 shadow-sm space-y-4"
                                        >
                                            <div className="flex flex-col md:flex-row md:items-center justify-between gap-4">
                                                {/* Documento */}
                                                <div className="flex items-start gap-3 flex-1">
                                                    <div className="p-3 bg-primary/10 text-primary rounded-xl flex-shrink-0">
                                                        <FileText size={22} />
                                                    </div>
                                                    <div>
                                                        <span className="font-bold text-sm text-foreground block">
                                                            {doc.file_name}
                                                        </span>
                                                        <p className="text-xs text-muted-foreground mt-0.5">
                                                            {doc.email_subject || 'Sin asunto'} • De: {doc.email_sender || 'Desconocido'}
                                                        </p>
                                                        {doc.amount_hint && (
                                                            <span className="inline-block mt-1 text-xs font-semibold text-primary bg-primary/10 px-2 py-0.5 rounded-md">
                                                                Importe detectado: {formatMoney(doc.amount_hint)}
                                                            </span>
                                                        )}
                                                    </div>
                                                </div>

                                                <ArrowRight size={20} className="hidden md:block text-muted-foreground flex-shrink-0" />

                                                {/* Transacción sugerida */}
                                                <div className="flex-1 p-3 bg-secondary/60 rounded-xl border border-border/60">
                                                    <span className="text-[11px] font-semibold text-muted-foreground uppercase tracking-wider block">
                                                        Transacción Propuesta
                                                    </span>
                                                    <span className="font-bold text-sm text-foreground block mt-0.5">
                                                        {doc.suggested_transaction_description || 'Movimiento bancario'}
                                                    </span>
                                                    <div className="flex items-center justify-between text-xs text-muted-foreground mt-1">
                                                        <span>{doc.suggested_transaction_date && formatDay(doc.suggested_transaction_date)}</span>
                                                        <span className="font-bold text-foreground">
                                                            {formatMoney(doc.suggested_transaction_amount ?? 0)}
                                                        </span>
                                                    </div>
                                                </div>

                                                {/* Botones de acción */}
                                                <div className="flex items-center gap-2 flex-shrink-0">
                                                    <button
                                                        onClick={() => setPreviewDoc(doc)}
                                                        className="p-2.5 bg-secondary text-foreground hover:bg-secondary/80 rounded-xl transition-all"
                                                        title="Ver documento" aria-label="Ver documento"
                                                    >
                                                        <Eye size={16} />
                                                    </button>
                                                    <button
                                                        onClick={() => handleConfirmMatch(doc.id)}
                                                        className="flex items-center gap-1.5 px-4 py-2 bg-emerald-600 hover:bg-emerald-700 text-white font-medium text-xs rounded-xl transition-all shadow-sm"
                                                    >
                                                        <Check size={14} />
                                                        <span>Confirmar</span>
                                                    </button>
                                                    <button
                                                        onClick={() => handleRejectSuggestion(doc.id)}
                                                        className="p-2 bg-destructive/10 hover:bg-destructive/20 text-destructive rounded-xl transition-all"
                                                        title="Descartar sugerencia" aria-label="Descartar sugerencia"
                                                    >
                                                        <X size={16} />
                                                    </button>
                                                </div>
                                            </div>
                                        </div>
                                    ))}
                                </div>
                            )}
                        </div>
                    )}

                    {/* PESTAÑA 2: Todas las facturas */}
                    {activeTab === 'all' && (
                        <div className="space-y-4">
                            {/* Filtros */}
                            <div className="flex flex-wrap gap-3 items-center">
                                <div className="relative flex-1 min-w-[240px]">
                                    <Search className="absolute left-3.5 top-1/2 -translate-y-1/2 text-muted-foreground" size={16} />
                                    <input
                                        type="text"
                                        placeholder="Buscar por archivo, emisor, concepto o transacción..."
                                        value={searchTerm}
                                        onChange={(e) => setSearchTerm(e.target.value)}
                                        className="w-full pl-10 pr-4 py-2 bg-background border border-border rounded-xl text-foreground text-sm focus:outline-none focus:ring-2 focus:ring-primary"
                                    />
                                </div>

                                <div className="flex items-center gap-2">
                                    <select
                                        value={statusFilter}
                                        onChange={(e) => setStatusFilter(e.target.value)}
                                        className="bg-card border border-border rounded-xl px-3.5 py-2 text-sm text-foreground focus:outline-none cursor-pointer"
                                    >
                                        <option value="all">Todos los estados</option>
                                        <option value="matched">Vinculadas</option>
                                        <option value="suggested">Sugerencias</option>
                                        <option value="unmatched">Sin vincular</option>
                                    </select>
                                </div>
                            </div>

                            {/* Listado de Documentos */}
                            {filteredDocs.length === 0 ? (
                                <div className="text-center py-16 text-muted-foreground border border-dashed border-border rounded-2xl">
                                    <FileText size={40} className="mx-auto text-muted-foreground/60 mb-2" />
                                    <p className="text-sm">No se encontraron facturas o documentos con los filtros seleccionados.</p>
                                </div>
                            ) : (
                                <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-4">
                                    {filteredDocs.map((doc) => {
                                        const isMatched = doc.status === 'auto_matched' || doc.status === 'confirmed';
                                        return (
                                            <div
                                                key={doc.id}
                                                className="glass-card border border-border/80 rounded-2xl p-4 shadow-sm space-y-3 flex flex-col justify-between hover:border-primary/50 transition-all"
                                            >
                                                <div className="space-y-2">
                                                    <div className="flex items-start justify-between gap-2">
                                                        <div className="flex items-center gap-2.5 min-w-0">
                                                            <div className="p-2 bg-primary/10 text-primary rounded-xl flex-shrink-0">
                                                                <FileText size={18} />
                                                            </div>
                                                            <span className="font-bold text-sm text-foreground line-clamp-1 break-all" title={doc.file_name}>
                                                                {doc.file_name}
                                                            </span>
                                                        </div>

                                                        <span className={`px-2 py-0.5 rounded-full text-[10px] font-bold uppercase tracking-wider flex-shrink-0 ${
                                                            isMatched
                                                                ? 'bg-emerald-500/15 text-emerald-600 dark:text-emerald-400 border border-emerald-500/30'
                                                                : doc.status === 'suggested'
                                                                ? 'bg-amber-500/15 text-amber-600 dark:text-amber-400 border border-amber-500/30'
                                                                : 'bg-muted text-muted-foreground'
                                                        }`}>
                                                            {isMatched ? 'Vinculado' : doc.status === 'suggested' ? 'Sugerencia' : 'Sin vincular'}
                                                        </span>
                                                    </div>

                                                    <p className="text-xs text-muted-foreground line-clamp-2">
                                                        {doc.email_subject || 'Documento sin asunto registrado'}
                                                    </p>

                                                    <div className="flex items-center justify-between text-[11px] text-muted-foreground pt-1 border-t border-border/60">
                                                        <span>{formatBytes(doc.file_size)}</span>
                                                        <span>{doc.email_date ? new Date(doc.email_date).toLocaleDateString('es-ES') : new Date(doc.created_at).toLocaleDateString('es-ES')}</span>
                                                    </div>

                                                    {/* Transacción Vinculada */}
                                                    {doc.transaction ? (
                                                        <div className="p-2.5 bg-emerald-500/10 border border-emerald-500/20 rounded-xl text-xs space-y-0.5">
                                                            <span className="text-[10px] font-semibold text-emerald-600 dark:text-emerald-400 uppercase tracking-wider block">
                                                                Vinculado a:
                                                            </span>
                                                            <span className="font-bold text-foreground line-clamp-1 block">
                                                                {doc.transaction_description}
                                                            </span>
                                                            <span className="text-muted-foreground block text-[11px]">
                                                                {doc.transaction_date && formatDay(doc.transaction_date)} · {formatMoney(doc.transaction_amount ?? 0)}
                                                            </span>
                                                        </div>
                                                    ) : doc.suggested_transaction ? (
                                                        <div className="p-2.5 bg-amber-500/10 border border-amber-500/20 rounded-xl text-xs space-y-0.5">
                                                            <span className="text-[10px] font-semibold text-amber-600 dark:text-amber-400 uppercase tracking-wider block">
                                                                Sugerencia:
                                                            </span>
                                                            <span className="font-bold text-foreground line-clamp-1 block">
                                                                {doc.suggested_transaction_description}
                                                            </span>
                                                        </div>
                                                    ) : null}
                                                </div>

                                                {/* Botones de acción */}
                                                <div className="flex items-center justify-between gap-2 pt-2 border-t border-border/60">
                                                    <div className="flex items-center gap-1.5">
                                                        <button
                                                            onClick={() => setPreviewDoc(doc)}
                                                            className="p-1.5 bg-secondary text-foreground hover:bg-secondary/80 rounded-lg text-xs font-medium flex items-center gap-1"
                                                            title="Ver documento" aria-label="Ver documento"
                                                        >
                                                            <Eye size={14} />
                                                            <span>Ver</span>
                                                        </button>

                                                        {doc.gmail_web_link && (
                                                            <a
                                                                href={doc.gmail_web_link}
                                                                target="_blank"
                                                                rel="noopener noreferrer"
                                                                className="p-1.5 bg-secondary text-foreground hover:bg-secondary/80 rounded-lg text-xs font-medium flex items-center gap-1"
                                                                title="Abrir correo original en Gmail"
                                                            >
                                                                <ExternalLink size={14} />
                                                                <span>Gmail</span>
                                                            </a>
                                                        )}
                                                    </div>

                                                    <div className="flex items-center gap-1.5">
                                                        {doc.transaction ? (
                                                            <button
                                                                onClick={() => handleUnlink(doc.id)}
                                                                className="p-1.5 hover:bg-amber-500/15 text-amber-600 dark:text-amber-400 rounded-lg transition-all"
                                                                title="Desvincular factura" aria-label="Desvincular factura"
                                                            >
                                                                <Unlink size={14} />
                                                            </button>
                                                        ) : (
                                                            <button
                                                                onClick={() => setLinkingDoc(doc)}
                                                                className="p-1.5 bg-primary/10 hover:bg-primary/20 text-primary rounded-lg text-xs font-medium flex items-center gap-1"
                                                                title="Vincular a movimiento" aria-label="Vincular a movimiento"
                                                            >
                                                                <Link size={14} />
                                                                <span>Vincular</span>
                                                            </button>
                                                        )}

                                                        <button
                                                            onClick={() => handleDeleteDoc(doc.id)}
                                                            className="p-1.5 hover:bg-destructive/15 text-destructive rounded-lg transition-all"
                                                            title="Eliminar archivo" aria-label="Eliminar archivo"
                                                        >
                                                            <Trash2 size={14} />
                                                        </button>
                                                    </div>
                                                </div>
                                            </div>
                                        );
                                    })}
                                </div>
                            )}
                        </div>
                    )}

                    {/* PESTAÑA 3: Subida manual */}
                    {activeTab === 'upload' && (
                        <Card>
                            <input type="file" ref={fileInputRef} onChange={e => void handleFileUpload(e)} accept=".pdf,.png,.jpg,.jpeg" className="sr-only" tabIndex={-1} aria-label="Archivo de la factura" />
                            <button
                                type="button"
                                disabled={uploading}
                                onClick={() => fileInputRef.current?.click()}
                                className="w-full py-14 px-6 rounded-2xl border-2 border-dashed border-border hover:border-primary/50 text-center"
                            >
                                {uploading ? <Loader2 size={32} className="mx-auto mb-3 text-primary animate-spin" /> : <Upload size={32} className="mx-auto mb-3 text-primary" />}
                                <span className="block font-semibold">{uploading ? 'Subiendo…' : 'Elige una factura'}</span>
                                <span className="block text-sm text-muted-foreground mt-1">PDF, JPG o PNG, hasta 10 MB</span>
                            </button>
                        </Card>
                    )}
                </>
            )}

            {previewDoc && <DocumentPreview document={previewDoc} onClose={() => setPreviewDoc(null)} />}

            {linkingDoc && (
                <Modal title="Vincular a un movimiento" size="lg" onClose={() => setLinkingDoc(null)}>
                    <p className="text-sm text-muted-foreground mb-3 truncate">{linkingDoc.file_name}</p>
                    <input
                        type="search" data-autofocus aria-label="Buscar movimiento" placeholder="Buscar movimiento"
                        value={txSearchTerm} onChange={e => setTxSearchTerm(e.target.value)}
                        className="w-full mb-3 px-3.5 py-2.5 bg-background border border-border rounded-xl text-sm focus:outline-none focus:ring-2 focus:ring-primary"
                    />
                    <ul className="divide-y divide-border/60">
                        {transactions
                            .filter(t => t.description.toLowerCase().includes(txSearchTerm.toLowerCase()))
                            .slice(0, 50)
                            .map(tx => (
                                <li key={tx.id}>
                                    <button onClick={() => void handleLinkTransaction(tx.id)} className="w-full flex items-center justify-between gap-3 px-2 py-3 text-left rounded-lg hover:bg-secondary">
                                        <span className="min-w-0">
                                            <span className="block text-sm font-semibold truncate">{tx.description}</span>
                                            <span className="block text-xs text-muted-foreground">{formatDay(tx.date)} · {tx.category_name || 'Sin categoría'}</span>
                                        </span>
                                        <span className="text-sm font-semibold tabular-nums whitespace-nowrap">{formatSigned(tx)}</span>
                                    </button>
                                </li>
                            ))}
                    </ul>
                </Modal>
            )}
        </div>
    );
}
