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

    fun reduce(helper: Int, edges: List<IdrEdge>): List<IdrEdge> {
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

        // A fresh, private put/take pair covers the rectangle. Every combination
        // was already possible via two complete transfers through the pivot.
        val covered = products.filterValues {
            before.containsAll(it.sources) && after.containsAll(it.targets)
        }.keys
        val kept = edges.filterNotTo(ArrayList()) { (x, y, label) ->
            when (label) {
                "put" -> y in covered
                "take" -> x in covered
                "pass" -> x in before && y in after
                else -> false
            }
        }
        if (kept.size + before.size + after.size >= edges.size) return edges
        for (x in before) kept.add(IdrEdge(x, helper, "put"))
        for (y in after) kept.add(IdrEdge(helper, y, "take"))
        return kept
    }
}
