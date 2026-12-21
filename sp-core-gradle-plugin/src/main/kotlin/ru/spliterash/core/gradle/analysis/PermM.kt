package ru.spliterash.core.gradle.analysis

/** One permission of the catalog the KSP step derived; [conditional] tells whether a role may attach a condition. */
internal class PermM(val key: String, val type: String?, val operation: String, val conditional: Boolean)
