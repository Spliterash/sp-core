package ru.spliterash.core.gradle.analysis

import graphql.language.Definition
import graphql.language.Directive
import graphql.language.DirectivesContainer
import graphql.language.EnumTypeDefinition
import graphql.language.EnumValueDefinition
import graphql.language.FieldDefinition
import graphql.language.InputObjectTypeDefinition
import graphql.language.InputValueDefinition
import graphql.language.InterfaceTypeDefinition
import graphql.language.ObjectTypeDefinition
import graphql.language.ObjectTypeExtensionDefinition
import graphql.language.SDLExtensionDefinition
import graphql.language.TypeDefinition
import graphql.language.UnionTypeDefinition
import graphql.parser.InvalidSyntaxException
import graphql.parser.Parser

/**
 * Puts the directives contributed by modules on the definitions of the assembled schema.
 * A target is `Type`, `Type.field` (field, input field or enum value) or `Type.field(argument)`.
 */
internal object DirectiveApplier {
    fun apply(definitions: List<Definition<*>>, applications: List<Pair<String, String>>, problems: MutableList<String>): List<Definition<*>> {
        var result = definitions
        for ((target, text) in applications) {
            val directive = parse(text)
            if (directive == null) {
                problems += "Directive `$text` for $target cannot be parsed"
                continue
            }
            val (type, member) = target.substringBefore('(').let { it.substringBefore('.') to it.substringAfter('.', "") }
            val argument = target.substringAfter('(', "").removeSuffix(")")
            var applied = false
            result = result.map { d ->
                if (d !is TypeDefinition<*> || d.name != type) return@map d
                val extension = d is SDLExtensionDefinition
                when {
                    member.isEmpty() && !extension -> withDirective(d, directive).also { applied = true }
                    member.isEmpty() -> d
                    else -> onMember(d, member, argument, directive) { applied = true }
                }
            }
            if (!applied) problems += "The target $target of directive $text is not in the schema"
        }
        return result
    }

    private fun parse(text: String): Directive? = try {
        (Parser().parseDocument("type T $text { a: Int }").definitions.single() as ObjectTypeDefinition).directives.single()
    } catch (e: InvalidSyntaxException) {
        null
    } catch (e: NoSuchElementException) {
        null
    }

    private fun withDirective(d: Definition<*>, directive: Directive): Definition<*> = when (d) {
        is ObjectTypeDefinition -> d.transform { it.directive(directive) }
        is InterfaceTypeDefinition -> d.transform { it.directive(directive) }
        is InputObjectTypeDefinition -> d.transform { it.directive(directive) }
        is EnumTypeDefinition -> d.transform { it.directive(directive) }
        is UnionTypeDefinition -> d.transform { it.directive(directive) }
        else -> d
    }

    private fun onMember(d: Definition<*>, member: String, argument: String, directive: Directive, hit: () -> Unit): Definition<*> {
        fun field(f: FieldDefinition): FieldDefinition = when {
            f.name != member -> f
            argument.isEmpty() -> f.transform { it.directive(directive) }.also { hit() }
            else -> f.transform { b ->
                b.inputValueDefinitions(f.inputValueDefinitions.map { a -> if (a.name == argument) a.transform { it.directive(directive) }.also { hit() } else a })
            }
        }
        fun input(f: InputValueDefinition) = if (f.name == member) f.transform { it.directive(directive) }.also { hit() } else f
        return when (d) {
            is ObjectTypeDefinition -> {
                val fields = d.fieldDefinitions.map(::field)
                when {
                    // An extension stays an extension, and one without the member is not touched at all.
                    fields.indices.all { fields[it] === d.fieldDefinitions[it] } -> d
                    d is ObjectTypeExtensionDefinition -> d.transformExtension { b -> b.fieldDefinitions(fields) }
                    else -> d.transform { b -> b.fieldDefinitions(fields) }
                }
            }
            is InterfaceTypeDefinition -> d.transform { b -> b.definitions(d.fieldDefinitions.map(::field)) }
            is InputObjectTypeDefinition -> d.transform { b -> b.inputValueDefinitions(d.inputValueDefinitions.map(::input)) }
            is EnumTypeDefinition -> d.transform { b ->
                b.enumValueDefinitions(d.enumValueDefinitions.map { v: EnumValueDefinition -> if (v.name == member) v.transform { it.directive(directive) }.also { hit() } else v })
            }
            else -> d
        }
    }
}
