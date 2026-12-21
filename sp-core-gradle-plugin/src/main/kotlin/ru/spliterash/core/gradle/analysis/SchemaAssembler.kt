package ru.spliterash.core.gradle.analysis

import graphql.Directives
import graphql.language.Definition
import graphql.language.DirectiveDefinition
import graphql.language.FieldDefinition
import graphql.language.InputObjectTypeDefinition
import graphql.language.InputValueDefinition
import graphql.language.InterfaceTypeDefinition
import graphql.language.NonNullType
import graphql.language.ObjectTypeDefinition
import graphql.language.ObjectTypeExtensionDefinition
import graphql.language.SDLDefinition
import graphql.language.SDLExtensionDefinition
import graphql.language.SchemaDefinition
import graphql.language.TypeDefinition
import graphql.language.TypeName
import graphql.language.UnionTypeDefinition
import graphql.parser.InvalidSyntaxException
import graphql.parser.Parser
import graphql.schema.GraphQLSchemaElement
import graphql.schema.GraphQLUnionType
import graphql.schema.GraphqlTypeComparatorEnvironment
import graphql.schema.GraphqlTypeComparatorRegistry
import graphql.schema.idl.SchemaPrinter
import graphql.schema.idl.TypeDefinitionRegistry
import graphql.schema.idl.UnExecutableSchemaGenerator
import graphql.schema.idl.errors.SchemaProblem

/**
 * Merges the schema fragments, replaces the result of every Mutation field by a flat union with the derived errors,
 * validates the outcome with graphql-java and prints it sorted by name.
 */
internal object SchemaAssembler {
    private val ERROR_INTERFACES = listOf("ApiError", "CommonError", "DomainError")

    // Provided by the runtime (sp-core-graphql, sp-core-persisted-queries), with a result union declared in a fragment.
    private val RUNTIME_MUTATIONS = setOf("scheduleOperation", "cancelScheduledOperation", "uploadPersistedQueries", "reloadPersistedQueries", "applyTemplate", "bulkApplyTemplates", "restoreTemplateKeys")

    // Everything is sorted by name except the members of a union: the result type must stay first.
    private val comparators = object : GraphqlTypeComparatorRegistry {
        override fun <T : GraphQLSchemaElement> getComparator(env: GraphqlTypeComparatorEnvironment): Comparator<in T> =
            if (env.parentType == GraphQLUnionType::class.java) Comparator { _, _ -> 0 }
            else GraphqlTypeComparatorRegistry.BY_NAME_REGISTRY.getComparator(env)
    }

    // Built-in directives are the same in every schema and only add noise (and graphql-java version dependence).
    private val PRINT_OPTIONS = SchemaPrinter.Options.defaultOptions()
        .setComparators(comparators)
        .includeDirectiveDefinition { name -> !Directives.isBuiltInDirective(name) }

    fun assemble(
        fragments: List<Fragment>,
        operations: List<OperationErrors>,
        errors: Map<String, ErrorInfo>,
        mappings: List<MappingField> = emptyList(),
        directives: List<Pair<String, String>> = emptyList(),
    ): String {
        val problems = ArrayList<String>()
        val merged = withSubscriptionArguments(merge(fragments, problems), mappings)
        val definitions = DirectiveApplier.apply(merged + mappingDefinitions(mappings, merged), directives, problems)
        if (problems.isNotEmpty()) throw SpCoreAnalysisException(problems.joinToString("\n"))

        val mutation = foldMutation(definitions)
        val others = definitions.filterNot { it === mutation.base || it in mutation.extensions }
        val handlers = operations.filter { it.entry.kind == OperationKind.MUTATION }
        val objectTypes = others.filter { it is ObjectTypeDefinition && it !is SDLExtensionDefinition }.associateBy { (it as ObjectTypeDefinition).name }
        val typeNames = others.filterIsInstance<TypeDefinition<*>>().filter { it !is SDLExtensionDefinition }.map { it.name }.toSet()

        checkHandlers(mutation.fields, handlers, problems)
        val generated = ArrayList<Definition<*>>()
        val usedErrors = sortedSetOf<String>()
        val fields = mutation.fields.map { field ->
            val handler = handlers.firstOrNull { it.entry.field == field.name } ?: return@map field
            rewrite(field, handler, errors, objectTypes, typeNames, generated, usedErrors, problems)
        }
        if (problems.isNotEmpty()) throw SpCoreAnalysisException(problems.joinToString("\n"))

        generated += errorInterfaces()
        checkMutationArguments(mutation.fields, (others + generated).filter { it is InputObjectTypeDefinition && it !is SDLExtensionDefinition }.map { (it as InputObjectTypeDefinition).name }.toSet(), problems)
        for (type in usedErrors) {
            val info = errors.values.first { it.type == type }
            if (type in typeNames) problems += "Error type '$type' (${info.className}) clashes with a type declared in the schema fragments"
            generated += errorType(info)
        }
        if (mutation.exists) generated += (mutation.base ?: ObjectTypeDefinition.newObjectTypeDefinition().name("Mutation").build())
            .transform { it.fieldDefinitions(fields) }
        if (problems.isNotEmpty()) throw SpCoreAnalysisException(problems.joinToString("\n"))

        val registry = TypeDefinitionRegistry()
        for (d in others + generated) registry.add(d as SDLDefinition<*>).ifPresent { problems += it.message }
        if (problems.isNotEmpty()) throw SpCoreAnalysisException(problems.joinToString("\n"))

        val schema = try {
            UnExecutableSchemaGenerator.makeUnExecutableSchema(registry)
        } catch (e: SchemaProblem) {
            throw SpCoreAnalysisException("The assembled GraphQL schema is invalid:\n" + e.errors.joinToString("\n") { " - ${it.message}" })
        }
        return SchemaPrinter(PRINT_OPTIONS).print(schema).trim() + "\n"
    }

