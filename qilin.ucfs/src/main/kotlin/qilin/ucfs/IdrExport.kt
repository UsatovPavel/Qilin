package qilin.ucfs

import qilin.core.PTA
import soot.RefLikeType
import soot.Unit as SootUnit
import soot.jimple.AssignStmt
import soot.jimple.InstanceInvokeExpr
import soot.jimple.NullConstant
import java.io.File

/**
 * Export of the CI constraint graph ([CiPag]) to the input of cfl-idr-with-gll (interleaved Dyck reachability),
 * in value-flow orientation (an edge u -> v means "the value of u flows into v"):
 *
 *   ALLOC o -> x, ASSIGN y -> x inside a method (incl. ROOT, FINALIZER)  : `normal`
 *   argument / receiver passing at call site c  (arg -> parm, recv -> this) : `op--c`
 *   return at call site c                        (ret -> dest)              : `cp--c`
 *   store b.f = y                                (y -> b)                   : `ob--f`
 *   load  x = b.f                                (b -> x)                   : `cb--f`
 *
 * Vertex ids are the [CiPag] vertex ids; field ids are [CiPag] field ids; call-site ids are dense over the call
 * statements of Spark's final CI call graph (one id per statement, shared by all its targets). Interprocedural
 * edges are recomputed from the call graph exactly like [CiPag] does, but per call site (CiPag merges equal edges
 * of different call sites, which is right for CI points-to but loses the parenthesis).
 */
class IdrExport private constructor(val edges: List<IdrEdge>, val callSites: Int, val pag: CiPag,
                                    /** call-site id -> call statement (for checks and reports) */
                                    val siteStmts: List<SootUnit>) {
    data class IdrEdge(val src: Int, val dst: Int, val label: String)

    fun count(prefix: String) = edges.count { it.label.startsWith(prefix) }

    /** Writes `digraph` text accepted by UCFS `DotParser` (and the cfl-idr CLI) and `<name>.map.tsv` (id -> node). */
    fun writeDot(f: File) {
        f.parentFile?.mkdirs()
        f.bufferedWriter().use { w ->
            w.write("digraph G {\n")
            for (e in edges) w.write("${e.src}->${e.dst}[label=\"${e.label}\"];\n")
            w.write("}\n")
        }
        File(f.path.removeSuffix(".dot") + ".map.tsv").bufferedWriter().use { w ->
            w.write("id\tkind\tnode\n")
            for ((i, n) in pag.nodes.withIndex()) w.write("$i\t${if (pag.graph.isAlloc[i]) "alloc" else "var"}\t${describe(n).replace('\t', ' ').replace('\n', ' ')}\n")
        }
    }

    companion object {
        fun build(pta: PTA, pag: CiPag): IdrExport {
            val out = LinkedHashSet<IdrEdge>()
            for (e in pag.graph.edges) {
                when (e.kind) {
                    EdgeKind.ALLOC -> out.add(IdrEdge(e.src, e.dst, "normal"))
                    EdgeKind.ASSIGN -> if (e.origin == EdgeOrigin.INTRA || e.origin == EdgeOrigin.ROOT || e.origin == EdgeOrigin.FINALIZER)
                        out.add(IdrEdge(e.src, e.dst, "normal"))
                    EdgeKind.STORE -> out.add(IdrEdge(e.src, e.dst, "ob--${e.field}")) // y -> b
                    EdgeKind.LOAD -> out.add(IdrEdge(e.src, e.dst, "cb--${e.field}"))  // b -> x
                }
            }
            val siteIds = LinkedHashMap<SootUnit, Int>()
            val qpag = pta.pag
            fun id(n: qilin.core.pag.Node?): Int = if (n == null) -1 else pag.idOf(n)
            for (e in pta.callGraph) {
                val s = e.srcStmt()
                val c = siteIds.getOrPut(s) { siteIds.size }
                val srcnf = qpag.getMethodPAG(e.src()).nodeFactory()
                val tgtmpag = qpag.getMethodPAG(e.tgt())
                val tgtnf = tgtmpag.nodeFactory()
                val tgt = tgtmpag.method
                val ie = s.invokeExpr
                for (i in 0 until ie.argCount) {
                    val arg = ie.getArg(i)
                    if (arg.type !is RefLikeType || arg is NullConstant) continue
                    if (tgt.getParameterType(i) !is RefLikeType) continue
                    val a = id(srcnf.getNode(arg)); val p = id(tgtnf.caseParm(i))
                    if (a >= 0 && p >= 0) out.add(IdrEdge(a, p, "op--$c"))
                }
                if (s is AssignStmt) {
                    val dest = s.leftOp
                    if (dest.type is RefLikeType && tgt.returnType is RefLikeType) {
                        val r = id(tgtnf.caseRet()); val d = id(srcnf.getNode(dest))
                        if (r >= 0 && d >= 0) out.add(IdrEdge(r, d, "cp--$c"))
                    }
                }
                if (ie is InstanceInvokeExpr) {
                    val r = id(srcnf.getNode(ie.base)); val t = id(tgtnf.caseThis())
                    if (r >= 0 && t >= 0) out.add(IdrEdge(r, t, "op--$c"))
                }
            }
            return IdrExport(out.toList(), siteIds.size, pag, siteIds.keys.toList())
        }
    }
}
