import { Component, type ReactNode } from 'react';

/** Un fallo en una sección muestra un aviso en ella; el resto de la app sigue funcionando. */
export class ErrorBoundary extends Component<{ children: ReactNode }, { failed: boolean }> {
    state = { failed: false };

    static getDerivedStateFromError() {
        return { failed: true };
    }

    componentDidCatch(error: unknown) {
        console.error('Error en la pantalla:', error);
    }

    render() {
        if (!this.state.failed) return this.props.children;
        return (
            <div role="alert" className="py-20 text-center">
                <h2 className="text-xl font-bold text-foreground mb-2">Esta sección no se ha podido mostrar</h2>
                <p className="text-muted-foreground mb-6">Tus datos están a salvo. Puedes reintentarlo o ir a otra sección.</p>
                <button
                    onClick={() => this.setState({ failed: false })}
                    className="px-5 py-2.5 rounded-xl bg-primary text-primary-foreground font-medium"
                >
                    Reintentar
                </button>
            </div>
        );
    }
}
