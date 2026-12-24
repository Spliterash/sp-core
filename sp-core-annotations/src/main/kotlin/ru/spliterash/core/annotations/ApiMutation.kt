package ru.spliterash.core.annotations

/** The CRUD mutations an [Api] entity exposes. A mutation that is not listed does not exist in the schema. */
public enum class ApiMutation {
    /** `createX(input)`. */
    CREATE,

    /** `updateX(id, expectedVersion, input)`. */
    UPDATE,

    /** `deleteX(id, expectedVersion)`. */
    DELETE,

    /**
     * `restoreX(input: { id, revision, expectedVersion })` of an audited entity: the inputs go back to a revision of its history, with
     * the rights to read the history and to update; a deleted record is created again, with the right to create.
     */
    RESTORE,
}
