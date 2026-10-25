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
 *  - probes.tsv: name \t allocation site for every object in the points-to set of x at `kcheck.Check.key(name, x)`;
 *  - asserts.tsv: mayAlias|notAlias \t method:line \t true|false for Qilin's microbenchmark assertions
 *    (`qilin.microben.utils.Assert`, as Qilin's own AssertionsParser), evaluated on the current points-to sets;
 *  - vars.tsv: method \t local \t number of objects, for every reference-typed local of the reachable application methods (K3, M3);
 *  - vars-m4.tsv: method \t local \t 1 if the method is a Kotlin-synthetic one, else 0 \t number of its objects allocated in
 *    Kotlin-synthetic methods (M4 rule of the Kotlin study, [KotlinSynthetic]);
 *  - jimple.txt: bodies of the reachable application methods.
 * An allocation site is `<source file>:<line>:<type>` of the `new` statement (the agent writes the same key), or
 * `const:<type>` for allocation nodes without a statement (string and class constants, Qilin's merged heap objects).
 */
object FrontendDump {
    const val PROBE = "<kcheck.Check: void key(java.lang.String,java.lang.Object)>"
    const val MAY = "<qilin.microben.utils.Assert: void mayAlias(java.lang.Object,java.lang.Object)>"
    const val NOT = "<qilin.microben.utils.Assert: void notAlias(java.lang.Object,java.lang.Object)>"

    /** Class name prefixes taken as application although they look like a library (`--app=`, e.g. `kotlinx.coroutines.guide.`). */
    var extraApp: List<String> = emptyList()

    fun write(pta: PTA, dir: File) {
        dir.mkdirs()
        val reachable = pta.nakedReachableMethods.toList()
        File(dir, "methods.txt").writeText(reachable.map { it.signature }.sorted().joinToString("\n", postfix = "\n"))
        val edges = LinkedHashSet<String>()
        for (e in pta.callGraph) edges.add(e.src().signature + "\t" + e.tgt().signature)
        File(dir, "edges.tsv").writeText(edges.sorted().joinToString("\n", postfix = "\n"))
        val sites = SiteNames()
        val probes = LinkedHashSet<String>()
        val asserts = ArrayList<String>()
        fun objs(v: soot.Value): Set<AllocNode> =
            if (v is Local) pta.reachingObjects(v).toCIPointsToSet().toCollection().toSet() else emptySet()
        for (m in reachable) {
            if (!m.isConcrete) continue
            for (u in PTAUtils.getMethodBody(m).units) {
                val st = u as Stmt
                if (!st.containsInvokeExpr()) continue
                val ie = st.invokeExpr as? StaticInvokeExpr ?: continue
                val sig = ie.methodRef.signature
                if (sig == MAY || sig == NOT) {
                    val inter = objs(ie.getArg(0)).intersect(objs(ie.getArg(1))).isNotEmpty()
                    val holds = if (sig == MAY) inter else !inter
                    asserts.add((if (sig == MAY) "mayAlias" else "notAlias") + "\t" + m.signature + ":" + st.javaSourceStartLineNumber + "\t" + holds)
                    continue
                }
                if (sig != PROBE) continue
                val name = (ie.getArg(0) as? StringConstant)?.value ?: continue
                val x = ie.getArg(1) as? Local ?: continue
                for (o in pta.reachingObjects(x).toCIPointsToSet().toCollection()) probes.add(name + "\t" + sites.of(o))
            }
        }
        File(dir, "probes.tsv").writeText(probes.sorted().joinToString("\n", postfix = "\n"))
        File(dir, "asserts.tsv").writeText(asserts.sorted().joinToString("\n", postfix = "\n"))
        // Jimple of the reachable application methods (not JRE, not kotlin/kotlinx), for explaining losses
        val app = reachable.filter { isApp(it) }.sortedBy { it.signature }
        File(dir, "jimple.txt").bufferedWriter().use { w ->
            for (m in app) w.write(m.signature + "\n" + PTAUtils.getMethodBody(m).toString() + "\n")
        }
        File(dir, "vars.tsv").bufferedWriter().use { w ->
            File(dir, "vars-m4.tsv").bufferedWriter().use { w4 ->
                for (m in app) {
                    val synth = if (KotlinSynthetic.of(m)) 1 else 0
                    for (l in PTAUtils.getMethodBody(m).locals) {
                        if (l.type !is soot.RefLikeType) continue
                        val objs = pta.reachingObjects(l).toCIPointsToSet().toCollection()
                        w.write(m.signature + "\t" + l.name + "\t" + objs.size + "\n")
                        w4.write(m.signature + "\t" + l.name + "\t" + synth + "\t" + objs.count { o -> o.method?.let { KotlinSynthetic.of(it) } == true } + "\n")
                    }
                }
            }
        }
    }

    private fun isApp(m: SootMethod): Boolean {
        val c = m.declaringClass.name
        if (m.isConcrete && extraApp.any { c.startsWith(it) }) return true
        return m.isConcrete && !c.startsWith("java.") && !c.startsWith("javax.") && !c.startsWith("sun.") && !c.startsWith("jdk.")
            && !c.startsWith("kotlin.") && !c.startsWith("kotlinx.") && !c.startsWith("kcheck.") && c != "FakeMain"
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

/**
 * M4 rule of the Kotlin study (PLAN.md, "Правило приписывания M4", frozen in `frozen/K3`): a method is Kotlin-synthetic if its name
 * is one of kotlinc's generated ones or its class is a generated class (by superclass or by name suffix).
 */
object KotlinSynthetic {
    private val SUPER = setOf(
        "kotlin.jvm.internal.Lambda", "kotlin.coroutines.jvm.internal.ContinuationImpl", "kotlin.coroutines.jvm.internal.SuspendLambda",
        "kotlin.coroutines.jvm.internal.RestrictedSuspendLambda", "kotlin.jvm.internal.FunctionReference",
        "kotlin.jvm.internal.PropertyReference", "kotlin.jvm.internal.CallableReference",
    )

    fun of(m: SootMethod): Boolean {
        val n = m.name
        if ("\$lambda" in n || n.endsWith("\$default") || n.startsWith("access\$") || n == "invokeSuspend" || n.endsWith("-impl")
            || n.endsWith("\$delegate")) return true
        val c = m.declaringClass
        if (c.name.endsWith("\$DefaultImpls") || c.name.endsWith("\$WhenMappings") || c.name.endsWith("\$Companion")) return true
        var k: soot.SootClass? = c
        while (k != null && k.hasSuperclass()) { k = k.superclass; if (k.name in SUPER) return true }
        return false
    }
}
