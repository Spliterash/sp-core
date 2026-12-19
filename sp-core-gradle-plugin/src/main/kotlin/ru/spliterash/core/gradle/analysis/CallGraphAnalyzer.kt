package ru.spliterash.core.gradle.analysis

/** Errors that can leave one entry point. */
internal class OperationErrors(val entry: EntryPoint, val errors: Set<String>)

/**
 * [chains] explain every error of an operation: the key is the entry method (JVM key) and the error class, the value the call chain
 * from the entry to the throw; [wideCalls] are the call sites where class hierarchy analysis counts many targets.
 */
internal class AnalysisResult(
    val operations: List<OperationErrors>,
    val warnings: List<String>,
    val chains: Map<Pair<String, String>, List<String>> = emptyMap(),
    val wideCalls: List<String> = emptyList(),
)

/** The build must stop: the message already names every cause. */
internal class SpCoreAnalysisException(message: String) : RuntimeException(message)

/**
 * Derives the concrete ApiException classes that can leave each entry point.
 *
 * It walks the call graph over the bytecode (CHA), solves it as a fixed point per strongly connected component and
 * reports abstract throws, which would make the error set unknowable.
 */
internal class CallGraphAnalyzer(private val index: ClassIndex) {
    private companion object {
        /** More targets than this at one call site is reported: the analysis may attribute errors that cannot happen. */
        const val WIDE_CALL = 8
    }

    private val facts = HashMap<MethodRef, MethodFacts?>()
    private val builder = MethodFactsBuilder(index, EventListeners(index))
    private val api = ApiTypes(index)

    private fun factsOf(ref: MethodRef): MethodFacts? = facts.getOrPut(ref) { builder.build(ref) }

    private fun edgesOf(ref: MethodRef): List<MethodRef> =
        factsOf(ref)?.sites.orEmpty().filterIsInstance<CallSite>().flatMap { it.targets }.distinct()

    fun analyze(entries: List<EntryPoint>): AnalysisResult {
        val reachable = reachableFrom(entries.map { it.method })
        val thrown = solve(reachable)

        val problems = reportAbstractThrows(entries, reachable)
        if (problems.isNotEmpty()) throw SpCoreAnalysisException(problems.joinToString("\n\n"))

        val warnings = reachable.flatMap { factsOf(it)?.opaqueThrows.orEmpty() }
            .distinctBy { it.location + it.message }.sortedBy { it.location }.map { "${it.location}: ${it.message}" }
        val operations = entries.map { OperationErrors(it, thrown[it.method].orEmpty().toSortedSet()) }
        val chains = operations.flatMap { op -> op.errors.map { e -> (op.entry.method.key to e) to chain(op.entry.method, e, thrown) } }.toMap()
        val wide = wideCalls(reachable, thrown)
        return AnalysisResult(operations, warnings + wide, chains, wide)
    }

    private fun label(m: MethodRef, line: Int? = null): String {
        val file = index.byName[m.owner]?.sourceFile
        return m.owner.replace('/', '.') + "." + m.name + if (line != null) " (${file ?: "?"}:$line)" else ""
    }

    /** The shortest call chain from [entry] to a method that throws [error], through methods that let it pass. */
    private fun chain(entry: MethodRef, error: String, summaries: Map<MethodRef, Set<String>>): List<String> {
        val parent = HashMap<MethodRef, MethodRef?>().apply { put(entry, null) }
        val queue = ArrayDeque<MethodRef>().apply { add(entry) }
        var deepest = entry
        while (queue.isNotEmpty()) {
            val m = queue.removeFirst()
            deepest = m
            val throwSite = factsOf(m)?.sites.orEmpty().filterIsInstance<ThrowSite>().firstOrNull { error in it.direct }
            if (throwSite != null) return generateSequence(m) { parent[it] }.toList().reversed().let { path -> path.dropLast(1).map { label(it) } + label(m, throwSite.line) }
            for (n in edgesOf(m)) if (n !in parent && error in summaries[n].orEmpty()) {
                parent[n] = m
                queue.add(n)
            }
        }
        return generateSequence(deepest) { parent[it] }.toList().reversed().map { label(it) }
    }

    private fun wideCalls(reachable: List<MethodRef>, summaries: Map<MethodRef, Set<String>>): List<String> = reachable.flatMap { m ->
        factsOf(m)?.sites.orEmpty().filterIsInstance<CallSite>()
            .filter { it.targets.size > WIDE_CALL && it.targets.any { t -> summaries[t].orEmpty().isNotEmpty() } }
            .map { "${label(m, it.line)}: a call to ${it.targets.first().name} has ${it.targets.size} possible targets (class hierarchy analysis); the errors of all of them are counted" }
    }.distinct().sorted()

