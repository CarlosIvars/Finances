import { useEffect, useState } from 'react';
import { AlertCircle, CheckCircle2, Info, X } from 'lucide-react';
import { onNotice, type Notice } from '../../lib/notify';

const STYLES = {
    success: { icon: CheckCircle2, color: 'text-emerald-500' },
    error: { icon: AlertCircle, color: 'text-destructive' },
    info: { icon: Info, color: 'text-primary' },
};

export function Toaster() {
    const [notices, setNotices] = useState<Notice[]>([]);
    const close = (id: number) => setNotices(current => current.filter(n => n.id !== id));

    useEffect(() => onNotice(notice => {
        setNotices(current => [...current.slice(-2), notice]);
        window.setTimeout(() => close(notice.id), notice.kind === 'error' ? 8000 : 4000);
    }), []);

    return (
        <div
            className="fixed z-[80] left-4 right-4 bottom-24 md:left-auto md:right-6 md:bottom-24 md:w-96 space-y-2 pointer-events-none"
            role="status"
            aria-live="polite"
        >
            {notices.map(notice => {
                const { icon: Icon, color } = STYLES[notice.kind];
                return (
                    <div key={notice.id} className="pointer-events-auto flex items-start gap-3 p-3.5 rounded-xl bg-card border border-border shadow-xl text-sm">
                        <Icon size={18} className={`${color} shrink-0 mt-0.5`} />
                        <span className="flex-1 text-foreground font-medium">{notice.text}</span>
                        <button onClick={() => close(notice.id)} aria-label="Cerrar aviso" className="text-muted-foreground hover:text-foreground">
                            <X size={16} />
                        </button>
                    </div>
                );
            })}
        </div>
    );
}
