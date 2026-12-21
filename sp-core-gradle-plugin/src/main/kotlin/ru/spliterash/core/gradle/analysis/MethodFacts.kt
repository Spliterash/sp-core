package ru.spliterash.core.gradle.analysis

/** What one method contributes to the analysis independently of the other methods. */
internal class MethodFacts(val ref: MethodRef, val sites: List<Site>, val abstractThrows: List<Problem>, val opaqueThrows: List<Problem>)
