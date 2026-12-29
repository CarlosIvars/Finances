import { LogOut } from 'lucide-react';
import { pathFor, type TabId } from '../../lib/routes';
import { GROUPS } from './navigation';

interface SidebarProps {
    activeTab: TabId;
    onTabChange: (tab: TabId) => void;
    onLogout: () => void;
}

/** Contenido del menú: lo comparten la barra lateral de escritorio y el menú «Más» del móvil. */
export function NavigationMenu({ activeTab, onTabChange, onLogout }: SidebarProps) {
    return (
        <>
            <nav aria-label="Principal" className="flex-1 p-3.5 overflow-y-auto space-y-5">
                {GROUPS.map(group => (
                    <div key={group.title}>
                        {group.title && (
                            <p className="px-3.5 mb-1.5 text-xs font-semibold text-muted-foreground">{group.title}</p>
                        )}
                        <ul className="space-y-1">
                            {group.items.map(({ id, label, icon: Icon }) => (
                                <li key={id}>
                                    <a
                                        href={pathFor(id)}
                                        aria-current={activeTab === id ? 'page' : undefined}
                                        onClick={event => {
                                            if (event.metaKey || event.ctrlKey) return;
                                            event.preventDefault();
                                            onTabChange(id);
                                        }}
                                        className={`flex items-center gap-3 px-3.5 py-2.5 rounded-xl text-sm font-medium transition-colors ${
                                            activeTab === id
                                                ? 'bg-primary text-primary-foreground shadow-sm'
                                                : 'text-muted-foreground hover:text-foreground hover:bg-secondary/80'
                                        }`}
                                    >
                                        <Icon size={20} />
                                        {label}
                                    </a>
                                </li>
                            ))}
                        </ul>
                    </div>
                ))}
            </nav>
            <div className="p-3.5 border-t border-border/60">
                <button
                    onClick={onLogout}
                    className="w-full flex items-center gap-3 px-3.5 py-2.5 rounded-xl text-destructive hover:bg-destructive/10 text-sm font-medium"
                >
                    <LogOut size={18} />
                    Cerrar sesión
                </button>
            </div>
        </>
    );
}

export function Sidebar(props: SidebarProps) {
    return (
        <aside className="hidden lg:flex w-64 h-screen fixed left-0 top-0 bg-card border-r border-border flex-col z-40">
            <div className="h-16 px-6 flex items-center gap-2.5 border-b border-border/60">
                <img src="/logo.png" alt="" className="w-8 h-8 object-contain" />
                <span className="text-xl font-bold text-foreground">FinancIAs</span>
            </div>
            <NavigationMenu {...props} />
        </aside>
    );
}
