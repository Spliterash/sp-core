package ru.spliterash.core.persistedqueries.support

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import tools.jackson.databind.json.JsonMapper
import ru.spliterash.core.persistedqueries.FolderPersistedQueryStore
import ru.spliterash.core.persistedqueries.sha256
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicBoolean

class FolderStoreTest {
    private val json = JsonMapper()

    private fun manifest(dir: Path, name: String, vararg texts: String) =
        Files.writeString(dir.resolve(name), json.writeValueAsString(texts.associateBy { sha256(it) }))

    @Test
    fun `a missing directory stops the startup with its name`(@TempDir dir: Path) {
        val missing = dir.resolve("nope")
        assertThatThrownBy { FolderPersistedQueryStore(missing, json) }.hasMessageContaining(missing.toString())
    }

    @Test
    fun `a hash that is not the SHA-256 of its text is refused`(@TempDir dir: Path) {
        Files.writeString(dir.resolve("a.json"), """{"abc":"{ hello }"}""")
        assertThatThrownBy { FolderPersistedQueryStore(dir, json) }.hasMessageContaining("abc")
    }

    @Test
    fun `a failed reload keeps the old set`(@TempDir dir: Path) {
        manifest(dir, "a.json", "{ a }")
        val store = FolderPersistedQueryStore(dir, json)
        Files.writeString(dir.resolve("b.json"), "not json")
        assertThatThrownBy { store.reload() }.isInstanceOf(RuntimeException::class.java)
        assertThat(store.find(sha256("{ a }"))).isEqualTo("{ a }")
    }

    @Test
    fun `requests during a reload see the old or the new set whole`(@TempDir dir: Path) {
        val common = (1..200).map { "{ q$it }" }.toTypedArray()
        manifest(dir, "a.json", *common)
        val store = FolderPersistedQueryStore(dir, json)
        manifest(dir, "b.json", "{ extra }")
        val stop = AtomicBoolean(false)
        val missing = java.util.concurrent.atomic.AtomicInteger()
        val readers = (1..4).map {
            CompletableFuture.runAsync { while (!stop.get()) common.forEach { if (store.find(sha256(it)) == null) missing.incrementAndGet() } }
        }
        repeat(50) { store.reload() }
        stop.set(true)
        readers.forEach { it.join() }
        assertThat(missing.get()).describedAs("lookups of a common hash that found nothing").isZero()
        assertThat(store.find(sha256("{ extra }"))).isEqualTo("{ extra }")
    }
}
