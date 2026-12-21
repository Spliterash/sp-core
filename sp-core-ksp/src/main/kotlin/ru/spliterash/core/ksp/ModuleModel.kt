package ru.spliterash.core.ksp

data class ModuleModel(
    val entities: List<EntityModel>,
    val enums: List<EnumModel>,
    val json: List<JsonModel>,
    val errors: List<ErrorModel>,
    val actions: List<ActionModel>,
    val connections: List<ConnectionModel>,
    val references: List<ReferenceModel>,
    val dispatchers: List<DispatcherModel>,
    val filterOperations: List<FilterOperationModel> = emptyList(),
    val queries: List<NamedRootModel> = emptyList(),
    val subscriptions: List<NamedRootModel> = emptyList(),
    val templates: List<TemplateModel> = emptyList(),
    val securityPredicates: List<SecurityPredicateModel> = emptyList(),
)
