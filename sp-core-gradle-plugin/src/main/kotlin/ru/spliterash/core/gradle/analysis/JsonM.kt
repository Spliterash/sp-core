package ru.spliterash.core.gradle.analysis

internal class JsonM(val name: String, val className: String, val poly: Boolean, val parent: String?, val fields: List<FieldM>, val subtypes: List<Pair<String, String>>)
