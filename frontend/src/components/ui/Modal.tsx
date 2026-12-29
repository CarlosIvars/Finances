import { useEffect, useId, useRef } from 'react';
import { X } from 'lucide-react';

interface ModalProps {
    title: React.ReactNode;
    onClose: () => void;
    children: React.ReactNode;
    size?: 'md' | 'lg' | 'xl';
    footer?: React.ReactNode;
}

const WIDTHS = { md: 'max-w-md', lg: 'max-w-2xl', xl: 'max-w-4xl' };
const FOCUSABLE = 'a[href], button:not([disabled]), input:not([disabled]), select:not([disabled]), textarea:not([disabled]), iframe';
const openDialogs: symbol[] = [];

/** Diálogo accesible: se cierra con Escape, retiene el foco y lo devuelve al cerrarse. */
export function Modal({ title, onClose, children, size = 'md', footer }: ModalProps) {
    const titleId = useId();
    const panel = useRef<HTMLDivElement>(null);
    const close = useRef(onClose);
    useEffect(() => { close.current = onClose; });

    useEffect(() => {
        const me = Symbol('dialog');
        openDialogs.push(me);
        const previous = document.activeElement as HTMLElement | null;
        const element = panel.current;
        if (element && !element.contains(document.activeElement)) {
            (element.querySelector<HTMLElement>('[data-autofocus]') ?? element).focus();
        }
        document.body.style.overflow = 'hidden';

        const onKey = (event: KeyboardEvent) => {
            // Con varios diálogos abiertos, solo responde el de encima.
            if (openDialogs[openDialogs.length - 1] !== me || !element) return;
            if (event.key === 'Escape') {
                event.preventDefault();
                close.current();
            } else if (event.key === 'Tab') {
                const items = Array.from(element.querySelectorAll<HTMLElement>(FOCUSABLE)).filter(i => i.offsetParent !== null);
                if (items.length === 0) return;
                const [first, last] = [items[0], items[items.length - 1]];
                if (event.shiftKey && (document.activeElement === first || document.activeElement === element)) {
                    event.preventDefault();
                    last.focus();
                } else if (!event.shiftKey && document.activeElement === last) {
                    event.preventDefault();
                    first.focus();
                }
            }
        };
        document.addEventListener('keydown', onKey);
        return () => {
            document.removeEventListener('keydown', onKey);
            openDialogs.splice(openDialogs.indexOf(me), 1);
            if (openDialogs.length === 0) document.body.style.overflow = '';
            previous?.focus?.();
        };
    }, []);

    return (
        <div
            className="fixed inset-0 z-[70] flex items-end sm:items-center justify-center bg-black/60 backdrop-blur-sm sm:p-4"
            onMouseDown={event => { if (event.target === event.currentTarget) onClose(); }}
        >
            <div
                ref={panel}
                role="dialog"
                aria-modal="true"
                aria-labelledby={titleId}
                tabIndex={-1}
                className={`w-full ${WIDTHS[size]} max-h-[92dvh] flex flex-col bg-card border border-border rounded-t-2xl sm:rounded-2xl shadow-2xl outline-none`}
            >
                <div className="flex items-center justify-between gap-4 px-5 py-4 border-b border-border/60">
                    <h2 id={titleId} className="text-lg font-bold text-foreground min-w-0 truncate">{title}</h2>
                    <button onClick={onClose} aria-label="Cerrar" className="p-2 -mr-2 rounded-xl text-muted-foreground hover:text-foreground hover:bg-secondary">
                        <X size={20} />
                    </button>
                </div>
                <div className="p-5 overflow-y-auto">{children}</div>
                {footer && <div className="px-5 py-4 border-t border-border/60 flex flex-wrap justify-end gap-3">{footer}</div>}
            </div>
        </div>
    );
}
