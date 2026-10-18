package qilin.ucfs

import org.junit.BeforeClass
import org.junit.Test
import qilin.core.pag.LocalVarNode
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * M6 acceptance (D6.2): export of the CI constraint graph to the interleaved-Dyck input of cfl-idr-with-gll.
 * Value-flow orientation; `normal` for intraprocedural ALLOC/ASSIGN, `op--c`/`cp--c` for argument/receiver passing and
 * return at call site c, `ob--f`/`cb--f` for store/load of field f.
 */
class IdrExportTest {
    companion object {
        @JvmStatic
        @BeforeClass
        fun setUp() = CorePagTest.setUp()

        val PROGRAMS = listOf(
            "qilin.microben.core.field.FieldSensitivity1",
            "qilin.microben.core.call.VirtualCall1",
            "qilin.microben.core.assign.ReturnValue2",
            "qilin.microben.core.array.ArrayCopy",
        )
        private val LABEL = Regex("normal|[oc][pb]--\\d+")
    }

    private fun pairs(pag: CiPag, kinds: Set<EdgeKind>, origins: Set<EdgeOrigin>) =
        pag.graph.edges.filter { it.kind in kinds && it.origin in origins }.map { it.src to it.dst }.toSet()

    @Test
    fun edgeKindsCorrespondToTheConstraintGraph() {
        val intra = setOf(EdgeOrigin.INTRA, EdgeOrigin.ROOT, EdgeOrigin.FINALIZER)
        for (mc in PROGRAMS) {
            val pta = QilinSession.runSpark(mc)
            val pag = CiPag.build(pta)
            val idr = IdrExport.build(pta, pag)
            for (e in idr.edges) assertTrue(LABEL.matches(e.label), "$mc: label ${e.label}")
            fun sel(p: (String) -> Boolean) = idr.edges.filter { p(it.label) }.map { it.src to it.dst }.toSet()
            assertEquals(pairs(pag, setOf(EdgeKind.ALLOC, EdgeKind.ASSIGN), intra), sel { it == "normal" }, "$mc: normal")
            assertEquals(pairs(pag, setOf(EdgeKind.STORE), EdgeOrigin.values().toSet()), sel { it.startsWith("ob--") }, "$mc: ob = store y -> b")
            assertEquals(pairs(pag, setOf(EdgeKind.LOAD), EdgeOrigin.values().toSet()), sel { it.startsWith("cb--") }, "$mc: cb = load b -> x")
            assertEquals(pairs(pag, setOf(EdgeKind.ASSIGN), setOf(EdgeOrigin.CALL_ARG, EdgeOrigin.RECV_THIS)), sel { it.startsWith("op--") }, "$mc: op = arg/receiver passing")
            assertEquals(pairs(pag, setOf(EdgeKind.ASSIGN), setOf(EdgeOrigin.CALL_RET)), sel { it.startsWith("cp--") }, "$mc: cp = return")
            // one numbering of call sites for op and cp: ids in range, and all edges of one id belong to one caller
            // (op: the source is the caller's argument/receiver; cp: the target is the caller's destination)
            val callerOf = HashMap<Int, MutableSet<String>>()
            for (e in idr.edges.filter { it.label[1] == 'p' }) {
                val c = e.label.substringAfter("--").toInt()
                assertTrue(c in 0 until idr.callSites, "$mc: call-site id $c in range")
                val callerVar = pag.nodes[if (e.label[0] == 'o') e.src else e.dst]
                if (callerVar is LocalVarNode) callerOf.getOrPut(c) { HashSet() }.add(callerVar.method.signature)
            }
            assertTrue(callerOf.values.all { it.size == 1 }, "$mc: each call-site id belongs to one caller: $callerOf")
            // store/load ids are field ids of the constraint graph
            assertTrue(idr.edges.filter { it.label[1] == 'b' }.all { it.label.substringAfter("--").toInt() in 0 until pag.graph.fieldCount })
        }
    }

    @Test
    fun fieldSensitivity1ConcreteEdges() {
        val pta = QilinSession.runSpark(CorePagTest.FS1)
        val pag = CiPag.build(pta)
        val idr = IdrExport.build(pta, pag)
        val init = "<${CorePagTest.FS1}\$A: void <init>(java.lang.Object,java.lang.Object)>"
        fun inInit(v: Int) = pag.nodes[v].let { it is LocalVarNode && it.method.signature == init }
        // A.<init>: this.f = o1; this.g = o2 -> two ob edges into the same base with two different field ids
        val obInInit = idr.edges.filter { it.label.startsWith("ob--") && inInit(it.dst) }
        assertEquals(2, obInInit.size, "two stores in A.<init>: $obInInit")
        assertEquals(1, obInInit.map { it.dst }.toSet().size, "same base (this)")
        assertEquals(2, obInInit.map { it.label }.toSet().size, "different fields")
        // main calls new A(o1, o2): the receiver and both arguments enter A.<init> under the same call-site id
        val opIntoInit = idr.edges.filter { it.label.startsWith("op--") && inInit(it.dst) }
        assertEquals(3, opIntoInit.size, "receiver + 2 arguments: $opIntoInit")
        assertEquals(1, opIntoInit.map { it.label }.toSet().size, "one call site")
    }

    @Test
    fun dotRoundTripsThroughUcfsParser() {
        val pta = QilinSession.runSpark(CorePagTest.FS1)
        val pag = CiPag.build(pta)
        val idr = IdrExport.build(pta, pag)
        val f = File.createTempFile("idr", ".dot")
        idr.writeDot(f)
        val g = org.ucfs.input.DotParser().parseDot(f.readText())
        val n = g.edges.values.sumOf { it.size }
        assertEquals(idr.edges.size, n, "edge count after DotParser")
        assertTrue(File(f.path.removeSuffix(".dot") + ".map.tsv").readLines().size > pag.nodes.size, "map file: header + one line per vertex")
    }
}
