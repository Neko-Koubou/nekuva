package org.nekosukuriputo.nekuva.core.db

import androidx.room.immediateTransaction
import androidx.room.useWriterConnection

suspend fun <T> MangaDatabase.withTransactionKmp(block: suspend () -> T): T =
    useWriterConnection { transactor ->
        if (transactor.inTransaction()) {
            block()
        } else {
            transactor.immediateTransaction {
                block()
            }
        }
    }
