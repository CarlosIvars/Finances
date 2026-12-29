import { CategoriesTreeView } from '../components/CategoriesTreeView';
import { PageHeader } from '../components/ui/PageHeader';

export function CategoriesPage({ onChanged }: { onChanged: () => void }) {
    return (
        <div>
            <PageHeader title="Categorías" description="Organiza tus gastos e ingresos. Los cambios llegan también a la app móvil al sincronizar." />
            <CategoriesTreeView onChanged={onChanged} />
        </div>
    );
}
