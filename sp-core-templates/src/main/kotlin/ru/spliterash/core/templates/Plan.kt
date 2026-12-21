package ru.spliterash.core.templates

class Plan internal constructor(
    val instance: TemplateInstance,
    val fingerprint: String,
    val items: List<PlanItem>,
    val unchangedCount: Int,
    internal val work: Map<String, Work>,
    internal val resolved: Map<NodeValue.Lookup, Any?>,
)
