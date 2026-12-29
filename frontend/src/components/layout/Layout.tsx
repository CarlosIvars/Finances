import { useState } from 'react';
import { CloudOff, Menu, Plus, RefreshCw } from 'lucide-react';
import { useOnlineStatus, useSyncStatus } from '../../hooks/useOnlineStatus';
import { notify } from '../../lib/notify';
import { pathFor, type TabId } from '../../lib/routes';
import { syncPending } from '../../services/syncService';
import { AlertBell } from '../AlertBell';
import { ThemeToggle } from '../ThemeToggle';
import { Modal } from '../ui/Modal';
import { PRIMARY } from './navigation';
import { NavigationMenu, Sidebar } from './Sidebar';

interface LayoutProps {
    children: React.ReactNode;
    activeTab: TabId;
    onTabChange: (tab: TabId) => void;
    onLogout: () => void;
    onAdd: () => void;
    userName: string;
}

export function Layout({ children, activeTab, onTabChange, onLogout, onAdd, userName }: LayoutProps) {
    const [menuOpen, setMenuOpen] = useState(false);
    const inPrimary = PRIMARY.some(item => item.id === activeTab);

    return (
        <div className="min-h-dvh bg-background text-foreground font-sans selection:bg-primary/30">
            <a href="#contenido" className="sr-only focus:not-sr-only focus:fixed focus:top-3 focus:left-3 focus:z-[90] focus:px-4 focus:py-2 focus:rounded-xl focus:bg-primary focus:text-primary-foreground">
                Saltar al contenido
            </a>
            <Sidebar activeTab={activeTab} onTabChange={onTabChange} onLogout={onLogout} />

            <div className="lg:pl-64">
                <header className="sticky top-0 z-30 h-16 px-4 sm:px-8 flex items-center justify-between gap-3 bg-background/90 backdrop-blur border-b border-border/60">
                    <div className="flex items-center gap-2.5 min-w-0">
                        <img src="/logo.png" alt="" className="w-8 h-8 object-contain lg:hidden" />
                        <span className="font-semibold truncate"><span className="lg:hidden">FinancIAs</span><span className="hidden lg:inline text-muted-foreground font-medium text-sm">Hola, {userName}</span></span>
                    </div>
                    <div className="flex items-center gap-2">
                        <SyncIndicator />
                        <ThemeToggle />
                        <AlertBell />
                        <button
                            onClick={onAdd}
                            className="hidden md:inline-flex items-center gap-2 ml-1 px-4 py-2 rounded-xl bg-primary text-primary-foreground text-sm font-semibold hover:bg-primary/90"
                        >
                            <Plus size={18} />
                            Añadir movimiento
                        </button>
                    </div>
                </header>

                <main id="contenido" tabIndex={-1} className="px-4 py-6 sm:p-8 pb-36 lg:pb-8 outline-none">
                    <div className="max-w-7xl mx-auto">{children}</div>
                </main>
            </div>

            {/* Solo donde se consultan movimientos: en el resto taparía botones e importes. */}
            {(activeTab === 'dashboard' || activeTab === 'transactions') && (
                <button
                    onClick={onAdd}
                    aria-label="Añadir movimiento"
                    className="md:hidden fixed right-4 bottom-[calc(5rem+env(safe-area-inset-bottom))] z-40 w-14 h-14 rounded-full bg-primary text-primary-foreground shadow-lg flex items-center justify-center"
                >
                    <Plus size={28} />
                </button>
            )}

            <nav aria-label="Accesos rápidos" className="lg:hidden fixed bottom-0 inset-x-0 z-40 bg-card border-t border-border pb-[env(safe-area-inset-bottom)]">
                <ul className="grid grid-cols-5">
                    {PRIMARY.map(({ id, label, icon: Icon }) => (
                        <li key={id}>
                            <a
                                href={pathFor(id)}
                                aria-current={activeTab === id ? 'page' : undefined}
                                onClick={event => { event.preventDefault(); onTabChange(id); }}
                                className={`h-16 flex flex-col items-center justify-center gap-1 text-[11px] font-medium ${activeTab === id ? 'text-primary' : 'text-muted-foreground'}`}
                            >
                                <Icon size={22} />
                                {label}
                            </a>
                        </li>
                    ))}
                    <li>
                        <button
                            onClick={() => setMenuOpen(true)}
                            aria-haspopup="dialog"
                            className={`w-full h-16 flex flex-col items-center justify-center gap-1 text-[11px] font-medium ${inPrimary ? 'text-muted-foreground' : 'text-primary'}`}
                        >
                            <Menu size={22} />
                            Más
                        </button>
                    </li>
                </ul>
            </nav>

            {menuOpen && (
                <Modal title="Menú" onClose={() => setMenuOpen(false)}>
                    <div className="-m-5">
                        <NavigationMenu
                            activeTab={activeTab}
                            onTabChange={tab => { setMenuOpen(false); onTabChange(tab); }}
                            onLogout={onLogout}
                        />
                    </div>
                </Modal>
            )}
        </div>
    );
}

/** Solo aparece cuando hay algo que contar: sin conexión o movimientos por subir. */
function SyncIndicator() {
    const online = useOnlineStatus();
    const { pendingCount, isSyncing, error } = useSyncStatus();
    if (online && pendingCount === 0) return null;

    const label = pendingCount === 0 ? 'Sin conexión' : `${pendingCount} sin subir`;
    const retry = async () => {
        const uploaded = await syncPending();
        if (uploaded > 0) notify('success', uploaded === 1 ? 'Movimiento guardado en el servidor.' : `${uploaded} movimientos guardados en el servidor.`);
    };
    return (
        <button
            onClick={() => void retry()}
            disabled={!online || isSyncing}
            title={error ?? (online ? 'Subir ahora' : 'Se subirán al recuperar la conexión')}
            className={`flex items-center gap-1.5 px-3 py-2 rounded-xl text-xs font-semibold border ${
                error ? 'bg-destructive/10 text-destructive border-destructive/30' : 'bg-amber-500/10 text-amber-700 dark:text-amber-400 border-amber-500/30'
            }`}
        >
            {online ? <RefreshCw size={14} className={isSyncing ? 'animate-spin' : ''} /> : <CloudOff size={14} />}
            {label}
        </button>
    );
}
