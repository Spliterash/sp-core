package ru.spliterash.core.annotations

/** Custom operations on one entity: every `@Action` function becomes a mutation that loads the entity and checks permission and version. */
public interface EntityActions<E : Any>
