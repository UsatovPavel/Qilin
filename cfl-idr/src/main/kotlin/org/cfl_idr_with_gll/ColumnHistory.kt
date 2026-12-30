package org.cfl_idr_with_gll

/**
 * GLL finishes a source before visiting the next one. During that block every
 * existing history has just one possible extension, shared by all marked ends.
 * History zero denotes the empty set. All IDs are local to this phase.
 */
internal class ColumnHistory(val limit: Int) {
    private var copies: Map<Int, IntArray> = emptyMap()
    private val last = IntArray(limit)
    private val sources = ArrayList<Int>()
    private val seen = HashSet<Int>()
    private var sizes = IntArray(INITIAL)
    private var previous = IntArray(INITIAL)
    private var row = IntArray(INITIAL)
    private var extension = IntArray(INITIAL)
    private var first = 1
    private var current = 0
    var prefixes = 0
        private set

    // NeutralCopies partitions the requested physical ends. A negative slot
    // permanently links a member to the first requested ID in its group.
    fun head(end: Int): Int = if (last[end] < 0) last[end].inv() else end

    fun addGroup(source: Int, ends: List<Int>) {
        check(extension.isNotEmpty())
        val head = ends.firstOrNull() ?: return
        if (last[head] == 0) {
            for (i in 1 until ends.size) last[ends[i]] = head.inv()
        }
        add(source, head, ends.size)
    }

    fun add(source: Int, end: Int, count: Int = 1) {
        check(extension.isNotEmpty())
        if (sources.isEmpty() || source != current) {
            check(seen.add(source)) { "GLL reopened a completed source" }
            current = source
            if (sources.size == sizes.size) sizes = sizes.copyOf(sizes.size * 2)
            sources.add(source)
            first = prefixes + 1
        }
        val parent = last[end]
        if (parent >= first) return
        if (extension[parent] < first) {
            if (prefixes + 1 == previous.size) grow()
            ++prefixes
            previous[prefixes] = parent
            row[prefixes] = sources.lastIndex
            extension[parent] = prefixes
        }
        last[end] = extension[parent]
        sizes[sources.lastIndex] += count
    }

    private fun grow() {
        val n = Math.multiplyExact(previous.size, 2)
        previous = previous.copyOf(n)
        row = row.copyOf(n)
        extension = extension.copyOf(n)
    }

    fun build(groups: Map<Int, List<Int>> = emptyMap()): QueryPaths {
        check(extension.isNotEmpty())
        extension = IntArray(0)
        seen.clear()
        copies = groups.mapValues { it.value.toIntArray() }
        var pairs = 0L
        for ((i, source) in sources.withIndex()) {
            pairs += sizes[i].toLong() * (1L + (copies[source]?.size ?: 0))
        }
        // Intermediate phases usually need only size. Expand on first read,
        // visiting ends in ascending ID order so membership can binary-search.
        return QueryPaths(pairs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), lazy { rows() }, this)
    }

    fun prefix(end: Int): Int = last[head(end)]

    // Root order and groups can change between alpha and beta. Compare
    // original query IDs, even when two groups have the same size.
    fun sourceIds(prefix: Int): IntArray {
        var id = prefix
        val ids = java.util.stream.IntStream.builder()
        while (id != 0) {
            val source = sources[row[id]]
            ids.accept(source)
            copies[source]?.forEach { ids.accept(it) }
            id = previous[id]
        }
        return ids.build().sorted().toArray()
    }

    private fun rows(): Map<Int, IntArray> {
        val arrays = Array(sources.size) { IntArray(sizes[it]) }
        val offsets = IntArray(sources.size)
        for (end in last.indices) {
            var id = prefix(end)
            while (id != 0) {
                val index = row[id]
                arrays[index][offsets[index]++] = end
                id = previous[id]
            }
        }
        return buildMap {
            for ((i, source) in sources.withIndex()) {
                put(source, arrays[i])
                val duplicates = copies[source] ?: continue
                for (other in duplicates) put(other, arrays[i])
            }
        }
    }

    companion object {
        private const val INITIAL = 64
        private const val MAX_SPAN = 4L

        // Index by target ID only on dense, non-negative domains.
        fun forTargets(targets: Set<Int>): ColumnHistory? {
            val max = targets.maxOrNull() ?: return null
            if (max == Int.MAX_VALUE || max >= MAX_SPAN * targets.size || targets.any { it < 0 }) return null
            return ColumnHistory(max + 1)
        }
    }
}
