export type NoticeKind = 'success' | 'error' | 'info';
export interface Notice {
    id: number;
    kind: NoticeKind;
    text: string;
}

let nextId = 1;
const listeners = new Set<(notice: Notice) => void>();

export function notify(kind: NoticeKind, text: string): void {
    const notice = { id: nextId++, kind, text };
    listeners.forEach(listener => listener(notice));
}

export function onNotice(listener: (notice: Notice) => void): () => void {
    listeners.add(listener);
    return () => { listeners.delete(listener); };
}

interface ApiError {
    response?: { status?: number; data?: unknown };
}

/** Mensaje comprensible a partir de un error de la API. */
export function errorMessage(error: unknown, fallback: string): string {
    const response = (error as ApiError)?.response;
    if (!response) {
        return navigator.onLine ? `${fallback} Inténtalo de nuevo.` : 'No hay conexión a internet.';
    }
    if (response.status === 429) return 'Has hecho demasiadas peticiones seguidas. Espera un momento y prueba otra vez.';
    const data = response.data;
    if (data && typeof data === 'object') {
        const first = Object.values(data as Record<string, unknown>)[0];
        const text = Array.isArray(first) ? first[0] : first;
        if (typeof text === 'string' && response.status !== undefined && response.status < 500) return text;
    }
    return fallback;
}

export function notifyError(error: unknown, fallback: string): void {
    console.error(fallback, error);
    notify('error', errorMessage(error, fallback));
}
