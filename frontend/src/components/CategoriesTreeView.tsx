import { useCallback, useEffect, useState } from 'react';
import { ChevronDown, ChevronRight, Loader2, Pencil, Plus, Trash2 } from 'lucide-react';
import { notify, notifyError } from '../lib/notify';
import { createCategory, deleteCategory, getCategoriesTree, updateCategory, type Category } from '../services/api';
import { loadCategories } from '../services/syncService';
import { CATEGORY_ICONS_LIST } from '../lib/categoryIcons';
import { CategoryBadge } from './CategoryBadge';
import { Button } from './ui/Button';
import { Modal } from './ui/Modal';

type Editing = { category?: Category; parent?: Category };

export function CategoriesTreeView({ onChanged }: { onChanged: () => void }) {
    const [tree, setTree] = useState<Category[] | null>(null);
    const [collapsed, setCollapsed] = useState<Set<number>>(new Set());
    const [editing, setEditing] = useState<Editing | null>(null);

    const load = useCallback(async () => {
        try {
            setTree(await getCategoriesTree());
        } catch (error) {
            notifyError(error, 'No se han podido cargar las categorías.');
            setTree(current => current ?? []);
        }
    }, []);
    useEffect(() => {
        let active = true;
        getCategoriesTree()
            .then(data => { if (active) setTree(data); })
            .catch(error => { if (active) { setTree([]); notifyError(error, 'No se han podido cargar las categorías.'); } });
        return () => { active = false; };
    }, []);

    const afterChange = async () => {
        await load();
        loadCategories().catch(() => { /* solo refresca la copia sin conexión */ });
        onChanged();
    };

    const remove = async (category: Category) => {
        const children = category.subcategories?.length ?? 0;
        const detail = [
            'Sus movimientos quedarán sin categoría y se borrarán sus presupuestos.',
            children > 0 ? 'Sus subcategorías pasarán a ser principales.' : '',
        ].join(' ');
        if (!window.confirm(`¿Eliminar «${category.name}»? ${detail}`)) return;
        try {
            await deleteCategory(category.id);
            notify('success', `Categoría «${category.name}» eliminada.`);
            await afterChange();
        } catch (error) {
            notifyError(error, 'No se ha podido eliminar la categoría.');
        }
    };

    const toggle = (id: number) => setCollapsed(current => {
        const next = new Set(current);
        if (!next.delete(id)) next.add(id);
        return next;
    });

    if (!tree) return <Loader2 className="w-8 h-8 mx-auto my-20 animate-spin text-primary" />;

    const renderRow = (node: Category, isChild: boolean) => {
        const children = node.subcategories ?? [];
        const open = !collapsed.has(node.id);
        return (
            <li key={node.id} className={isChild ? '' : 'bg-card border border-border rounded-2xl'}>
                <div className={`flex items-center gap-3 py-2.5 pr-2 ${isChild ? 'pl-12' : 'pl-2'}`}>
                    {!isChild && (children.length > 0 ? (
                        <button onClick={() => toggle(node.id)} aria-expanded={open} aria-label={`${open ? 'Ocultar' : 'Mostrar'} subcategorías de ${node.name}`} className="p-1.5 rounded-lg text-muted-foreground hover:bg-secondary">
                            {open ? <ChevronDown size={18} /> : <ChevronRight size={18} />}
                        </button>
                    ) : <span className="w-[30px]" />)}
                    <CategoryBadge categoryName={node.name} categoryColor={node.color} categoryIcon={node.icon} variant="icon-only" size={isChild ? 'sm' : 'md'} />
                    <span className={`flex-1 min-w-0 truncate text-sm ${isChild ? 'font-medium' : 'font-semibold'}`}>{node.name}</span>
                    <div className="flex items-center">
                        {!isChild && <IconButton label={`Añadir subcategoría a ${node.name}`} icon={<Plus size={18} />} onClick={() => setEditing({ parent: node })} />}
                        <IconButton label={`Editar ${node.name}`} icon={<Pencil size={16} />} onClick={() => setEditing({ category: node })} />
                        <IconButton label={`Eliminar ${node.name}`} icon={<Trash2 size={16} />} onClick={() => void remove(node)} />
                    </div>
                </div>
                {children.length > 0 && open && <ul className="pb-2">{children.map(child => renderRow(child, true))}</ul>}
            </li>
        );
    };

    return (
        <div className="space-y-8">
            <Button icon={<Plus size={18} />} onClick={() => setEditing({})}>Nueva categoría</Button>
            {[false, true].map(income => {
                const nodes = tree.filter(c => c.is_income === income);
                return (
                    <section key={String(income)}>
                        <h2 className="font-semibold text-lg mb-3">{income ? 'Ingresos' : 'Gastos'}</h2>
                        {nodes.length === 0
                            ? <p className="text-muted-foreground text-sm">No hay categorías.</p>
                            : <ul className="space-y-2">{nodes.map(node => renderRow(node, false))}</ul>}
                    </section>
                );
            })}
            {editing && (
                <CategoryForm
                    {...editing}
                    onClose={() => setEditing(null)}
                    onSaved={() => { setEditing(null); void afterChange(); }}
                />
            )}
        </div>
    );
}

