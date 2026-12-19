package ru.spliterash.core.statemachine.tooling

import ru.spliterash.core.statemachine.StateMachine
import ru.spliterash.core.statemachine.TransitionTableVerifier
import tools.jackson.databind.json.JsonMapper
import java.io.File
import java.io.PrintStream
import kotlin.system.exitProcess

/**
 * Run by the `spCoreStateDiagrams` task of the Gradle plugin on the runtime classpath of the application, without a Spring context:
 * it creates every machine listed in `META-INF/sp-core/state-machines.json` without calling a constructor, runs `define()`, checks
 * the table and writes a Mermaid file per machine and a summary for the schema (the initial and terminal states of `@stateMachine`).
 *
 * Arguments: `--out <directory>`, `--summary <file>`, and `--class <fqn>` to name a machine directly instead of reading the listings.
 * Exit code 1 means a problem; every problem names its machine.
 */
object ExportMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val code = run(args.toList(), Thread.currentThread().contextClassLoader, System.err)
        if (code != 0) exitProcess(code)
    }

    fun run(args: List<String>, loader: ClassLoader, err: PrintStream): Int {
        val out = option(args, "--out")?.let(::File) ?: return fail(err, "--out <directory> is required")
        val summary = option(args, "--summary")?.let(::File)
        val explicit = args.windowed(2).filter { it[0] == "--class" }.map { it[1] }
        val listed = listings(loader)
        val machines = explicit.map { Listed(it, null) } + listed
        val problems = ArrayList<String>()
        val rows = ArrayList<Map<String, Any?>>()
        out.deleteRecursively()
        out.mkdirs()
        for (m in machines.sortedBy { it.className }) {
            val machine = try {
                create(loader.loadClass(m.className))
            } catch (e: Throwable) {
                problems += "${m.className}: cannot create the machine: ${e.message ?: e}"
                continue
            }
            val definition = try {
                machine.definition
            } catch (e: Throwable) {
                problems += "${machine.name}: define() must be a pure description - injected dependencies may be used only inside guards and actions " +
                    "(the build runs it without a Spring context). It failed with ${e.javaClass.simpleName}: ${e.message}"
                continue
            }
            problems += TransitionTableVerifier.verify(machine.name, definition)
            File(out, machine.name + ".mmd").writeText(Mermaid.render(definition))
            if (m.entity != null) rows += linkedMapOf("machine" to machine.name, "entity" to m.entity, "initial" to definition.initial.name, "terminal" to definition.terminal.map { it.name }.sorted())
        }
        if (problems.isNotEmpty()) return fail(err, "State machines are invalid:\n" + problems.joinToString("\n") { " - $it" })
        summary?.let { it.absoluteFile.parentFile.mkdirs(); it.writeText(JsonMapper().writeValueAsString(rows.sortedBy { r -> r["machine"] as String })) }
        return 0
    }

    private class Listed(val className: String, val entity: String?)

    private fun option(args: List<String>, name: String) = args.windowed(2).firstOrNull { it[0] == name }?.get(1)

    private fun fail(err: PrintStream, message: String): Int {
        err.println(message)
        return 1
    }

    private fun listings(loader: ClassLoader): List<Listed> {
        val mapper = JsonMapper()
        return loader.getResources("META-INF/sp-core/state-machines.json").toList().flatMap { url ->
            mapper.readTree(url.readText()).get("machines").values().map { Listed(it.get("class").asString(), it.get("entity")?.takeUnless { n -> n.isNull }?.asString()) }
        }
    }

    /** The machine without its constructor: its dependencies are null, so a `define()` that touches them fails here and not in production. */
    private fun create(type: Class<*>): StateMachine<*, *, *> {
        val factory = sun.reflect.ReflectionFactory.getReflectionFactory()
        val constructor = factory.newConstructorForSerialization(type, Any::class.java.getDeclaredConstructor())
        return constructor.newInstance() as StateMachine<*, *, *>
    }
}