    /**
     * `@ApiSubscription` declares `name: Entity!` without arguments; the handler's `@SubscriptionMapping` signature is what the client
     * calls, so its field (with the arguments) replaces the generated one.
     */
    private fun withSubscriptionArguments(definitions: List<Definition<*>>, mappings: List<MappingField>): List<Definition<*>> {
        val own = mappings.filter { it.parent == "Subscription" }.associateBy { it.name }
        if (own.isEmpty()) return definitions
        return definitions.map { d ->
            if (d !is ObjectTypeDefinition || d is SDLExtensionDefinition || d.name != "Subscription") d
            else d.transform { b ->
                b.fieldDefinitions(d.fieldDefinitions.map { f ->
                    val mapping = own[f.name] ?: return@map f
                    (Parser().parseDocument("extend type Subscription {\n  ${mapping.sdl}\n}").definitions.single() as ObjectTypeDefinition).fieldDefinitions.single()
                })
            }
        }
    }

    /** Fields of handwritten mapping methods that no fragment declares yet; a declared field wins. */
    private fun mappingDefinitions(mappings: List<MappingField>, declared: List<Definition<*>>): List<Definition<*>> {
        val known = declared.filterIsInstance<ObjectTypeDefinition>().flatMap { t -> t.fieldDefinitions.map { t.name to it.name } }.toSet()
        val result = ArrayList<Definition<*>>()
        for ((parent, fields) in mappings.filter { (it.parent to it.name) !in known }.groupBy { it.parent }.toSortedMap()) {
            val document = Parser().parseDocument("extend type $parent {\n" + fields.joinToString("\n") { "  " + it.sdl } + "\n}")
            result += document.definitions
            if (parent == "Query" && declared.none { it is ObjectTypeDefinition && it !is SDLExtensionDefinition && it.name == "Query" }) {
                result += ObjectTypeDefinition.newObjectTypeDefinition().name("Query").build()
            }
        }
        return result
    }

    private fun merge(fragments: List<Fragment>, problems: MutableList<String>): List<Definition<*>> {
        val origins = HashMap<String, String>()
        val result = ArrayList<Definition<*>>()
        for (fragment in fragments.sortedWith(compareBy({ it.origin }, { it.name }))) {
            val where = "${fragment.name} (${fragment.origin})"
            val document = try {
                // Схема приложения одним фрагментом легко превышает 15 000 токенов запросного разбора.
                Parser().parseDocument(graphql.parser.ParserEnvironment.newParserEnvironment().document(fragment.text).parserOptions(graphql.parser.ParserOptions.getDefaultSdlParserOptions()).build())
            } catch (e: InvalidSyntaxException) {
                problems += "Cannot parse $where: ${e.message}"
                continue
            }
            for (d in document.definitions) {
                val key = when {
                    d is SDLExtensionDefinition -> null
                    d is SchemaDefinition -> "schema"
                    d is DirectiveDefinition -> "@${d.name}"
                    d is TypeDefinition<*> -> d.name
                    else -> null
                }
                if (key != null) {
                    val previous = origins.putIfAbsent(key, where)
                    if (previous != null) problems += "Definition '$key' is declared in both $previous and $where"
                }
                result += d
            }
        }
        return result
    }

    private class MutationFolding(val base: ObjectTypeDefinition?, val extensions: List<Definition<*>>, val fields: List<FieldDefinition>) {
        val exists get() = base != null || extensions.isNotEmpty()
    }

    private fun foldMutation(definitions: List<Definition<*>>): MutationFolding {
        val base = definitions.firstOrNull { it is ObjectTypeDefinition && it !is SDLExtensionDefinition && it.name == "Mutation" } as ObjectTypeDefinition?
        val extensions = definitions.filter { it is ObjectTypeExtensionDefinition && it.name == "Mutation" }
        val fields = (listOfNotNull(base) + extensions.map { it as ObjectTypeDefinition }).flatMap { it.fieldDefinitions }
        return MutationFolding(base, extensions, fields)
    }