function IconButton({ label, icon, onClick }: { label: string; icon: React.ReactNode; onClick: () => void }) {
    return (
        <button onClick={onClick} aria-label={label} title={label} className="p-2 rounded-lg text-muted-foreground hover:text-foreground hover:bg-secondary">
            {icon}
        </button>
    );
}

function CategoryForm({ category, parent, onClose, onSaved }: Editing & { onClose: () => void; onSaved: () => void }) {
    const [name, setName] = useState(category?.name ?? '');
    const [color, setColor] = useState(category?.color ?? parent?.color ?? '#10b981');
    const [icon, setIcon] = useState(category?.icon ?? parent?.icon ?? 'credit_card');
    const [isIncome, setIsIncome] = useState(category?.is_income ?? parent?.is_income ?? false);
    const [saving, setSaving] = useState(false);
    // Una subcategoría es siempre del mismo tipo que su categoría principal.
    const typeLocked = Boolean(parent || category?.parent);

    const submit = async (event: React.FormEvent) => {
        event.preventDefault();
        setSaving(true);
        const data = { name: name.trim(), color, icon, is_income: isIncome };
        try {
            if (category) await updateCategory(category.id, data);
            else await createCategory({ ...data, parent: parent?.id ?? null });
            notify('success', 'Categoría guardada.');
            onSaved();
        } catch (error) {
            notifyError(error, 'No se ha podido guardar la categoría.');
            setSaving(false);
        }
    };

    const title = category ? `Editar «${category.name}»` : parent ? `Nueva subcategoría de «${parent.name}»` : 'Nueva categoría';
    return (
        <Modal title={title} onClose={onClose}>
            <form onSubmit={submit} className="space-y-5">
                <div className="flex gap-3 items-end">
                    <div className="flex-1">
                        <label htmlFor="category-name" className="block text-sm font-medium mb-1.5">Nombre</label>
                        <input
                            id="category-name" data-autofocus required maxLength={100} value={name} onChange={e => setName(e.target.value)}
                            className="w-full bg-background border border-border rounded-xl px-3.5 py-2.5 text-sm focus:outline-none focus:ring-2 focus:ring-primary"
                        />
                    </div>
                    <div>
                        <label htmlFor="category-color" className="block text-sm font-medium mb-1.5">Color</label>
                        <input id="category-color" type="color" value={color} onChange={e => setColor(e.target.value)} className="w-14 h-[42px] rounded-xl bg-background border border-border p-1 cursor-pointer" />
                    </div>
                </div>
                {!typeLocked && (
                    <div role="radiogroup" aria-label="Tipo" className="flex gap-1 p-1 rounded-xl bg-secondary">
                        {[false, true].map(value => (
                            <button
                                key={String(value)} type="button" role="radio" aria-checked={isIncome === value} onClick={() => setIsIncome(value)}
                                className={`flex-1 py-2 rounded-lg text-sm font-semibold ${isIncome === value ? 'bg-card shadow-sm' : 'text-muted-foreground'}`}
                            >
                                {value ? 'Ingreso' : 'Gasto'}
                            </button>
                        ))}
                    </div>
                )}
                <fieldset>
                    <legend className="text-sm font-medium mb-1.5">Icono</legend>
                    <div className="grid grid-cols-6 sm:grid-cols-8 gap-2">
                        {CATEGORY_ICONS_LIST.map(({ value, icon: Icon, label }) => (
                            <button
                                key={value} type="button" title={label} aria-label={label} aria-pressed={icon === value} onClick={() => setIcon(value)}
                                className={`aspect-square flex items-center justify-center rounded-xl border ${icon === value ? 'bg-primary text-primary-foreground border-primary' : 'border-border text-muted-foreground hover:text-foreground'}`}
                            >
                                <Icon className="w-5 h-5" />
                            </button>
                        ))}
                    </div>
                </fieldset>
                <Button type="submit" size="lg" className="w-full" loading={saving} disabled={!name.trim()}>Guardar</Button>
            </form>
        </Modal>
    );
}
