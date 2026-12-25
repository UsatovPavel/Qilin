package qilin.ucfs.after

import org.junit.Test
import qilin.core.pag.AllocNode
import qilin.core.pag.GlobalVarNode
import qilin.core.pag.LocalVarNode
import qilin.core.pag.MergedNewExpr
import qilin.ucfs.QilinSession
import soot.SootField
import soot.jimple.ClassConstant
import soot.jimple.Stmt
import soot.jimple.StringConstant
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LocalStringBoundaryTest {
    @Test
    fun mergedAllocationsAndStringLiteralsKeepBothBoundaries() {
        val main = "qilin.ucfs.benchmark.csprogs.LiteralBoundaries"
        QilinSession.setUp(listOf(
            "--apppath", System.getProperty("csprogs.dir"), "--mainclass", main,
            "--singleentry", "--mergeheap", "--clinitmode", "ONFLY",
            "--jre", File("../artifact/benchmarks/JREs/jre1.6.0_45").canonicalPath,
        ))
        val pta = QilinSession.runSpark()
        val g = IdrExport.exportSymbolic(pta, IdrCalls.CS)
        val nodes = g.vertices.map { it.node }.toSet()
        val globals = nodes.filterIsInstance<GlobalVarNode>()
        val literals = globals.filter { it.variable is StringConstant }
        val locals = nodes.filterIsInstance<LocalVarNode>()
        val objects = nodes.filterIsInstance<AllocNode>()
        assertTrue(objects.any { it.newExpr is MergedNewExpr })
        assertTrue(literals.size >= 2)
        for (v in locals + literals) {
            assertEquals(-1, g.idOf(IdrVertex(v, Layer.F_IN)), v.toString())
            assertEquals(-1, g.idOf(IdrVertex(v, Layer.B_IN)), v.toString())
            assertEquals(Layer.F, g.vertices[g.answerVertex(v)].layer)
        }
        for (o in objects) assertEquals(Layer.OBJ, g.vertices[g.sourceVertex(o)].layer)
        assertTrue(globals.any { it.variable is SootField })
        assertTrue(globals.any { it.variable is ClassConstant })
        for (v in globals - literals.toSet()) {
            assertEquals(Layer.F_IN, g.vertices[g.answerVertex(v)].layer)
            assertTrue(g.idOf(IdrVertex(v, Layer.B_IN)) >= 0)
        }
        fun site(name: String) = g.sites.indices.single {
            (g.sites[it] as Stmt).invokeExpr.methodRef.name == name
        }
        // The shared string allocation can leave either factory via an unmatched return.
        val sources = literals.map { v ->
            val to = g.idOf(IdrVertex(v, Layer.F))
            val obj = g.edges.single { it.to == to && g.vertices[it.from].layer == Layer.OBJ }.from
            g.sourceVertex(g.vertices[obj].node as AllocNode)
        }.distinct()
        val source = sources.single()
        assertTrue(g.callLoops.none { it.vertex == source })
        for (factory in listOf("left", "right")) {
            assertTrue(g.edges.any { it.label == "cp--${site(factory)}" })
        }

        // With -mh, both Box allocations denote one object. The store call can still be
        // open when the path reaches the result of the field read back in main.
        val read = g.edges.single {
            it.label.startsWith("cb--") && !it.label.endsWith("r") &&
                (g.vertices[it.to].node as? LocalVarNode)?.method?.name == "main"
        }
        val end = g.answerVertex(g.vertices[read.to].node as LocalVarNode)
        assertEquals(read.to, end)
        assertTrue(g.callLoops.none { it.vertex == end })
        assertTrue(g.vertices.none { it.layer.name == "END" })
        assertTrue(g.callLoops.all { g.vertices[it.vertex].node in globals - literals.toSet() })

        val explicit = IdrExport.export(pta, IdrCalls.CS)
        assertEquals(explicit.vertices, g.vertices)
        assertEquals(explicit.edges.toSet(), g.expandedEdgesForTesting().toSet())
    }
}
