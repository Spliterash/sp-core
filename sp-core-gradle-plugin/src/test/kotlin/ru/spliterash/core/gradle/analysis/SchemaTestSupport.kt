package ru.spliterash.core.gradle.analysis

internal fun fragment(name: String, text: String, origin: String = ":app") = Fragment(origin, "graphql/$name", text.trimIndent())

internal fun mutation(field: String, errors: Set<String> = emptySet(), owner: String = "app/Controller") =
    OperationErrors(EntryPoint(OperationKind.MUTATION, field, MethodRef(owner, field, "()Lapp/Result;")), errors)

internal fun errorInfos(vararg classes: String): Map<String, ErrorInfo> = classes.associate {
    it to ErrorInfo(ErrorNaming.typeName(it), it.replace('/', '.'), if (it.contains("NotFound")) ErrorCategory.COMMON else ErrorCategory.DOMAIN)
}
