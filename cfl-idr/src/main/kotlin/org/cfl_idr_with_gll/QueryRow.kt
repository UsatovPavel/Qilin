package org.cfl_idr_with_gll

/** Immutable sorted endpoint IDs of one completed source. */
internal sealed class QueryRow(val size: Int) {
    abstract operator fun contains(id: Int): Boolean
    abstract operator fun iterator(): IntIterator

    private class Sparse(private val ids: IntArray) : QueryRow(ids.size) {
        override fun contains(id: Int) = ids.binarySearch(id) >= 0
        override fun iterator() = ids.iterator()
    }

    private class Dense(ids: IntArray, count: Int) : QueryRow(ids.size) {
        private val base = ids.first()
        private val words = LongArray(count)

        init {
            for (id in ids) {
                val bit = id - base
                val word = bit / Long.SIZE_BITS
                words[word] = words[word] or (1L shl (bit % Long.SIZE_BITS))
            }
        }

        override fun contains(id: Int): Boolean {
            val offset = id.toLong() - base
            if (offset < 0 || offset >= words.size.toLong() * Long.SIZE_BITS) return false
            val bit = offset.toInt()
            return words[bit / Long.SIZE_BITS] and (1L shl (bit % Long.SIZE_BITS)) != 0L
        }

        override fun iterator() = object : IntIterator() {
            private var word = 0
            private var bits = words[0]

            override fun hasNext(): Boolean {
                while (bits == 0L && word < words.lastIndex) bits = words[++word]
                return bits != 0L
            }

            override fun nextInt(): Int {
                if (!hasNext()) throw NoSuchElementException()
                val id = base + word * Long.SIZE_BITS + bits.countTrailingZeroBits()
                bits = bits and (bits - 1)
                return id
            }
        }
    }

    fun copyIds(): IntArray {
        val cursor = iterator()
        return IntArray(size) { cursor.nextInt() }
    }

    // Merge original IDs, even when bitmap bases differ. Only the scratch array is writable.
    fun intersectInto(scratch: IntArray, length: Int): Int {
        var i = 0
        var kept = 0
        for (id in this) {
            while (i < length && scratch[i] < id) i++
            if (i == length) break
            if (scratch[i] == id) scratch[kept++] = scratch[i++]
        }
        return kept
    }

    fun intersection(other: QueryRow): QueryRow? {
        val smaller = if (size <= other.size) this else other
        val larger = if (smaller === this) other else this
        val common = smaller.copyIds()
        val n = larger.intersectInto(common, common.size)
        return when (n) {
            0 -> null
            smaller.size -> smaller
            else -> sorted(common.copyOf(n))
        }
    }

    companion object {
        private const val OVERHEAD_BYTES = 32L

        // Takes ownership of an exact, sorted, duplicate-free array. A bitmap must save
        // at least a quarter of the payload even with an allowance for object metadata.
        fun sorted(ids: IntArray): QueryRow {
            if (ids.isEmpty()) return Sparse(ids)
            val span = ids.last().toLong() - ids.first()
            val words = span / Long.SIZE_BITS + 1
            val bytes = OVERHEAD_BYTES + words * Long.SIZE_BYTES
            val budget = ids.size.toLong() * (Int.SIZE_BYTES - 1)
            return if (span <= Int.MAX_VALUE && bytes <= budget) Dense(ids, words.toInt()) else Sparse(ids)
        }
    }
}
