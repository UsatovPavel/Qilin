package org.cfl_idr_with_gll

import org.cfl_idr_with_gll.models.SppfEdge
import org.ucfs.input.Edge
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.ITerminal
import java.util.RandomAccess

private typealias Arc = Edge<Int, TerminalInputLabel>
private typealias PhaseGraph = InputGraph<Int, TerminalInputLabel>

/** Only the list is mutable. Forks keep separate mutation and iterator state. */
internal class PhaseRow<E> private constructor(
    private var data: MutableList<E>,
    private var shared: Boolean
) : AbstractMutableList<E>(), RandomAccess {
    override val size get() = data.size
    override fun get(index: Int) = data[index]

    fun fork(): PhaseRow<E> {
        shared = true
        return PhaseRow(data, true)
    }

    private fun writable(): MutableList<E> {
        if (shared) {
            data = ArrayList(data)
            shared = false
        }
        return data
    }

    override fun set(index: Int, element: E): E = writable().set(index, element)

    override fun add(index: Int, element: E) {
        writable().add(index, element)
        modCount++
    }

    override fun removeAt(index: Int): E {
        val old = writable().removeAt(index)
        modCount++
        return old
    }

    companion object {
        // Only accept rows of the private, filtered graph at the end of parsing.
        fun <E> take(row: MutableList<E>): PhaseRow<E> =
            if (row is PhaseRow<E>) row else PhaseRow(row, false)
    }
}

/** Preserve first-emission order. Never infer equality from degree alone. */
private class Selection(private val original: MutableList<Arc>) {
    private var length = 0
    private var replacement: MutableList<Arc>? = null

    fun append(label: ITerminal, to: Int) {
        val edge = original.getOrNull(length)
        if (replacement == null && edge != null && edge.targetVertex == to && edge.label.terminal == label) {
            length++
            return
        }
        val row = replacement ?: ArrayList(original.subList(0, length)).also { replacement = it }
        row.add(Edge(TerminalInputLabel(label), to))
    }

    fun finish(): PhaseRow<Arc> {
        val row = replacement ?: if (length == original.size) original else ArrayList(original.subList(0, length))
        return PhaseRow.take(row)
    }
}

/** Consumes the private mate-filtered graph. The public input is never transferred. */
internal fun phaseSupport(
    input: PhaseGraph,
    visit: ((Int, ITerminal, Int) -> Unit) -> Unit
): PhaseGraph {
    if (input.javaClass != InputGraph::class.java) return witnessGraph(input, visit)
    val edges = mutableSetOf<SppfEdge<Int>>()
    visit { from, label, to -> edges.add(SppfEdge(from, label, to)) }
    val output = PhaseGraph()
    val rows = LinkedHashMap<Int, Selection>()
    for (edge in edges) {
        output.addVertex(edge.from)
        output.addVertex(edge.to)
        rows.getOrPut(edge.from) { Selection(input.edges.getValue(edge.from)) }.append(edge.label, edge.to)
    }
    for ((start, row) in rows) output.edges[start] = row.finish()
    return output
}
