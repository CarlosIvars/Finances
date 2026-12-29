import {
    Calculator, FileText, FolderTree, Import, Landmark, LayoutDashboard, PieChart, Receipt, Shield, Sparkles, Wallet,
    type LucideIcon,
} from 'lucide-react';
import type { TabId } from '../../lib/routes';

export interface NavItem {
    id: TabId;
    label: string;
    icon: LucideIcon;
}

export const PRIMARY: NavItem[] = [
    { id: 'dashboard', label: 'Inicio', icon: LayoutDashboard },
    { id: 'transactions', label: 'Movimientos', icon: Receipt },
    { id: 'budget', label: 'Presupuesto', icon: Wallet },
    { id: 'analytics', label: 'Análisis', icon: PieChart },
];

export const GROUPS: { title: string; items: NavItem[] }[] = [
    { title: '', items: PRIMARY },
    {
        title: 'Datos', items: [
            { id: 'import', label: 'Importar extracto', icon: Import },
            { id: 'banking', label: 'Bancos', icon: Landmark },
            { id: 'documents', label: 'Facturas', icon: FileText },
            { id: 'categories', label: 'Categorías', icon: FolderTree },
        ],
    },
    {
        title: 'Más', items: [
            { id: 'insights', label: 'Insights IA', icon: Sparkles },
            { id: 'tax', label: 'Renta (IRPF)', icon: Calculator },
            { id: 'privacy', label: 'Privacidad y cuenta', icon: Shield },
        ],
    },
];
