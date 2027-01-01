package qilin.ucfs.idr

import java.io.File
import qilin.core.pag.GlobalVarNode
import soot.SootField
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import qilin.ucfs.QilinSession

class LiveParTest {
    @Test fun delayedReceiversAndSitesGrowTheGraph() {
        val main = "qilin.ucfs.benchmark.csprogs.LiveCalls"
        val jre = File("../artifact/benchmarks/JREs/jre1.6.0_45").canonicalPath
        QilinSession.setUp(listOf("-apppath", System.getProperty("csprogs.dir"), "-mainclass", main,
            "-se", "-jre=$jre", "-clinit=ONFLY", "-precisearray"))
        val events = mutableListOf<String>()
        val result = LivePar.solve(events::add)
        val edges = events.filter { it.startsWith("edge ") }
        fun to(method: String) = edges.filter { it.endsWith(method) }
        fun round(line: String) = line.split(' ')[1].toInt()
        val a = to("LiveCalls\$A: java.lang.Object value()>")
        val b = to("LiveCalls\$B: java.lang.Object value()>")
        assertTrue(edges.none { "Unused" in it })
        assertEquals(3, a.size, a.toString()) // main, later and recursive body
        assertEquals(3, b.size, b.toString()) // direct, join and field
        assertEquals(1, events.count { it.startsWith("body ") && it.endsWith("LiveCalls\$A: java.lang.Object value()>") })
        assertTrue(a.any { "later(" in it && round(it) > 0 })
        assertTrue(edges.any { "recurse(" in it.substringBefore(" target=") && "recurse(" in it.substringAfter(" target=") })
        assertEquals(0, round(a.first()))
        assertTrue(b.all { round(it) > 0 })
        fun site(line: String) = line.substringAfter(" site=").substringBefore(" ")
        assertEquals(1, a.map(::site).intersect(b.map(::site).toSet()).size)
        assertTrue(events.any { it.startsWith("empty 0 ") && b.any { hit -> site(hit) == site(it) } })
        fun types(field: String): Set<String> {
            val position = result.graph.nodes.indices.single {
                val node = result.graph.nodes[it] as? GlobalVarNode
                val variable = node?.variable as? SootField
                variable?.name == field && variable.declaringClass.name == main
            }
            return result.answer.getValue(position).mapTo(HashSet()) { result.graph.nodes[it].type.toString() }
        }
        assertEquals(setOf(main + "\$A"), types("left"))
        assertEquals(setOf(main + "\$B"), types("right"))
        assertEquals(setOf(main + "\$A", main + "\$B"), types("either"))
    }
}
