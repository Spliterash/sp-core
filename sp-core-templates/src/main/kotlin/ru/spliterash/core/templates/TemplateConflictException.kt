package ru.spliterash.core.templates

import ru.spliterash.core.annotations.DomainErrorException

/** Instances with generated entities that a person changed cannot be removed with them; the keys are what must be looked at. */
class TemplateConflictException(val keys: List<String>) : DomainErrorException("The generated entities have been changed by hand: ${keys.joinToString()}")
