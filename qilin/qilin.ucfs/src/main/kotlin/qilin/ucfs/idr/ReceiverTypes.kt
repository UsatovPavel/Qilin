package qilin.ucfs.idr

import qilin.core.pag.AllocNode
import qilin.core.pag.LocalVarNode
import qilin.core.pag.MergedNewExpr
import qilin.core.pag.Node
import qilin.ucfs.graph.ImportedGraph
import java.io.File
import java.io.Writer
import java.nio.file.Files
import java.util.IdentityHashMap
import soot.ArrayType
import soot.Local
import soot.RefType
import soot.SootClass
import soot.SootMethod
import soot.Type
import soot.jimple.AnyNewExpr
import soot.jimple.CaughtExceptionRef
import soot.jimple.ClassConstant
import soot.jimple.IdentityStmt
import soot.jimple.StringConstant
import soot.jimple.ThisRef

/** Client-side interpretation of the final PAR intersection. Never constrain intermediate witnesses. */
internal object ReceiverTypes {
    data class Result(val rawPairs: Long, val pointsTo: Map<Int, Set<Int>>)

    fun collectAndDump(nodes: List<Node>, facts: ParFacts, target: File?): Result {
        if (target == null) return collect(nodes, facts, null)
        // An invalid PAR path can be discovered late. Do not truncate an existing
        // dump before validation or publish only the prefix of a failed traversal.
        val parent = target.absoluteFile.parentFile
        val temp = when {
            !target.exists() -> File.createTempFile(".par-", ".tsv", parent).toPath()
            parent != null && parent.canWrite() -> Files.createTempFile(parent.toPath(), ".par-", ".tsv")
            else -> Files.createTempFile(".par-", ".tsv")
        }
        try {
            val result = Files.newBufferedWriter(temp).use { collect(nodes, facts, it) }
            // Preserve links and permissions when a destination already exists.
            if (target.exists()) target.outputStream().use { Files.copy(temp, it) }
            else Files.move(temp, target.toPath())
            return result
        } finally {
            Files.deleteIfExists(temp)
        }
    }

    fun collect(nodes: List<Node>, facts: ParFacts, dump: Writer?): Result {
        val matcher = Matcher(nodes)
        val answer = HashMap<Int, MutableSet<Int>>()
        var rawPairs = 0L
        facts.forEach { id, obj ->
            rawPairs++
            dump?.write("$id\t$obj\n")
            if (matcher.accepts(id, obj)) answer.getOrPut(id) { HashSet() }.add(obj)
        }
        return Result(rawPairs, answer)
    }

    fun filter(pag: ImportedGraph, raw: Map<Int, Set<Int>>) = filterNodes(pag.nodes, raw)

    fun filterNodes(nodes: List<Node>, raw: Map<Int, Set<Int>>): Map<Int, Set<Int>> {
        val matcher = Matcher(nodes)
        val answer = HashMap<Int, Set<Int>>(raw.size)
        for ((id, objects) in raw) {
            if (matcher.bounds(id).isEmpty()) {
                answer[id] = objects
                continue
            }
            val kept = objects.filterTo(HashSet()) { obj -> matcher.accepts(id, obj) }
            if (kept.isNotEmpty()) answer[id] = kept
        }
        return answer
    }

    // Paths arrive by object, not by variable. Cache both ends for this scene only.
    // Null means unvisited. Empty bounds or unknown supertypes impose no restriction.
    private class Matcher(private val nodes: List<Node>) {
        private val locals = HashMap<SootMethod, Map<Local, Set<SootClass>>>()
        private val ancestors = IdentityHashMap<Type, Set<String>?>()
        private val receivers = arrayOfNulls<Set<SootClass>>(nodes.size)
        private val allocations = arrayOfNulls<Set<String>>(nodes.size)

