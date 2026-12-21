package ru.spliterash.core.graphql.query

/** Which to-one references of the rows are read together with them (a join), found from the selection of the query. */
class LoadPlan(val refs: Map<String, LoadPlan> = emptyMap()) {
    companion object {
        val NONE = LoadPlan()
    }
}
