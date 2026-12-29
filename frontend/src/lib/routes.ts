import { useCallback, useEffect, useState } from 'react';

export type TabId =
    | 'dashboard' | 'transactions' | 'budget' | 'analytics' | 'insights' | 'banking'
    | 'documents' | 'tax' | 'categories' | 'import' | 'privacy';

const PATHS: Record<TabId, string> = {
    dashboard: '/',
    transactions: '/movimientos',
    budget: '/presupuesto',
    analytics: '/analisis',
    insights: '/insights',
    banking: '/bancos',
    documents: '/facturas',
    tax: '/renta',
    categories: '/categorias',
    import: '/importar',
    privacy: '/privacidad',
};

function tabFromLocation(): TabId {
    const params = new URLSearchParams(window.location.search);
    // Vueltas de servicios externos (Gmail, bancos) con parámetros en la raíz.
    if (params.has('connection')) return 'banking';
    if (params.has('gmail_connected') || params.has('gmail_error')) return 'documents';
    const requested = params.get('tab');
    if (requested && requested in PATHS) return requested as TabId;
    const path = window.location.pathname.replace(/\/+$/, '') || '/';
    return (Object.keys(PATHS) as TabId[]).find(id => PATHS[id] === path) ?? 'dashboard';
}

/** Cada sección tiene su dirección: recargar y el botón atrás funcionan como se espera. */
export function useTab(): [TabId, (tab: TabId) => void] {
    const [tab, setTab] = useState<TabId>(tabFromLocation);

    useEffect(() => {
        const onPop = () => setTab(tabFromLocation());
        window.addEventListener('popstate', onPop);
        return () => window.removeEventListener('popstate', onPop);
    }, []);

    const navigate = useCallback((next: TabId) => {
        if (window.location.pathname !== PATHS[next] || window.location.search) {
            window.history.pushState({}, '', PATHS[next]);
        }
        setTab(next);
        window.scrollTo(0, 0);
    }, []);

    return [tab, navigate];
}

export const pathFor = (tab: TabId): string => PATHS[tab];
