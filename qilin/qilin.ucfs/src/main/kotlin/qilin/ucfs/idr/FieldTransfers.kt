package qilin.ucfs.idr

import qilin.core.PTA
import qilin.core.builder.ArrayCopies
import qilin.util.PTAUtils
import qilin.ucfs.idr.IdrExport.IdrEdge

/** Extra edges only. Each helper belongs to one product or one chain and is never queried. */
class FieldTransfers private constructor(val helpers: Int, val edges: List<IdrEdge>) {
    private class Accesses {
        val writes = linkedSetOf<Int>()
        val reads = linkedSetOf<Int>()
        val stores = ArrayList<IdrEdge>()
        val loads = ArrayList<IdrEdge>()
    }

    companion object {
        val NONE = FieldTransfers(0, emptyList())

        fun build(pta: PTA, full: IdrExport, edges: List<IdrEdge>, packed: Boolean): FieldTransfers {
            val pag = full.pag
            val chains = ReceiverChains(pta, full)
            val cache = HashMap<Int, Set<Int>?>()
            return group(pag.nodes.size, edges, packed, chains::path, chains::safeEndpoint) { base ->
                if (base !in cache) {
                    val objects = pta.reachingObjects(pag.nodes[base]).toCIPointsToSet().toCollection()
                    val ids = objects.filterNot { PTAUtils.isEmptyArray(it) }.mapTo(HashSet()) { pag.idOf(it) }
                    // Null means unknown. A known zero-length array has no elements.
                    // A modeled copy can be the first known object of a base that
                    // also receives an unknown reflective result. Keep its old fallback.
                    cache[base] = if (objects.isEmpty() || -1 in ids || objects.any(ArrayCopies::isCopy)) null else ids
                }
                cache[base]
            }
        }

        private data class Block(val writes: List<Int>, val reads: Set<Int>) {
            fun cost(columns: Int = reads.size): Long =
                minOf(writes.size.toLong() * columns, writes.size.toLong() + columns)
        }

        // Every writer in a block has exactly the same readers. A large set of
        // unknown readers can recur in many otherwise different blocks. Move
        // those columns to one shared product only if this saves physical edges.
        private fun shareReaders(blocks: List<Block>, common: Set<Int>): List<Block> {
            if (common.size < 2 || blocks.size < 2) return blocks
            val shared = blocks.filter { it.reads.size >= common.size && it.reads.containsAll(common) }
            if (shared.size < 2) return blocks
            val combined = Block(shared.flatMap { it.writes }, common)
            val splitCost = combined.cost() + shared.sumOf { it.cost(it.reads.size - common.size) }
            if (splitCost >= shared.sumOf { it.cost() }) return blocks
            val selected = shared.toHashSet()
            return blocks.map { if (it in selected) Block(it.writes, it.reads - common) else it } + combined
        }

        internal fun group(
            n: Int, edges: List<IdrEdge>, packed: Boolean,
            path: (Int, Int) -> List<Int>? = { _, _ -> null },
            safeEndpoint: (Int, Boolean) -> Boolean = { _, _ -> true },
            bases: (Int) -> Set<Int>?,
        ): FieldTransfers {
            val extra = LinkedHashSet<IdrEdge>()
            var next = n
            val products = ArrayList<Set<Int>>()
            val rows = LinkedHashMap<Int, MutableList<Int>>()
            val routes = linkedMapOf<Pair<Int, Int>, MutableSet<List<String>>>()
            fun register(writes: Set<Int>, reads: Set<Int>) {
                if (writes.isEmpty() || reads.isEmpty()) return
                val id = products.size
                products.add(reads)
                for (x in writes) rows.getOrPut(x) { ArrayList() }.add(id)
            }
            fun connect(writes: List<Int>, reads: Set<Int>) {
                if (writes.isEmpty() || reads.isEmpty()) return
                if (packed && writes.size.toLong() * reads.size > writes.size.toLong() + reads.size) {
                    val helper = next++
                    for (x in writes) extra.add(IdrEdge(x, helper, "put"))
                    for (y in reads) extra.add(IdrEdge(helper, y, "take"))
                } else {
                    for (x in writes) for (y in reads) extra.add(IdrEdge(x, y, "pass"))
                }
            }
            var commonReaders: Set<Int> = emptySet()
            // Field IDs identify declarations, including the declaring class.
            val fields = edges.filter { it.label.startsWith("ob--") || it.label.startsWith("cb--") }
            for (accesses in fields.groupBy { it.label.substringAfter("--") }.values) {
                val known = HashMap<Int, Accesses>()
                val unknown = Accesses()
                val all = Accesses()
                for (edge in accesses) {
                    val store = edge.label.startsWith("ob--")
                    val ids = bases(if (store) edge.dst else edge.src)
                    if (ids != null && ids.isEmpty()) continue
                    fun record(group: Accesses) {
                        if (store) group.writes.add(edge.src) else group.reads.add(edge.dst)
                    }
                    record(all)
                    if (ids == null) record(unknown) else for (id in ids) {
                        val group = known.getOrPut(id) { Accesses() }
                        record(group)
                        if (store) group.stores.add(edge) else group.loads.add(edge)
                    }
                }
                // A missing receiver set cannot rule out aliasing on either side.
                register(unknown.writes, all.reads)
                register(all.writes, unknown.reads)
                if (unknown.reads.size > commonReaders.size) commonReaders = unknown.reads
                for ((obj, g) in known) {
                    if (g.stores.isEmpty() || g.loads.isEmpty()) continue
                    // Retain broad products where specialization could expand a packed graph.
                    if (g.stores.size.toLong() * g.loads.size > g.stores.size.toLong() + g.loads.size) {
                        register(g.writes, g.reads)
                        continue
                    }
                    fun route(v: Int) = if (bases(v)?.singleOrNull() == obj) path(v, obj) else null
                    val writes = g.stores.groupBy { edge -> route(edge.dst)?.takeIf { safeEndpoint(edge.src, true) } }
                    val reads = g.loads.groupBy { edge -> route(edge.src)?.takeIf { safeEndpoint(edge.dst, false) } }
                    if (writes.keys.all { it == null } || reads.keys.all { it == null }) {
                        register(g.writes, g.reads)
                        continue
                    }
                    register(writes[null].orEmpty().mapTo(linkedSetOf()) { it.src }, g.reads)
                    register(g.writes, reads[null].orEmpty().mapTo(linkedSetOf()) { it.dst })
                    for ((w, stores) in writes) for ((r, loads) in reads) {
                        if (w == null || r == null) continue
                        val word = w.asReversed().map { "cp--$it" } + r.map { "op--$it" }
                        for (store in stores) for (load in loads) {
                            routes.getOrPut(store.src to load.dst) { linkedSetOf() }.add(word)
                        }
                    }
                }
            }
            // Equal product memberships imply identical successors. Partition the
            // writes once so two products cannot charge for the same pair twice.
            val blocks = rows.entries.groupBy({ it.value }, { it.key }).map { (ids, writes) ->
                val reads = LinkedHashSet<Int>()
                for (id in ids) reads.addAll(products[id])
                Block(writes, reads)
            }
            for (block in if (packed) shareReaders(blocks, commonReaders) else blocks) {
                connect(block.writes, block.reads)
            }
            for ((pair, words) in routes) {
                val (x, y) = pair
                // One unproved alternative anywhere requires the broad transfer.
                if (rows[x]?.any { y in products[it] } == true) continue
                for (word in words) {
                    var src = x
                    for ((i, label) in word.ifEmpty { listOf("normal") }.withIndex()) {
                        val dst = if (i + 1 >= word.size) y else next++
                        extra.add(IdrEdge(src, dst, label))
                        src = dst
                    }
                }
            }
            return FieldTransfers(next - n, extra.toList())
        }
    }
}
