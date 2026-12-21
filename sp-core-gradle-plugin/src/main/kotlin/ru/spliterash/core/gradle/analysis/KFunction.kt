package ru.spliterash.core.gradle.analysis

import kotlin.metadata.jvm.signature

/** The Kotlin signature of a function: the types the JVM descriptor has erased (nullability, generics). */
internal class KFunction(val name: String, val parameters: List<Pair<String, KType>>, val returnType: KType)
