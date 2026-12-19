package ru.spliterash.core.data.config

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import tools.jackson.databind.json.JsonMapper
import java.io.File
import java.lang.reflect.Modifier

class ConfigurationMetadataTest {
    private val metadata: Set<String> = JsonMapper().readTree(
        javaClass.getResource("/META-INF/spring-configuration-metadata.json")!!.readText(),
    ).get("properties").iterator().asSequence().map { node -> node.get("name").asString() }.toSet()

    private fun kebab(name: String) = name.replace(Regex("([a-z0-9])([A-Z])"), "$1-$2").lowercase()

    private fun keys(type: Class<*>, prefix: String): List<String> =
        type.declaredFields.filter { !Modifier.isStatic(it.modifiers) }.flatMap { field ->
            val key = "$prefix.${kebab(field.name)}"
            if (field.type.name.startsWith(SpCoreProperties::class.java.name + "$") && !field.type.isEnum) keys(field.type, key) else listOf(key)
        }

    @Test
    fun `every setting of SpCoreProperties is described`() {
        assertThat(metadata).containsAll(keys(SpCoreProperties::class.java, "sp-core"))
    }

    @Test
    fun `every sp-core key named in the data docs is a real setting`() {
        val docs = File("../docs/data").listFiles { f -> f.extension == "md" }!!
        val named = docs.flatMap { Regex("sp-core(?:\\.[a-z][a-z0-9-]*)+").findAll(it.readText()).map { m -> m.value }.toList() }.toSet()
        assertThat(named).isNotEmpty()
        assertThat(named.filter { key -> metadata.none { it == key || it.startsWith("$key.") } }).isEmpty()
    }
}
