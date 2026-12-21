package ru.spliterash.core.templates

/** Whether the data of an instance is behind its template: `STALE` after a change of the parameters, the settings or the revision. */
enum class TemplateStatus { NEVER_APPLIED, UP_TO_DATE, STALE }
