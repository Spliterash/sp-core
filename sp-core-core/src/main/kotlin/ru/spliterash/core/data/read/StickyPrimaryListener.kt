package ru.spliterash.core.data.read

import org.springframework.transaction.TransactionExecution
import org.springframework.transaction.TransactionExecutionListener

/** Tells the policy about every committed transaction that wrote. */
class StickyPrimaryListener(private val policy: StickyPrimaryPolicy) : TransactionExecutionListener {
    override fun afterCommit(transaction: TransactionExecution, commitFailure: Throwable?) {
        if (commitFailure == null && !transaction.isReadOnly) policy.onCommittedWrite()
    }
}
