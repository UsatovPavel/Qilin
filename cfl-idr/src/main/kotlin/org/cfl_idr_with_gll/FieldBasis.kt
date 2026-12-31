package org.cfl_idr_with_gll

import java.util.BitSet

/**
 * Each root contributes its complete set of objects to every opening it owns.
 * A new column needs a private root only if some bit is still uncovered after
 * trying all existing subsets. Never mutate a column used as a map key.
 */
internal fun fieldBasis(columns: Set<BitSet>): Map<BitSet, List<BitSet>> {
    val roots = ArrayList<BitSet>()
    val basis = HashMap<BitSet, List<BitSet>>()
    for (column in columns.sortedBy { it.cardinality() }) {
        val missing = column.clone() as BitSet
        val parts = ArrayList<BitSet>()
        for (root in roots.asReversed()) {
            if (root.intersects(missing) && root.subsetOf(column)) {
                parts.add(root)
                missing.andNot(root)
                if (missing.isEmpty) break
            }
        }
        if (missing.isEmpty) {
            basis[column] = parts
        } else {
            roots.add(column)
            basis[column] = listOf(column)
        }
    }
    return basis
}

private fun BitSet.subsetOf(other: BitSet): Boolean {
    var bit = nextSetBit(0)
    while (bit >= 0) {
        if (!other[bit]) return false
        bit = nextSetBit(bit + 1)
    }
    return true
}
