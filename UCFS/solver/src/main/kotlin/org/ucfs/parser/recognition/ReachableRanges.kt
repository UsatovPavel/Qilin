package org.ucfs.parser.recognition

import org.ucfs.sppf.node.InputRange
import org.ucfs.sppf.node.LeafSppfNode
import org.ucfs.sppf.node.Range
import org.ucfs.sppf.node.RangeSppfNode
import org.ucfs.sppf.node.RsmRange

internal class ReachableRanges<V>(
    private val pairs: Set<Pair<V, V>>,
    private val rsmRange: RsmRange
) : AbstractSet<RangeSppfNode<V>>() {
    override val size: Int get() = pairs.size

    override fun iterator(): Iterator<RangeSppfNode<V>> {
        val pairsIterator = pairs.iterator()
        return object : Iterator<RangeSppfNode<V>> {
            override fun hasNext(): Boolean = pairsIterator.hasNext()

            override fun next(): RangeSppfNode<V> {
                val (from, to) = pairsIterator.next()
                return LeafSppfNode(InputRange(from, to), rsmRange, Range)
            }
        }
    }

    override fun contains(element: RangeSppfNode<V>): Boolean {
        if (element !is LeafSppfNode || element.type != Range || element.rsmRange != rsmRange) return false
        val range = element.inputRange ?: return false
        return (range.from to range.to) in pairs
    }
}