    private fun checkHandlers(fields: List<FieldDefinition>, handlers: List<OperationErrors>, problems: MutableList<String>) {
        val declared = fields.map { it.name }
        declared.groupingBy { it }.eachCount().filterValues { it > 1 }.keys.forEach { problems += "Mutation.$it is declared more than once" }
        for (name in declared.distinct()) {
            val matching = handlers.filter { it.entry.field == name }
            when {
                matching.isEmpty() && name in RUNTIME_MUTATIONS -> Unit
                matching.isEmpty() -> problems += "Mutation.$name has no handler (expected a method with @MutationMapping)"
                matching.size > 1 -> problems += "Mutation.$name has several handlers: ${matching.joinToString { it.entry.method.key }}"
            }
        }
        for (h in handlers) if (h.entry.field !in declared) problems += "Handler ${h.entry.method.key} maps to Mutation.${h.entry.field}, which is not declared in the schema"
    }

    /**
     * A mutation takes nothing or one `input: <InputObject>!`. Only `update*` may address the record by `id` (or `<holder>Id`) and
     * `expectedVersion` next to its `input`.
     */
    private fun checkMutationArguments(fields: List<FieldDefinition>, inputTypes: Set<String>, problems: MutableList<String>) {
        fun typeOf(arg: InputValueDefinition): TypeName? = (arg.type as? NonNullType)?.type as? TypeName
        fun isInput(arg: InputValueDefinition) = arg.name == "input" && typeOf(arg)?.name in inputTypes
        fun isId(arg: InputValueDefinition) = (arg.name == "id" || arg.name.endsWith("Id")) && typeOf(arg)?.name == "ID"
        fun isVersion(arg: InputValueDefinition) = arg.name == "expectedVersion" && ((arg.type as? NonNullType)?.type ?: arg.type).let { it is TypeName && it.name == "Int" }
        for (field in fields) {
            val args = field.inputValueDefinitions
            if (args.isEmpty() || (args.size == 1 && isInput(args.single()))) continue
            val update = field.name.startsWith("update") && args.count(::isInput) == 1 && args.count(::isId) == 1 && args.count(::isVersion) <= 1 &&
                args.all { isInput(it) || isId(it) || isVersion(it) }
            if (!update) {
                problems += "Mutation.${field.name}(${args.joinToString { it.name }}) breaks the argument contract: a mutation takes no arguments or a single 'input: <InputObject>!'; " +
                    "only update* mutations may also take an id (or <holder>Id: ID!) and expectedVersion: Int next to their input"
            }
        }
    }

    private fun rewrite(
        field: FieldDefinition,
        handler: OperationErrors,
        errors: Map<String, ErrorInfo>,
        objectTypes: Map<String, Definition<*>>,
        typeNames: Set<String>,
        generated: MutableList<Definition<*>>,
        usedErrors: MutableSet<String>,
        problems: MutableList<String>,
    ): FieldDefinition {
        val type = field.type
        val nonNull = type is NonNullType
        val resultName = ((if (type is NonNullType) type.type else type) as? TypeName)?.name
        if (resultName == null || resultName !in objectTypes) {
            problems += "The result of mutation '${field.name}' must be an object type, but it is declared as '${resultName ?: "a list"}'"
            return field
        }
        val unionName = field.name.replaceFirstChar { it.uppercase() } + "Result"
        if (unionName in typeNames) {
            problems += "Cannot create union '$unionName' for mutation '${field.name}': a type with this name already exists"
            return field
        }
        val errorTypes = handler.errors.map { errors.getValue(it).type }.sorted()
        usedErrors += errorTypes
        generated += UnionTypeDefinition.newUnionTypeDefinition().name(unionName)
            .memberTypes((listOf(resultName) + errorTypes).map { TypeName.newTypeName(it).build() }).build()
        val unionType = TypeName.newTypeName(unionName).build()
        return field.transform { it.type(if (nonNull) NonNullType.newNonNullType(unionType).build() else unionType) }
    }

    private fun errorInterfaces(): List<Definition<*>> = ERROR_INTERFACES.map { name ->
        val builder = InterfaceTypeDefinition.newInterfaceTypeDefinition().name(name).definitions(codeAndMessage())
        if (name != "ApiError") builder.implementz(TypeName.newTypeName("ApiError").build())
        builder.build()
    }

    private fun errorType(info: ErrorInfo): ObjectTypeDefinition {
        val category = if (info.category == ErrorCategory.COMMON) "CommonError" else "DomainError"
        return ObjectTypeDefinition.newObjectTypeDefinition().name(info.type)
            .implementz(TypeName.newTypeName("ApiError").build()).implementz(TypeName.newTypeName(category).build())
            .fieldDefinitions(codeAndMessage() + info.fields.map { field(it) }).build()
    }

    private fun field(line: String): FieldDefinition {
        val (name, type) = line.split(": ", limit = 2)
        return FieldDefinition.newFieldDefinition().name(name).type(Parser.parseType(type)).build()
    }

    private fun codeAndMessage(): List<FieldDefinition> = listOf("code", "message").map {
        FieldDefinition.newFieldDefinition().name(it).type(NonNullType.newNonNullType(TypeName.newTypeName("String").build()).build()).build()
    }
}
