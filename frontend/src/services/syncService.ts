import { addPending, cacheCategories, getCachedCategories, getPending, removePending, type PendingTransaction } from './offlineStore';
import { getCategories, pushPending, type Category } from './api';

export interface SyncStatus {
    isSyncing: boolean;
    pendingCount: number;
    lastSyncTime: string | null;
    error: string | null;
}

let userId: number | null = null;
let status: SyncStatus = { isSyncing: false, pendingCount: 0, lastSyncTime: null, error: null };
const listeners = new Set<(status: SyncStatus) => void>();

function update(changes: Partial<SyncStatus>) {
    status = { ...status, ...changes };
    listeners.forEach(listener => listener(status));
}

export function subscribeSyncStatus(listener: (status: SyncStatus) => void): () => void {
    listeners.add(listener);
    listener(status);
    return () => { listeners.delete(listener); };
}

/**
 * Sube los movimientos guardados sin conexión. Cada uno lleva un identificador propio, así que
 * reintentarlo no lo duplica y nunca se confunde con otro de igual fecha e importe.
 */
export async function syncPending(): Promise<number> {
    if (status.isSyncing || userId === null) return 0;
    const pending = await getPending(userId);
    update({ pendingCount: pending.length });
    if (!navigator.onLine) return 0;

    update({ isSyncing: true, error: null });
    let uploaded = 0;
    let error: string | null = null;
    try {
        if (pending.length > 0) {
            const result = await pushPending(pending);
            for (const item of result.created) {
                await removePending(item.local_id);
                uploaded++;
            }
            if (result.errors.length > 0) error = `${result.errors.length} movimientos no se han podido guardar.`;
        }
    } catch {
        error = 'No se han podido subir los movimientos pendientes.';
    }
    const remaining = await getPending(userId);
    update({
        isSyncing: false,
        pendingCount: remaining.length,
        error,
        lastSyncTime: error ? status.lastSyncTime : new Date().toISOString(),
    });
    if (uploaded > 0) window.dispatchEvent(new Event('transactionsChanged'));
    return uploaded;
}

export async function saveOffline(tx: Omit<PendingTransaction, 'id' | 'created_at' | 'user_id'>): Promise<void> {
    if (userId === null) throw new Error('Sin sesión');
    await addPending({ ...tx, user_id: userId });
    update({ pendingCount: (await getPending(userId)).length });
}

/** Categorías del servidor o, sin conexión, las últimas guardadas. */
export async function loadCategories(): Promise<Category[]> {
    try {
        const categories = await getCategories();
        await cacheCategories(categories);
        return categories;
    } catch (error) {
        const cached = await getCachedCategories();
        if (cached.length > 0) return cached;
        throw error;
    }
}

const ONE_HOUR = 60 * 60 * 1000;

export function startAutoSync(currentUserId: number): () => void {
    userId = currentUserId;
    const run = () => { void syncPending(); };
    run();
    const timer = window.setInterval(run, ONE_HOUR);
    window.addEventListener('online', run);
    return () => {
        window.clearInterval(timer);
        window.removeEventListener('online', run);
        userId = null;
    };
}