        fun bounds(id: Int): Set<SootClass> {
            receivers[id]?.let { return it }
            val node = nodes[id] as? LocalVarNode
            val method = node?.method
            val bounds = when {
                method == null -> null
                node.isThis && !method.isStatic -> setOf(method.declaringClass)
                node.variable is Local -> locals.getOrPut(method) { identities(method) }[node.variable as Local]
                else -> null
            }
            val valid = bounds?.takeIf { it.all(::resolved) }.orEmpty()
            receivers[id] = valid
            return valid
        }

        fun accepts(id: Int, obj: Int): Boolean {
            val bounds = bounds(id)
            if (bounds.isEmpty()) return true
            val names = allocations[obj] ?: hierarchy(obj).also { allocations[obj] = it }
            return names.isEmpty() || bounds.any { it.name in names }
        }

        private fun hierarchy(obj: Int): Set<String> {
            val type = exactType(nodes[obj]) ?: return emptySet()
            if (type !in ancestors) ancestors[type] = supertypes(type)
            return ancestors[type].orEmpty()
        }
    }

    // Only the identity local itself is constrained. A later assignment anywhere in the
    // body makes this ID ambiguous, even if some uses see only the identity definition.
    private fun identities(method: SootMethod): Map<Local, Set<SootClass>> {
        if (!method.hasActiveBody()) return emptyMap()
        val body = method.activeBody
        val unique = HashMap<Local, IdentityStmt>()
        val seen = HashSet<Local>()
        for (stmt in body.units) for (box in stmt.defBoxes) {
            val local = box.value as? Local ?: continue
            if (!seen.add(local)) unique.remove(local)
            else if (stmt is IdentityStmt) unique[local] = stmt
        }
        val result = HashMap<Local, Set<SootClass>>()
        for ((local, stmt) in unique) {
            when (stmt.rightOp) {
                is ThisRef -> if (!method.isStatic) result[local] = setOf(method.declaringClass)
                is CaughtExceptionRef -> {
                    val traps = body.traps.filter { it.handlerUnit === stmt }
                    if (traps.isNotEmpty()) result[local] = traps.mapTo(HashSet()) { it.exception }
                }
            }
        }
        return result
    }

    // HeuristicAbstractor merges allocations by their exact type. A class literal
    // allocates java.lang.Class regardless of the class named in the literal.
    private fun exactType(node: Node): Type? {
        val obj = node as? AllocNode ?: return null
        return when (val expr = obj.newExpr) {
            is AnyNewExpr -> obj.type.takeIf { it == expr.type }
            is MergedNewExpr -> obj.type.takeIf { it is soot.RefLikeType && MergedNewExpr.v(it) === expr }
            is ClassConstant -> obj.type.takeIf { it == expr.type }
            is StringConstant -> obj.type.takeIf { it == expr.type }
            else -> null
        }
    }

    private fun resolved(c: SootClass) =
        c.isInScene && !c.isPhantom && c.resolvingLevel() >= SootClass.HIERARCHY &&
            c.type.hasSootClass() && c.type.sootClass === c

    // Use only canonical classes from the current Soot scene. A detached definition,
    // a duplicate name or an abstract allocation leaves the concrete hierarchy unknown.
    private fun supertypes(type: Type): Set<String>? {
        if (type is ArrayType) return setOf("java.lang.Object", "java.lang.Cloneable", "java.io.Serializable")
        if (type !is RefType || !type.hasSootClass()) return null
        val actual = type.sootClass
        if (!resolved(actual) || actual.isAbstract || actual.isInterface) return null
        val queue = ArrayDeque<SootClass>()
        queue.add(actual)
        val classes = HashMap<String, SootClass>()
        while (queue.isNotEmpty()) {
            val c = queue.removeFirst()
            if (!resolved(c)) return null
            val seen = classes.putIfAbsent(c.name, c)
            if (seen != null) {
                if (seen !== c) return null
                continue
            }
            queue.addAll(c.interfaces)
            if (c.hasSuperclass()) queue.add(c.superclass)
            else if (!c.isInterface && c.name != "java.lang.Object") return null
        }
        return classes.keys
    }
}
