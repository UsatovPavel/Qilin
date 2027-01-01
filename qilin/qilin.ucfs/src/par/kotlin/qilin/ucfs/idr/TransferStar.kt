package qilin.ucfs.idr

import qilin.ucfs.idr.IdrExport.IdrEdge

/** Factor complete transfers between PAR segments, never individual call or field labels. */
internal object TransferStar {
    private class Product {
        val sources = ArrayList<Int>()
        val targets = ArrayList<Int>()
    }

    private class Degree {
        var incoming = 0L
        var outgoing = 0L
        val score get() = incoming * outgoing
    }

    fun reduce(edges: List<IdrEdge>): List<IdrEdge> {
        if (edges.isEmpty()) return edges
        val products = HashMap<Int, Product>()
        val degrees = HashMap<Int, Degree>()
        fun degree(v: Int) = degrees.getOrPut(v) { Degree() }
        for ((x, y, label) in edges) when (label) {
            "pass" -> {
                degree(x).outgoing++
                degree(y).incoming++
            }
            "put" -> products.getOrPut(y) { Product() }.sources.add(x)
            "take" -> products.getOrPut(x) { Product() }.targets.add(y)
        }
        // Count each side without enumerating the pairs of a product.
        for (product in products.values) {
            for (x in product.sources) degree(x).outgoing += product.targets.size
            for (y in product.targets) degree(y).incoming += product.sources.size
        }
        val pivot = degrees.keys.maxWithOrNull(compareBy<Int> { degrees.getValue(it).score }.thenByDescending { it })
            ?: return edges
        if (degrees.getValue(pivot).score == 0L) return edges

        val before = linkedSetOf<Int>()
        val after = linkedSetOf<Int>()
        for ((x, y, label) in edges) if (label == "pass") {
            if (y == pivot) before.add(x)
            if (x == pivot) after.add(y)
        }
        for (product in products.values) {
            if (pivot in product.targets) before.addAll(product.sources)
            if (pivot in product.sources) after.addAll(product.targets)
        }

        // Every removed x -> y has x -> pivot -> y. An empty segment is legal
        // between transfers. Keep partial products and reuse their incident edges.
        val incoming = LinkedHashSet(before)
        val outgoing = LinkedHashSet(after)
        val covered = HashSet<Int>()
        for ((helper, product) in products) {
            if (before.containsAll(product.sources) && after.containsAll(product.targets)) {
                covered.add(helper)
            } else {
                if (pivot in product.targets) incoming.removeAll(product.sources.toSet())
                if (pivot in product.sources) outgoing.removeAll(product.targets.toSet())
            }
        }
        val kept = ArrayList<IdrEdge>()
        for (edge in edges) {
            val (x, y, label) = edge
            when (label) {
                "put" -> if (y in covered) continue
                "take" -> if (x in covered) continue
                "pass" -> {
                    if (x in before && y in after) continue
                    if (y == pivot) incoming.remove(x)
                    if (x == pivot) outgoing.remove(y)
                }
            }
            kept.add(edge)
        }
        if (pivot in incoming) outgoing.remove(pivot)
        if (kept.size + incoming.size + outgoing.size >= edges.size) return edges
        for (x in incoming) kept.add(IdrEdge(x, pivot, "pass"))
        for (y in outgoing) kept.add(IdrEdge(pivot, y, "pass"))
        return kept
    }
}
