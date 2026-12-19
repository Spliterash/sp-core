package ru.spliterash.core.annotations

/**
 * Marks an entity that templates generate. It needs an `@Embedded` property of type `TemplateLink` and is an `@Api` entity; its
 * API type gets `templateLink` and the actions `revert`, `unlink` and `pushOverride` to and from the template.
 */
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CLASS)
public annotation class Templated
