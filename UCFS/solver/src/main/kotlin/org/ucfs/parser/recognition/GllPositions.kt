package org.ucfs.parser.recognition

import java.util.BitSet

/** Sparse endpoints must not pay for every vertex preceding the highest ID.
 * Keep a singleton inline. Switch to bitmaps below 16 bytes per end, and
 * back above 32 bytes per end if a distant vertex makes the row sparse. */
internal class GllPositions {
    private var first = -1
    private var high = -1
    private var count = 0
    private var sparse: HashSet<Int>? = null
    var bits: BitSet? = null
        private set

    fun isEmpty() = count == 0

    fun contains(v: Int) = bits?.get(v) ?: sparse?.contains(v) ?: (first == v)

    fun add(v: Int) {
        if (!contains(v)) addNew(v)
    }

    fun addNew(v: Int) {
        if (count == 0) first = v
        else {
            prepare(v, 1)
            bits?.set(v) ?: sparse!!.add(v)
        }
        count++
        high = maxOf(high, v)
    }

    // The agenda already subtracted known endpoints, including all pending ones.
    fun addDisjoint(delta: BitSet, n: Int) {
        if (n == 1) return addNew(delta.nextSetBit(0))
        val last = delta.length() - 1
        prepare(last, n)
        val dense = bits
        if (dense != null) dense.or(delta)
        else {
            var i = delta.nextSetBit(0)
            while (i >= 0) {
                sparse!!.add(i)
                i = delta.nextSetBit(i + 1)
            }
        }
        count += n
        high = maxOf(high, last)
    }

    private fun prepare(last: Int, extra: Int) {
        val n = count.toLong() + extra
        val max = maxOf(last, high)
        if (bits == null && max < 128L * n) {
            val dense = BitSet(max + 1)
            each(dense::set)
            sparse = null
            bits = dense
        } else if (sparse == null && max >= 128L * n && (bits == null || max >= 256L * n)) {
            val values = HashSet<Int>(4)
            each { values.add(it) }
            bits = null
            sparse = values
        }
    }

    inline fun each(action: (Int) -> Unit) {
        val set = bits
        val values = sparse
        when {
            set != null -> {
                var i = set.nextSetBit(0)
                while (i >= 0) {
                    action(i)
                    i = set.nextSetBit(i + 1)
                }
            }
            values != null -> for (v in values) action(v)
            first >= 0 -> action(first)
        }
    }

    fun include(other: GllPositions, scratch: BitSet) {
        val dense = other.bits
        if (dense == null) {
            other.each(::add)
            return
        }
        scratch.clear()
        scratch.or(dense)
        val old = bits
        if (old != null) scratch.andNot(old) else each(scratch::clear)
        if (!scratch.isEmpty) addDisjoint(scratch, scratch.cardinality())
    }

    fun intersects(other: GllPositions): Boolean {
        val left = bits
        val right = other.bits
        if (left != null && right != null) return left.intersects(right)
        if (count <= other.count) each { if (other.contains(it)) return true }
        else other.each { if (contains(it)) return true }
        return false
    }
}
