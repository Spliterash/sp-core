package ru.spliterash.core.data.query

import org.hibernate.boot.model.FunctionContributions
import org.hibernate.boot.model.FunctionContributor
import org.hibernate.type.StandardBasicTypes

/** Registers the `pg_trgm` functions `search` and `search_rank` as typed HQL/Criteria functions. */
class SpCoreFunctionContributor : FunctionContributor {
    override fun contributeFunctions(functionContributions: FunctionContributions) {
        val types = functionContributions.typeConfiguration.basicTypeRegistry
        val registry = functionContributions.functionRegistry
        // `%>` is "the second argument is similar to a part of the first" and is what a gin_trgm_ops index supports.
        registry.patternDescriptorBuilder(SEARCH, "(?1 operator(public.%>) ?2)")
            .setExactArgumentCount(2)
            .setInvariantType(types.resolve(StandardBasicTypes.BOOLEAN))
            .register()
        registry.patternDescriptorBuilder(SEARCH_RANK, "word_similarity(?2, ?1)")
            .setExactArgumentCount(2)
            .setInvariantType(types.resolve(StandardBasicTypes.DOUBLE))
            .register()
    }

    companion object {
        const val SEARCH = "search"
        const val SEARCH_RANK = "search_rank"
    }
}
