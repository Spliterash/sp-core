package ru.spliterash.core.ksp

/** A template of the module: the declaration the instance and settings entities of the API are made from. */
data class TemplateModel(val name: String, val revision: Int, val fqn: String, val paramsFqn: String, val settingsFqn: String, val generates: List<String>)
