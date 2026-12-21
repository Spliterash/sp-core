package ru.spliterash.core.annotations

/** The CRUD mutations an [Api] entity exposes. A mutation that is not listed does not exist in the schema. */
public enum class ApiMutation {
    /** `createX(input)`. */
    CREATE,

    /** `updateX(id, expectedVersion, input)`. */
    UPDATE,

    /** `deleteX(id, expectedVersion)`. */
    DELETE,
}
