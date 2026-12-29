import { useEffect, useState } from 'react';
import { subscribeSyncStatus, type SyncStatus } from '../services/syncService';

export function useOnlineStatus(): boolean {
    const [online, setOnline] = useState(navigator.onLine);
    useEffect(() => {
        const refresh = () => setOnline(navigator.onLine);
        window.addEventListener('online', refresh);
        window.addEventListener('offline', refresh);
        return () => {
            window.removeEventListener('online', refresh);
            window.removeEventListener('offline', refresh);
        };
    }, []);
    return online;
}

export function useSyncStatus(): SyncStatus {
    const [status, setStatus] = useState<SyncStatus>({ isSyncing: false, pendingCount: 0, lastSyncTime: null, error: null });
    useEffect(() => subscribeSyncStatus(setStatus), []);
    return status;
}
