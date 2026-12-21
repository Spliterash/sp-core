package ru.spliterash.core.gradle.analysis

/** Classification of a statically typed thrown value against the ApiException hierarchy. */
internal class ApiTypes(private val index: ClassIndex) {
    sealed interface Verdict {
        class Concrete(val classes: Set<String>) : Verdict
        data object Abstract : Verdict
        data object Opaque : Verdict
        data object Ignored : Verdict
    }

    fun isError(type: String): Boolean = index.isSubtype(type, API_EXCEPTION)

    fun classify(type: String): Verdict = when {
        type in OPAQUE -> Verdict.Opaque
        !isError(type) -> Verdict.Ignored
        index.isAbstract(type) -> Verdict.Abstract
        else -> Verdict.Concrete((listOf(type) + index.subtypes(type)).filter { !index.isAbstract(it) }.toCollection(LinkedHashSet()))
    }

    companion object {
        const val API_EXCEPTION = "ru/spliterash/core/annotations/ApiException"
        const val COMMON = "ru/spliterash/core/annotations/CommonErrorException"
        const val DOMAIN = "ru/spliterash/core/annotations/DomainErrorException"
        private val OPAQUE = setOf("java/lang/Throwable", "java/lang/Exception", "java/lang/RuntimeException")
    }
}
