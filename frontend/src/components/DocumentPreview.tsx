import { ExternalLink } from 'lucide-react';
import type { DocumentItem } from '../services/api';
import { Modal } from './ui/Modal';

export function DocumentPreview({ document, onClose }: { document: DocumentItem; onClose: () => void }) {
    const isImage = document.mime_type.includes('image');
    return (
        <Modal
            title={document.file_name}
            size="xl"
            onClose={onClose}
            footer={(
                <a href={document.url} target="_blank" rel="noopener noreferrer" className="inline-flex items-center gap-2 text-sm font-semibold text-primary hover:underline">
                    <ExternalLink size={16} /> Abrir en otra pestaña
                </a>
            )}
        >
            {isImage
                ? <img src={document.url} alt={document.file_name} className="max-h-[65dvh] mx-auto object-contain rounded-lg" />
                : <iframe src={document.url} title={document.file_name} className="w-full h-[65dvh] rounded-lg bg-white" />}
        </Modal>
    );
}
