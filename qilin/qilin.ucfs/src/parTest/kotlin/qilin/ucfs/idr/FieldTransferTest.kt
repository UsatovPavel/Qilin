package qilin.ucfs.idr

import org.junit.Test
import qilin.ucfs.QilinSession
import qilin.ucfs.benchmark.CorePagTest
import qilin.ucfs.graph.ImportedGraph
import kotlin.test.assertTrue
import kotlin.test.assertEquals
import qilin.ucfs.idr.IdrExport.IdrEdge

class FieldTransferTest {
    @Test
    fun constructorStoresReachReadsThroughTheCallersBase() {
        CorePagTest.setUp()
        val pta = QilinSession.runSpark("qilin.microben.core.field.FieldSensitivity1")
        val pag = ImportedGraph.build(pta)
        val vf = IdrExport.build(pta, pag)
        val solver = PartialCallPar()
        val result = solver.pointsTo(vf, FieldTransfers.build(pta, pag, vf.edges, true))
        assertEquals(solver.pointsTo(vf, FieldTransfers.build(pta, pag, vf.edges, false)), result)
        val destinations = vf.edges.filter { it.label.startsWith("cb--") }.map { it.dst }.toSet()
        assertTrue(destinations.isNotEmpty())
        val constructorStores = vf.edges.filter { it.label.startsWith("ob--") }
        val fields = constructorStores.associateBy { it.label.substringAfter("--") }
        for (read in vf.edges.filter { it.label.startsWith("cb--") }) {
            val store = fields.getValue(read.label.substringAfter("--"))
            val values = result.getValue(store.src)
            assertTrue(values.isNotEmpty() && result[read.dst].orEmpty().containsAll(values), "$store -> $read")
        }
    }

    @Test
    fun unknownReceiversJoinEitherSideWithoutMixingFields() {
        val stores = (0..2).map { IdrEdge(it, it + 3, "ob--f") }
        val loads = (6..8).map { IdrEdge(it, it + 3, "cb--f") } + IdrEdge(6, 12, "cb--g")
        val bases = listOf(setOf(7, 8), setOf(11), null)
        val result = FieldTransfers.group(13, stores + loads, false) { bases[it % 3] }
        assertEquals(0, result.helpers)
        assertEquals(setOf(0 to 9, 0 to 11, 1 to 10, 1 to 11, 2 to 9, 2 to 10, 2 to 11),
            result.edges.map { it.src to it.dst }.toSet())
        assertEquals(7, result.edges.size)
    }

    @Test
    fun helpersOnlyForProfitableProducts() {
        val stores = (0..2).map { IdrEdge(it, 3, "ob--f") }
        val loads = (4..5).map { IdrEdge(3, it, "cb--f") }
        val packed = FieldTransfers.group(6, stores + loads, true) { setOf(1) }
        assertEquals(1, packed.helpers)
        assertEquals(3, packed.edges.count { it.dst == 6 && it.label == "put" })
        assertEquals(2, packed.edges.count { it.src == 6 && it.label == "take" })
        val direct = FieldTransfers.group(6, stores.drop(1) + loads, true) { setOf(1) }
        assertEquals(0, direct.helpers)
        assertEquals(4, direct.edges.count { it.label == "pass" })
    }

    @Test
    fun overlappingProductsNeverCostMoreEdgesThanDistinctPairs() {
        val stores = (0..2).map { IdrEdge(it, 3, "ob--f") }
        val loads = (4..7).map { IdrEdge(it, it + 4, "cb--f") }
        val packed = FieldTransfers.group(12, stores + loads, true) {
            when (it) {
                4 -> setOf(1)
                7 -> setOf(3)
                else -> setOf(1, 2, 3)
            }
        }
        assertEquals(1, packed.helpers)
        assertEquals(7, packed.edges.size)
        assertEquals((8..11).toSet(), packed.edges.filter { it.label == "take" }.map { it.dst }.toSet())
    }

    @Test
    fun provenEmptyArrayCannotConnectEvenToAnUnknownBase() {
        val accesses = listOf(IdrEdge(0, 1, "ob--f"), IdrEdge(2, 3, "cb--f"))
        for (empty in listOf(1, 2)) {
            val result = FieldTransfers.group(4, accesses, true) { if (it == empty) emptySet() else null }
            assertTrue(result.edges.isEmpty())
        }
    }
}
