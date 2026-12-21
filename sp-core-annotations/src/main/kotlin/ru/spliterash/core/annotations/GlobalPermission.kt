package ru.spliterash.core.annotations

/** A permission that belongs to no entity: a function of a `GlobalActions` bean. */
public class GlobalPermission(
    /** Name of the global action. */
    public val name: String,
) : Permission("global.$name")
