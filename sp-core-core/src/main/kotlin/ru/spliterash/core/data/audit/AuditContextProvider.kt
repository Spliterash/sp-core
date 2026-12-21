package ru.spliterash.core.data.audit

import org.slf4j.MDC
import java.util.UUID

/** Who is acting now and in which request. The application provides the bean (usually from the security context). */
fun interface AuditContextProvider {
    /** Id of the current author, or `null` for a system or anonymous action. */
    fun authorId(): UUID?

    /** Id of the current request; by default the `request.id` entry of the logging context, which the web layer sets. */
    fun requestId(): String? = MDC.get("request.id")
}
