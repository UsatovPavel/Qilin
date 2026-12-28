package qilin.ucfs.idr

import org.junit.Test
import qilin.ucfs.idr.IdrExport.IdrEdge
import qilin.ucfs.QilinSession
import qilin.ucfs.benchmark.CorePagTest
import qilin.ucfs.graph.ImportedGraph
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SharedFieldBaseTest {
    @Test
    fun twoReceiversOfTheSameObjectKeepTheStoredValue() {
        CorePagTest.setUp()
        val pta = QilinSession.runSpark("qilin.microben.core.field.FieldSensitivity1")
        val pag = ImportedGraph.build(pta)
        val vf = IdrExport.build(pta, pag)
        val extended = vf.withSharedFields(pta)
        val answer = PartialCallPar().pointsTo(extended)
        assertTrue(answer.keys.all { it < vf.vertexCount })
        assertEquals(vf.edges, extended.edges.take(vf.edges.size))
        val reads = vf.edges.filter { it.label.startsWith("cb--") }
        assertEquals(2, reads.size)
        for (read in reads) {
            val store = vf.edges.single { it.label == "ob--" + read.label.substringAfter("--") }
            assertTrue(store.dst != read.src)
            val a = pta.reachingObjects(pag.nodes[store.dst]).toCIPointsToSet().toCollection()
            val b = pta.reachingObjects(pag.nodes[read.src]).toCIPointsToSet().toCollection()
            assertTrue(a.intersect(b.toSet()).isNotEmpty())
            val stored = answer.getValue(store.src)
            assertTrue(stored.isNotEmpty())
            assertTrue(answer[read.dst].orEmpty().containsAll(stored), "$store -> $read lost $stored")
        }
    }

    @Test
    fun unknownReceiversDoNotJoinKnownDisjointBases() {
        val stores = (0..3).map { IdrEdge(it, it + 4, "ob--f") }
        val loads = (8..11).map { IdrEdge(it, it + 4, "cb--f") } + IdrEdge(8, 16, "cb--g")
        val bases = listOf(setOf(7, 8), setOf(11), null, emptySet())
        val ext = SharedFieldBase.group(17, stores + loads) { bases[it % 4] }
        val pairs = buildSet {
            for (put in ext.edges) for (take in ext.edges) {
                if (put.dst == take.src) add(put.src to take.dst)
            }
        }
        assertEquals(setOf(0 to 12, 0 to 14, 1 to 13, 1 to 14, 2 to 12, 2 to 13, 2 to 14), pairs)
        assertEquals(5, ext.cells.size)
        assertEquals(setOf(7, 8, 11), ext.cells.mapNotNull { it.allocation }.toSet())
    }

    @Test
    fun sharedVariableKeepsIndependentCellsForSuccessiveReads() {
        val access = listOf(IdrEdge(0, 1, "ob--f"), IdrEdge(2, 3, "cb--f"),
            IdrEdge(3, 4, "ob--g"), IdrEdge(5, 6, "cb--g"))
        val ext = SharedFieldBase.group(7, access) { setOf(42) }
        assertEquals(listOf(IdrEdge(0, 7, "ob--f"), IdrEdge(7, 3, "cb--f"),
            IdrEdge(3, 8, "ob--g"), IdrEdge(8, 6, "cb--g")), ext.edges)
    }
}
