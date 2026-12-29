import { deleteDB, openDB, type DBSchema } from 'idb';
import type { Category } from './api';

export interface PendingTransaction {
    id: string;
    /** Dueño del movimiento: nunca se sube a la cuenta de otra persona que use el mismo navegador. */
    user_id: number;
    description: string;
    amount: number;
    category_id: number | null;
    date: string;
    type: 'income' | 'expense';
    created_at: string;
}

interface OfflineSchema extends DBSchema {
    pending: { key: string; value: PendingTransaction };
    categories: { key: number; value: Category };
}

const DB_NAME = 'financias-offline';

const getDB = () => openDB<OfflineSchema>(DB_NAME, 1, {
    upgrade(db) {
        db.createObjectStore('pending', { keyPath: 'id' });
        db.createObjectStore('categories', { keyPath: 'id' });
    },
});

export async function addPending(tx: Omit<PendingTransaction, 'id' | 'created_at'>): Promise<void> {
    const id = `web_${crypto.randomUUID?.() ?? `${Date.now()}_${Math.random().toString(36).slice(2)}`}`;
    await (await getDB()).put('pending', { ...tx, id, created_at: new Date().toISOString() });
}

export async function getPending(userId: number): Promise<PendingTransaction[]> {
    return (await (await getDB()).getAll('pending')).filter(tx => tx.user_id === userId);
}

export async function removePending(id: string): Promise<void> {
    await (await getDB()).delete('pending', id);
}

export async function cacheCategories(categories: Category[]): Promise<void> {
    const tx = (await getDB()).transaction('categories', 'readwrite');
    await tx.store.clear();
    for (const category of categories) await tx.store.put(category);
    await tx.done;
}

export async function getCachedCategories(): Promise<Category[]> {
    return (await getDB()).getAll('categories');
}

/** Al cerrar sesión no deben quedar datos financieros en el navegador. */
export async function clearPrivateCaches(): Promise<void> {
    try {
        await (await getDB()).clear('categories');
        await deleteDB('finanzas-offline'); // Base de datos de versiones anteriores.
        if ('caches' in window) await caches.delete('api-cache');
    } catch (error) {
        console.error('No se han podido borrar los datos locales', error);
    }
}
