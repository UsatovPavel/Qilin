package org.ucfs.sppf.node

import org.ucfs.rsm.RsmState
import org.ucfs.rsm.symbol.ITerminal
import org.ucfs.sppf.SppfStorage

private const val SHIFT = 13
private const val SIZE = 1 shl SHIFT
private const val MASK = SIZE - 1

/** Canonical GLL prefix. Only the two ranges participate in equality. */
internal data class WitnessRange<V>(
    override val inputRange: InputRange<V>,
    override val rsmRange: RsmRange
) : RangeSppfNode<V>() {
    var id = 0
    var head = 0
    override val type get() = Range
    override val children: Nothing get() = error("Use the terminal visitor")
    override fun hasChild(target: RangeSppfNode<V>): Nothing = error("Use the terminal visitor")
    override fun addChild(child: RangeSppfNode<V>): Nothing = error("Use the terminal visitor")

    // Avoid systematic collisions between (x,y) and (x+1,y-31) in large integer graphs.
    override fun hashCode(): Int {
        var h = inputRange.from.hashCode() * -1640531527 + inputRange.to.hashCode()
        h = (h xor (h ushr 16)) * -2048144789 + rsmRange.from.hashCode()
        return (h xor (h ushr 13)) * -1028477387 + rsmRange.to.hashCode()
    }
}

/**
 * Project a forest onto its terminal union. Each alternative links to one or two
 * canonical ranges, or carries a negative terminal index. Epsilon has no edges.
 * Keep links even for already completed ranges: their parents must see alternatives
 * discovered by late GSS returns. Nothing here reconstructs individual parse trees.
 */
internal class WitnessStorage<V> : SppfStorage<V>() {
    private val canonical = HashMap<WitnessRange<V>, WitnessRange<V>>()
    private val rows = ArrayList<Array<WitnessRange<V>?>>()
    private val labels = ArrayList<ITerminal>()
    private val labelIds = HashMap<ITerminal, Int>()
    private val links = ArrayList<IntArray>()
    private var last = 0

    private fun range(input: InputRange<V>, rsm: RsmRange): WitnessRange<V> {
        val key = WitnessRange(input, rsm)
        return canonical.getOrPut(key) {
            check(canonical.size < Int.MAX_VALUE) { "Too many witness ranges" }
            val index = canonical.size
            if (index and MASK == 0) rows.add(arrayOfNulls(SIZE))
            rows[index ushr SHIFT][index and MASK] = key
            key.id = index + 1
            key
        }
    }

    private fun link(parent: WitnessRange<V>, first: Int, second: Int = 0): WitnessRange<V> {
        val old = parent.head
        if (old != 0) {
            val page = links[(old - 1) ushr SHIFT]
            val at = ((old - 1) and MASK) * 3
            if (page[at] == first && page[at + 1] == second) return parent
        }
        check(last < Int.MAX_VALUE) { "Too many witness dependencies" }
        if (last and MASK == 0) links.add(IntArray(SIZE * 3))
        val page = links[last ushr SHIFT]
        val at = (last and MASK) * 3
        page[at] = first
        page[at + 1] = second
        page[at + 2] = old
        parent.head = ++last
        return parent
    }

    override fun addNonterminalNode(
        input: InputRange<V>, rsm: RsmRange, startState: RsmState, childSppf: RangeSppfNode<V>?
    ): WitnessRange<V> {
        val parent = range(input, rsm)
        return if (childSppf == null) parent else link(parent, (childSppf as WitnessRange).id)
    }

    override fun addEpsilonNode(input: InputRange<V>, rsmRange: RsmRange, rsmState: RsmState) =
        range(input, rsmRange)

    override fun addNode(input: InputRange<V>, rsm: RsmRange, terminal: ITerminal): WitnessRange<V> {
        val id = labelIds.getOrPut(terminal) {
            labels.add(terminal)
            -labels.size
        }
        return link(range(input, rsm), id)
    }

    override fun addIntermediateNode(
        leftSubtree: RangeSppfNode<V>, rightSubtree: RangeSppfNode<V>
    ): WitnessRange<V> {
        val right = rightSubtree as WitnessRange
        if (leftSubtree.type is EmptyType) return right
        val left = leftSubtree as WitnessRange
        val input = InputRange(left.inputRange.from, right.inputRange.to)
        val rsm = RsmRange(left.rsmRange.from, right.rsmRange.to)
        return link(range(input, rsm), left.id, right.id)
    }

    /** Single-use walk. Complementing the head marks a row when scheduled, including cycles. */
    fun visit(roots: Set<RangeSppfNode<V>>, includeRoot: (V, V) -> Boolean, emit: (V, ITerminal, V) -> Unit) {
        val stack = ArrayDeque<WitnessRange<V>>()
        fun push(row: WitnessRange<V>) {
            if (row.head > 0) {
                row.head = row.head.inv()
                stack.addLast(row)
            }
        }
        fun enqueue(id: Int) = push(rows[(id - 1) ushr SHIFT][(id - 1) and MASK]!!)
        for (root in roots) {
            val r = root as WitnessRange
            if (!includeRoot(r.inputRange.from, r.inputRange.to)) continue
            push(r)
            while (stack.isNotEmpty()) {
                val row = stack.removeLast()
                var next = row.head.inv()
                while (next != 0) {
                    val page = links[(next - 1) ushr SHIFT]
                    val at = ((next - 1) and MASK) * 3
                    val first = page[at]
                    if (first < 0) emit(row.inputRange.from, labels[-first - 1], row.inputRange.to)
                    else enqueue(first)
                    if (page[at + 1] != 0) enqueue(page[at + 1])
                    next = page[at + 2]
                }
            }
        }
    }
}
