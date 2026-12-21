package ru.spliterash.core.graphql

import graphql.language.InterfaceTypeDefinition
import graphql.language.ObjectTypeDefinition
import graphql.language.SDLExtensionDefinition
import graphql.language.UnionTypeDefinition
import graphql.parser.Parser
import org.springframework.core.io.ClassPathResource

/** The unions, interfaces and objects of the assembled schema: the runtime registers type resolvers for the first two and field fetchers only for objects. */
class SchemaIndex(text: String) {
    val unions: Set<String>
    val interfaces: Set<String>
    val objects: Set<String>

    init {
        val definitions = Parser().parseDocument(graphql.parser.ParserEnvironment.newParserEnvironment().document(text).parserOptions(graphql.parser.ParserOptions.getDefaultSdlParserOptions()).build()).definitions
        unions = definitions.filterIsInstance<UnionTypeDefinition>().map { it.name }.toSet()
        interfaces = definitions.filterIsInstance<InterfaceTypeDefinition>().map { it.name }.toSet()
        objects = definitions.filterIsInstance<ObjectTypeDefinition>().filter { it !is SDLExtensionDefinition }.map { it.name }.toSet()
    }

    companion object {
        fun load(classLoader: ClassLoader = Thread.currentThread().contextClassLoader ?: SchemaIndex::class.java.classLoader): SchemaIndex =
            ClassPathResource(Manifest.SCHEMA_LOCATION, classLoader).inputStream.use { SchemaIndex(String(it.readBytes())) }
    }
}
