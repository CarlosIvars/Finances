package com.carlosivars.financias.sync

import com.carlosivars.financias.data.TransactionEntity

/** El mismo movimiento se cambió en el móvil y en la web: decide la persona. */
data class MobileSyncConflict(
    val local: TransactionEntity,
    val server: TransactionEntity
)
