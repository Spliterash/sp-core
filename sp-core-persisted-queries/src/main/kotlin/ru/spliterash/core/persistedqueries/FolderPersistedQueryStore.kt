package ru.spliterash.core.persistedqueries

import tools.jackson.databind.json.JsonMapper
import java.nio.file.Files
import java.nio.file.Path

/**
 * The texts of the manifests of a directory. A reload builds a new map and replaces the old one at once, so a request sees
 * either the whole old set or the whole new one; a manifest that cannot be read leaves the old set in place.
 */
class FolderPersistedQueryStore(private val folder: Path, private val json: JsonMapper) : PersistedQueryStore {
    @Volatile
    private var queries: Map<String, String> = load()

    override fun find(hash: String): String? = queries[hash]

    /** Reads the directory again; returns the number of texts. */
    fun reload(): Int {
        val fresh = load()
        queries = fresh
        return fresh.size
    }

    private fun load(): Map<String, String> {
        require(Files.isDirectory(folder)) { "The directory of persisted queries does not exist: $folder" }
        val result = HashMap<String, String>()
        Files.list(folder).use { files ->
            files.filter { it.fileName.toString().endsWith(".json") }.sorted().forEach { file ->
                @Suppress("UNCHECKED_CAST")
                val manifest = json.readValue(Files.readString(file), Map::class.java) as Map<String, String>
                manifest.forEach { (hash, text) ->
                    require(sha256(text) == hash) { "$file: the hash $hash is not the SHA-256 of its text" }
                    result[hash] = text
                }
            }
        }
        return result
    }
}
