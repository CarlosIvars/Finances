import { useCallback, useEffect, useState } from 'react';
import { notifyError } from '../lib/notify';
import { getBudgetComparison, type BudgetComparisonResponse } from '../services/api';

/** Presupuesto frente a gasto de un mes ('AAAA-MM'). Se recarga si cambian los movimientos. */
export function useBudgetComparison(month: string, trigger: unknown) {
    const [data, setData] = useState<BudgetComparisonResponse | null>(null);

    const reload = useCallback(async () => {
        try {
            setData(await getBudgetComparison(`${month}-01`));
        } catch (error) {
            notifyError(error, 'No se ha podido cargar el presupuesto.');
        }
    }, [month]);

    useEffect(() => {
        let active = true;
        getBudgetComparison(`${month}-01`)
            .then(result => { if (active) setData(result); })
            .catch(error => { if (active) notifyError(error, 'No se ha podido cargar el presupuesto.'); });
        return () => { active = false; };
    }, [month, trigger]);

    // No mostrar los datos del mes anterior mientras llega el nuevo.
    return { data: data?.month.startsWith(month) ? data : null, reload };
}
