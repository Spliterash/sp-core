package ru.spliterash.core.ksp

internal const val P = "ru.spliterash.core.annotations."

internal const val ENTITY = "jakarta.persistence.Entity"

internal const val BASE_ENTITY = "ru.spliterash.core.data.entity.BaseEntity"

internal const val STATE_HOLDER = "ru.spliterash.core.statemachine.StateHolder"

internal const val STATE_MACHINE = "ru.spliterash.core.statemachine.StateMachine"

internal val STATE_FIELDS = setOf("state", "stateEnteredAt", "stateDeadline")

internal const val TEMPLATE_DEFINITION = "ru.spliterash.core.templates.TemplateDefinition"

internal const val TEMPLATE_LINK = "ru.spliterash.core.templates.TemplateLink"

internal const val TEMPLATE_STATUS = "ru.spliterash.core.templates.TemplateStatus"

internal const val TEMPLATE_DELETE_MODE = "ru.spliterash.core.templates.TemplateDeleteMode"
