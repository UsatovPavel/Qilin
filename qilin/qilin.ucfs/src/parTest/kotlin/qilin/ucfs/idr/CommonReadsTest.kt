package qilin.ucfs.idr

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import qilin.ucfs.idr.IdrExport.IdrEdge

class CommonReadsTest {
    private fun expand(transfers: FieldTransfers): List<Pair<Int, Int>> {
        val exits = transfers.edges.filter { it.label == "take" }.groupBy { it.src }
        return transfers.edges.flatMap { edge ->
            when (edge.label) {
                "put" -> exits.getValue(edge.dst).map { edge.src to it.dst }
                "pass" -> listOf(edge.src to edge.dst)
                "take" -> emptyList()
                else -> error("unexpected transfer $edge")
            }
        }
    }

    @Test
    fun sharedUnknownReadersAndPrivateReadersStayDistinct() {
        val stores = (0..3).map { IdrEdge(it, it + 4, "ob--a") }
        val reads = (4..7).map { IdrEdge(it, it + 4, "cb--a") } +
            (13..22).map { IdrEdge(12, it, "cb--a") }
        val result = FieldTransfers.group(23, stores + reads, true) { if (it == 12) null else setOf(it) }
        val expected = (0..3).flatMap { x -> ((13..22).toList() + (x + 8)).map { x to it } }
        assertEquals(expected.size, expand(result).size)
        assertEquals(expected.toSet(), expand(result).toSet())
        assertTrue(result.edges.size <= 18, "expected one shared product and four private edges, got ${result.edges.size}")
    }

    @Test
    fun compareExpandedPairsWithUnpackedTransfersAcrossOverlappingFields() {
        val rng = kotlin.random.Random(391)
        repeat(128) {
            val edges = mutableListOf<IdrEdge>()
            val bases = (0..15).associateWith {
                if (rng.nextBoolean()) null else (0..3).filter { rng.nextBoolean() }.toSet()
            }
            repeat(80) {
                val field = rng.nextInt(3)
                val receiver = rng.nextInt(16)
                val value = rng.nextInt(16, 48)
                edges += if (rng.nextBoolean()) IdrEdge(value, receiver, "ob--$field")
                    else IdrEdge(receiver, value, "cb--$field")
            }
            fun transfers(packed: Boolean) = FieldTransfers.group(48, edges, packed) { bases.getValue(it) }
            val direct = transfers(false)
            val packed = transfers(true)
            val expansion = expand(packed)
            assertEquals(expand(direct).toSet(), expansion.toSet())
            assertEquals(direct.edges.size, expansion.size)
            assertTrue(packed.edges.size <= direct.edges.size)
        }
    }
}