    private fun reachableFrom(roots: List<MethodRef>): List<MethodRef> {
        val seen = LinkedHashSet<MethodRef>()
        val stack = ArrayDeque(roots.reversed())
        while (stack.isNotEmpty()) {
            val m = stack.removeLast()
            if (!seen.add(m)) continue
            edgesOf(m).reversed().forEach(stack::addLast)
        }
        return seen.toList()
    }

    /** Tarjan: strongly connected components come out callees first, so each one only needs the finished summaries below it. */
    private fun solve(methods: List<MethodRef>): Map<MethodRef, Set<String>> {
        val summaries = HashMap<MethodRef, MutableSet<String>>()
        for (scc in stronglyConnected(methods)) {
            scc.forEach { summaries[it] = LinkedHashSet() }
            val caught = scc.associateWith { HashMap<Int, MutableSet<String>>() }
            do {
                var changed = false
                for (m in scc) changed = evaluate(m, summaries, caught.getValue(m)) or changed
            } while (changed)
        }
        return summaries
    }

    private fun evaluate(m: MethodRef, summaries: Map<MethodRef, MutableSet<String>>, caught: MutableMap<Int, MutableSet<String>>): Boolean {
        val out = summaries.getValue(m)
        var changed = false
        for (site in factsOf(m)?.sites.orEmpty()) {
            val errors: Set<String> = when (site) {
                is ThrowSite -> site.direct + site.rethrows.flatMap { caught[it].orEmpty() }
                is CallSite -> site.targets.flatMapTo(LinkedHashSet()) { summaries[it].orEmpty() }
            }
            for (e in errors) {
                val handler = site.covering.firstOrNull { it.type != null && index.isSubtype(e, it.type) }
                changed = (if (handler != null) caught.getOrPut(handler.id) { LinkedHashSet() }.add(e) else out.add(e)) || changed
            }
        }
        return changed
    }

    private fun stronglyConnected(nodes: List<MethodRef>): List<List<MethodRef>> {
        val indexOf = HashMap<MethodRef, Int>()
        val low = HashMap<MethodRef, Int>()
        val onStack = HashSet<MethodRef>()
        val stack = ArrayDeque<MethodRef>()
        val result = ArrayList<List<MethodRef>>()
        var counter = 0
        // Iterative: call chains can be far deeper than the thread stack allows for recursion.
        for (root in nodes) {
            if (root in indexOf) continue
            val work = ArrayDeque<Pair<MethodRef, Iterator<MethodRef>>>()
            fun enter(v: MethodRef) {
                indexOf[v] = counter; low[v] = counter; counter++
                stack.addLast(v); onStack += v
                work.addLast(v to edgesOf(v).iterator())
            }
            enter(root)
            while (work.isNotEmpty()) {
                val (v, it) = work.last()
                if (it.hasNext()) {
                    val w = it.next()
                    when {
                        w !in indexOf -> enter(w)
                        w in onStack -> low[v] = minOf(low.getValue(v), indexOf.getValue(w))
                    }
                } else {
                    work.removeLast()
                    work.lastOrNull()?.let { (parent, _) -> low[parent] = minOf(low.getValue(parent), low.getValue(v)) }
                    if (low[v] == indexOf[v]) {
                        val component = ArrayList<MethodRef>()
                        do { val w = stack.removeLast(); onStack -= w; component += w } while (w != v)
                        result += component
                    }
                }
            }
        }
        return result
    }

    private fun reportAbstractThrows(entries: List<EntryPoint>, reachable: List<MethodRef>): List<String> {
        val failing = reachable.filter { factsOf(it)?.abstractThrows.orEmpty().isNotEmpty() }.toSet()
        if (failing.isEmpty()) return emptyList()
        val messages = LinkedHashMap<String, String>()
        for (entry in entries.sortedBy { it.method.key }) {
            val parent = HashMap<MethodRef, MethodRef?>().apply { put(entry.method, null) }
            val queue = ArrayDeque<MethodRef>().apply { add(entry.method) }
            while (queue.isNotEmpty()) {
                val m = queue.removeFirst()
                for (p in factsOf(m)?.abstractThrows.orEmpty()) {
                    messages.getOrPut(p.location + p.message) {
                        val chain = generateSequence(m) { parent[it] }.toList().reversed().joinToString(" -> ") { "${it.owner.replace('/', '.')}.${it.name}" }
                        "abstract throw at ${p.location}: ${p.message}\n  Throw a concrete subclass of an error category; call chain: $chain"
                    }
                }
                for (n in edgesOf(m)) if (n !in parent) {
                    parent[n] = m
                    queue.add(n)
                }
            }
        }
        return messages.values.toList()
    }
}
