import type { Category } from '../services/api';

interface CategorySelectProps {
    categories: Category[];
    value: number | null;
    onChange: (id: number | null) => void;
    /** Muestra solo categorías de ingreso o de gasto. */
    income?: boolean;
    id?: string;
    className?: string;
    emptyLabel?: string;
    'aria-label'?: string;
}

/** Todas las categorías, con las subcategorías bajo su categoría principal. */
export function CategorySelect({ categories, value, onChange, income, className = '', emptyLabel = 'Sin categoría', ...rest }: CategorySelectProps) {
    const usable = categories.filter(c => income === undefined || c.is_income === income || c.id === value);
    const byName = (a: Category, b: Category) => a.name.localeCompare(b.name, 'es');
    const ids = new Set(usable.map(c => c.id));
    const roots = usable.filter(c => !c.parent || !ids.has(c.parent)).sort(byName);

    return (
        <select
            {...rest}
            value={value ?? ''}
            onChange={event => onChange(event.target.value ? Number(event.target.value) : null)}
            className={`w-full bg-background border border-border rounded-xl px-3.5 py-2.5 text-sm text-foreground focus:outline-none focus:ring-2 focus:ring-primary ${className}`}
        >
            <option value="">{emptyLabel}</option>
            {roots.map(root => [
                <option key={root.id} value={root.id}>{root.name}</option>,
                ...usable.filter(c => c.parent === root.id).sort(byName).map(child => (
                    <option key={child.id} value={child.id}>{`\u00a0\u00a0\u00a0${root.name} › ${child.name}`}</option>
                )),
            ])}
        </select>
    );
}
