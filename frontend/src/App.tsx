import { lazy, Suspense, useCallback, useEffect, useRef, useState } from 'react';
import { Loader2 } from 'lucide-react';
import { authService, getTransactions, type AuthUser, type Transaction } from './services/api';
import { clearPrivateCaches } from './services/offlineStore';
import { startAutoSync } from './services/syncService';
import { notify, notifyError } from './lib/notify';
import { useTab } from './lib/routes';
import { ErrorBoundary } from './components/ErrorBoundary';
import { TransactionForm } from './components/TransactionForm';
import { Toaster } from './components/ui/Toaster';
import { Layout } from './components/layout/Layout';
import { LoginPage } from './pages/LoginPage';
import { RegisterPage } from './pages/RegisterPage';

// Cada sección se descarga al abrirla: la primera carga es mucho más ligera.
const AnalyticsPage = lazy(() => import('./pages/AnalyticsPage').then(m => ({ default: m.AnalyticsPage })));
const BankingPage = lazy(() => import('./pages/BankingPage').then(m => ({ default: m.BankingPage })));
const BudgetPage = lazy(() => import('./pages/BudgetPage').then(m => ({ default: m.BudgetPage })));
const CategoriesPage = lazy(() => import('./pages/CategoriesPage').then(m => ({ default: m.CategoriesPage })));
const Dashboard = lazy(() => import('./pages/Dashboard').then(m => ({ default: m.Dashboard })));
const DocumentsPage = lazy(() => import('./pages/DocumentsPage').then(m => ({ default: m.DocumentsPage })));
const ImportPage = lazy(() => import('./pages/ImportPage').then(m => ({ default: m.ImportPage })));
const InsightsPage = lazy(() => import('./pages/InsightsPage').then(m => ({ default: m.InsightsPage })));
const PrivacyPage = lazy(() => import('./pages/PrivacyPage').then(m => ({ default: m.PrivacyPage })));
const TaxPage = lazy(() => import('./pages/TaxPage').then(m => ({ default: m.TaxPage })));
const TransactionsPage = lazy(() => import('./pages/TransactionsPage').then(m => ({ default: m.TransactionsPage })));

const LAST_USER_KEY = 'financias_user';

const Spinner = () => (
    <div className="min-h-[50vh] flex items-center justify-center" role="status" aria-label="Cargando">
        <Loader2 className="animate-spin w-10 h-10 text-primary" />
    </div>
);

/** Último usuario con sesión, para poder abrir la app sin conexión. No contiene credenciales. */
function rememberedUser(): AuthUser | null {
    try {
        return JSON.parse(localStorage.getItem(LAST_USER_KEY) || 'null');
    } catch {
        return null;
    }
}

