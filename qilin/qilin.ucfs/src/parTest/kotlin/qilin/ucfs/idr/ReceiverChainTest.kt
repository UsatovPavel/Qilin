package qilin.ucfs.idr

import org.junit.Test
import qilin.core.pag.LocalVarNode
import qilin.ucfs.QilinSession
import qilin.ucfs.benchmark.CorePagTest
import qilin.ucfs.graph.ImportedGraph
import kotlin.test.assertEquals
import qilin.ucfs.idr.IdrExport.IdrEdge

class ReceiverChainTest {
    @Test
    fun privilegedActionKeepsTheCallThatCreatedIt() {
        CorePagTest.setUp()
        val pta = QilinSession.runSpark("qilin.microben.core.natives.PrivilegedActions2")
        val pag = ImportedGraph.build(pta)
        val vf = IdrExport.build(pta, pag)
        val result = PartialCallPar().pointsTo(vf, FieldTransfers.build(pta, vf, vf.edges, true))
        fun local(name: String) = pag.nodes.indices.single {
            val node = pag.nodes[it] as? LocalVarNode
            node?.method?.name == "main" && node.variable.toString() == name
        }
        val a = result.getValue(local("o1")).single()
        val b = result.getValue(local("o2")).single()
        val read = vf.edges.single { it.label.startsWith("cb--") }.dst
        val runReturn = vf.edges.single { it.src == read && it.label == "normal" }.dst
        val nativeValue = vf.edges.single { it.src == runReturn && it.label.startsWith("cp--") }.dst
        val nativeReturn = vf.edges.single { it.src == nativeValue && it.label == "normal" }.dst
        for (v in listOf(read, runReturn, nativeValue, nativeReturn)) assertEquals(setOf(a, b), result[v])
        assertEquals(setOf(a), result[local("v1")])
        assertEquals(setOf(b), result[local("v2")])
    }

    private val accesses = listOf(IdrEdge(0, 1, "ob--f"), IdrEdge(2, 3, "cb--f"))

    @Test
    fun unwindInReverseThenEnterInOrderIncludingRepeatedSites() {
        val result = FieldTransfers.group(4, accesses, true, { v, _ ->
            if (v == 1) listOf(7, 8, 8) else listOf(7, 9)
        }) { setOf(42) }
        assertEquals(4, result.helpers)
        assertEquals(listOf("cp--8", "cp--8", "cp--7", "op--7", "op--9"), result.edges.map { it.label })
        assertEquals(listOf(0, 4, 5, 6, 7), result.edges.map { it.src })
        assertEquals(listOf(4, 5, 6, 7, 3), result.edges.map { it.dst })
        val same = FieldTransfers.group(4, accesses, true, { _, _ -> listOf(1) }) { setOf(42) }
        assertEquals(listOf("cp--1", "op--1"), same.edges.map { it.label })
        val empty = FieldTransfers.group(4, accesses, true, { _, _ -> emptyList() }) { setOf(42) }
        assertEquals(listOf(IdrEdge(0, 3, "normal")), empty.edges)
    }

    @Test
    fun oneUnprovedAlternativeKeepsTheWholePairBroad() {
        val other = listOf(IdrEdge(0, 4, "ob--g"), IdrEdge(5, 3, "cb--g"))
        for (unknown in listOf(null, setOf(42, 43), setOf(42))) {
            for (edges in listOf(accesses + other, other + accesses)) {
                val result = FieldTransfers.group(6, edges, true, { v, _ ->
                    if (v == 4) null else listOf(v)
                }) { if (it == 4) unknown else setOf(42) }
                assertEquals(listOf(IdrEdge(0, 3, "pass")), result.edges)
            }
        }
    }

    @Test
    fun twoValuesAndTwoHistoriesDoNotSharePrivateChainVertices() {
        val edges = accesses + listOf(IdrEdge(0, 4, "ob--f"), IdrEdge(5, 6, "ob--f"))
        val result = FieldTransfers.group(7, edges, true, { v, _ -> listOf(v) }) { setOf(42) }
        assertEquals(3, result.helpers)
        assertEquals(6, result.edges.size)
        assertEquals(3, result.edges.filter { it.src == 0 || it.src == 5 }.map { it.dst }.distinct().size)
        assertEquals(3, result.edges.count { it.dst == 3 && it.label == "op--2" })
    }
}
