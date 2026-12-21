package ru.spliterash.core.gradle.analysis

/** A call (or lambda creation or event publication) with all its possible targets. */
internal class CallSite(override val covering: List<Handler>, override val line: Int, val targets: List<MethodRef>) : Site
