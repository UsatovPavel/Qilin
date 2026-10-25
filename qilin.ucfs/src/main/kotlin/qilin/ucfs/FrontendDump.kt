package qilin.ucfs

import qilin.core.PTA
import qilin.core.pag.AllocNode
import qilin.util.PTAUtils
import soot.Local
import soot.SootMethod
import soot.jimple.AssignStmt
import soot.jimple.StaticInvokeExpr
import soot.jimple.Stmt
import soot.jimple.StringConstant
import soot.tagkit.SourceFileTag
import java.io.File

/**
 * Frontend dump for the Kotlin study (K1): what Qilin's frontend made of a program, in the format of the dynamic agent.
 *  - methods.txt: reachable methods (Soot signatures);
 *  - edges.tsv: caller \t callee of the final call graph (one line per distinct pair);
 *  - probes.tsv: name \t allocation site for every object in the points-to set of x at `kcheck.Check.key(name, x)`.
 * An allocation site is `<source file>:<line>:<type>` of the `new` statement (the agent writes the same key), or
 * `const:<type>` for allocation nodes without a statement (string and class constants, Qilin's merged heap objects).
 */
object FrontendDump {
    const val PROBE = "<kcheck.Check: void key(java.lang.String,java.lang.Object)>"

    fun write(pta: PTA, dir: File) {
        dir.mkdirs()
        val reachable = pta.nakedReachableMethods.toList()
        File(dir, "methods.txt").writeText(reachable.map { it.signature }.sorted().joinToString("\n", postfix = "\n"))
        val edges = LinkedHashSet<String>()
        for (e in pta.callGraph) edges.add(e.src().signature + "\t" + e.tgt().signature)
        File(dir, "edges.tsv").writeText(edges.sorted().joinToString("\n", postfix = "\n"))
        val sites = SiteNames()
        val probes = LinkedHashSet<String>()
        for (m in reachable) {
            if (!m.isConcrete) continue
            for (u in PTAUtils.getMethodBody(m).units) {
                val st = u as Stmt
                if (!st.containsInvokeExpr()) continue
                val ie = st.invokeExpr as? StaticInvokeExpr ?: continue
                if (ie.methodRef.signature != PROBE) continue
                val name = (ie.getArg(0) as? StringConstant)?.value ?: continue
                val x = ie.getArg(1) as? Local ?: continue
                for (o in pta.reachingObjects(x).toCIPointsToSet().toCollection()) probes.add(name + "\t" + sites.of(o))
            }
        }
        File(dir, "probes.tsv").writeText(probes.sorted().joinToString("\n", postfix = "\n"))
    }

    /** `<source file>:<line>:<type>` of an allocation node (cached per method). */
    class SiteNames {
        private val lines = HashMap<SootMethod, Map<Any, Int>>()

        fun of(o: AllocNode): String {
            val m: SootMethod = o.method ?: return "const:" + o.type
            val byNew = lines.getOrPut(m) {
                val res = HashMap<Any, Int>()
                if (m.isConcrete) for (u in PTAUtils.getMethodBody(m).units) {
                    val st = u as? AssignStmt ?: continue
                    res[st.rightOp] = st.javaSourceStartLineNumber
                }
                res
            }
            val line = byNew[o.newExpr] ?: return "const:" + o.type
            val file = (m.declaringClass.getTag("SourceFileTag") as? SourceFileTag)?.sourceFile ?: "?"
            return "$file:$line:${o.type}"
        }
    }
}
