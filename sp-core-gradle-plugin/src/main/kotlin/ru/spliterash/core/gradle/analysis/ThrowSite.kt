package ru.spliterash.core.gradle.analysis

/** A throw instruction. [direct] are error classes known without the fixed point; [rethrows] are handlers whose caught set is thrown again. */
internal class ThrowSite(override val covering: List<Handler>, override val line: Int, val direct: Set<String>, val rethrows: Set<Int>) : Site
