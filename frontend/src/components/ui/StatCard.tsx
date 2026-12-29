import { ArrowDownRight, ArrowUpRight, Wallet, type LucideIcon } from 'lucide-react';
import { formatMoney } from '../../lib/format';
import { Card } from './Card';

interface StatCardProps {
    title: string;
    value: number;
    type: 'balance' | 'income' | 'expense';
    description?: string;
}

const STYLES: Record<StatCardProps['type'], { icon: LucideIcon; box: string }> = {
    balance: { icon: Wallet, box: 'bg-primary/10 border-primary/20 text-primary' },
    income: { icon: ArrowUpRight, box: 'bg-emerald-500/10 border-emerald-500/20 text-emerald-600 dark:text-emerald-400' },
    expense: { icon: ArrowDownRight, box: 'bg-red-500/10 border-red-500/20 text-red-600 dark:text-red-400' },
};

export function StatCard({ title, value, type, description }: StatCardProps) {
    const { icon: Icon, box } = STYLES[type];
    return (
        <Card>
            <div className="flex items-start justify-between gap-3">
                <div className="min-w-0">
                    <p className="text-muted-foreground text-sm font-medium mb-1">{title}</p>
                    <p className="text-2xl xl:text-3xl font-bold tabular-nums text-foreground">{formatMoney(value)}</p>
                    {description && <p className="text-xs text-muted-foreground mt-1.5">{description}</p>}
                </div>
                <div className={`h-10 w-10 shrink-0 rounded-xl flex items-center justify-center border ${box}`}>
                    <Icon className="w-5 h-5" />
                </div>
            </div>
        </Card>
    );
}