function App() {
    const [user, setUser] = useState<AuthUser | null>(null);
    const [checking, setChecking] = useState(true);
    const [authView, setAuthView] = useState<'login' | 'register'>('login');
    const [tab, navigate] = useTab();
    const [transactions, setTransactions] = useState<Transaction[] | null>(null);
    const [loadFailed, setLoadFailed] = useState(false);
    const [adding, setAdding] = useState(false);
    const hasData = useRef(false);

    const enter = useCallback((next: AuthUser) => {
        localStorage.setItem(LAST_USER_KEY, JSON.stringify(next));
        setUser(next);
    }, []);

    const leave = useCallback(async () => {
        localStorage.removeItem(LAST_USER_KEY);
        hasData.current = false;
        setUser(null);
        setTransactions(null);
        setAuthView('login');
        await clearPrivateCaches();
    }, []);

    useEffect(() => {
        // Tokens que guardaban versiones anteriores: ya no se usan.
        localStorage.removeItem('access_token');
        localStorage.removeItem('refresh_token');
        authService.getAuthStatus()
            .then(status => { if (status.authenticated && status.user) enter(status.user); })
            .catch(error => {
                // Sin respuesta del servidor (sin conexión) se abre con los datos guardados.
                const remembered = rememberedUser();
                if (!error.response && remembered) setUser(remembered);
            })
            .finally(() => setChecking(false));
    }, [enter]);

    const reload = useCallback(async () => {
        try {
            setTransactions(await getTransactions());
            hasData.current = true;
            setLoadFailed(false);
        } catch (error) {
            // Con datos en pantalla se conservan: un fallo de red no debe mostrarlo todo a cero.
            if (hasData.current) notifyError(error, 'No se han podido actualizar los movimientos.');
            else setLoadFailed(true);
        }
    }, []);

    useEffect(() => {
        // Vuelta de Google con la sesión ya abierta (vincular cuenta)
        const params = new URLSearchParams(window.location.search);
        if (!user || (!params.has('auth_error') && !params.has('login_success'))) return;
        if (params.has('auth_error')) {
            notify('error', params.get('auth_error') === 'email_mismatch'
                ? 'Esa cuenta de Google tiene un correo distinto al tuyo. No se ha vinculado.'
                : 'No se ha podido completar el acceso con Google.');
        }
        window.history.replaceState({}, '', window.location.pathname);
    }, [user]);

    useEffect(() => {
        const onExpired = () => {
            if (!user) return;
            void leave();
            notify('info', 'Tu sesión ha caducado. Vuelve a entrar.');
        };
        window.addEventListener('sessionExpired', onExpired);
        return () => window.removeEventListener('sessionExpired', onExpired);
    }, [user, leave]);

    const userId = user?.id;
    useEffect(() => {
        if (userId === undefined) return;
        const onChange = () => { void reload(); };
        window.addEventListener('transactionsChanged', onChange);
        onChange();
        const stop = startAutoSync(userId);
        return () => {
            window.removeEventListener('transactionsChanged', onChange);
            stop();
        };
    }, [userId, reload]);

    const handleLogout = async () => {
        try {
            await authService.logout();
        } catch (error) {
            // Sin cerrar la sesión en el servidor no se puede decir que está cerrada.
            notifyError(error, 'No se ha podido cerrar la sesión.');
            return;
        }
        await leave();
    };

    if (checking) return <Spinner />;

    if (!user) {
        return (
            <>
                {authView === 'register'
                    ? <RegisterPage onRegister={enter} onGoToLogin={() => setAuthView('login')} />
                    : <LoginPage onLogin={enter} onGoToRegister={() => setAuthView('register')} />}
                <Toaster />
            </>
        );
    }

    const renderContent = () => {
        if (loadFailed && !transactions) {
            return (
                <div role="alert" className="py-20 text-center">
                    <h2 className="text-xl font-bold mb-2">No se han podido cargar tus movimientos</h2>
                    <p className="text-muted-foreground mb-6">Comprueba tu conexión y vuelve a intentarlo.</p>
                    <button onClick={() => void reload()} className="px-5 py-2.5 rounded-xl bg-primary text-primary-foreground font-medium">
                        Reintentar
                    </button>
                </div>
            );
        }
        if (!transactions) return <Spinner />;

        switch (tab) {
            case 'transactions': return <TransactionsPage transactions={transactions} onChanged={reload} />;
            case 'budget': return <BudgetPage transactions={transactions} />;
            case 'analytics': return <AnalyticsPage transactions={transactions} />;
            case 'insights': return <InsightsPage transactions={transactions} onNavigate={navigate} />;
            case 'banking': return <BankingPage onChanged={reload} />;
            case 'documents': return <DocumentsPage transactions={transactions} onChanged={reload} />;
            case 'tax': return <TaxPage transactions={transactions} />;
            case 'categories': return <CategoriesPage onChanged={reload} />;
            case 'import': return <ImportPage onImported={reload} onNavigate={navigate} />;
            case 'privacy': return <PrivacyPage onAccountDeleted={leave} />;
            default: return <Dashboard transactions={transactions} onNavigate={navigate} onAdd={() => setAdding(true)} />;
        }
    };

    return (
        <>
            <Layout activeTab={tab} onTabChange={navigate} onLogout={handleLogout} onAdd={() => setAdding(true)} userName={user.first_name || user.username}>
                <ErrorBoundary key={tab}><Suspense fallback={<Spinner />}>{renderContent()}</Suspense></ErrorBoundary>
            </Layout>
            {adding && <TransactionForm onClose={() => setAdding(false)} onSaved={reload} />}
            <Toaster />
        </>
    );
}

export default App;
