package qilin.ucfs.idr

import qilin.core.pag.AllocNode
import qilin.core.pag.LocalVarNode
import qilin.core.pag.MergedNewExpr
import qilin.core.pag.Node
import qilin.ucfs.graph.ImportedGraph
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

internal class CheckedParRows(capacity: Int) : HashMap<Int, Set<Int>>(capacity) {
    val unchanged = HashSet<Int>()
}

/** Client-side interpretation of the final PAR intersection. Never constrain intermediate witnesses. */
internal object ReceiverTypes {
    fun filter(pag: ImportedGraph, raw: Map<Int, Set<Int>>) = filterNodes(pag.nodes, raw)

    fun filterNodes(nodes: List<Node>, raw: Map<Int, Set<Int>>): Map<Int, Set<Int>> {
        val locals = HashMap<SootMethod, Map<Local, Set<SootClass>>>()
        val ancestors = IdentityHashMap<Type, Set<String>?>()
        val answer = CheckedParRows(raw.size)
        for ((id, objects) in raw) {
            val node = nodes[id] as? LocalVarNode
            val method = node?.method
            val bounds = when {
                method == null -> null
                node.isThis && !method.isStatic -> setOf(method.declaringClass)
                node.variable is Local -> locals.getOrPut(method) { identities(method) }[node.variable as Local]
                else -> null
            }
            if (bounds.isNullOrEmpty() || bounds.any { !resolved(it) }) {
                answer[id] = objects
                answer.unchanged.add(id)
                continue
            }
            val kept = objects.filterTo(HashSet()) { obj ->
                val type = exactType(nodes[obj]) ?: return@filterTo true
                if (type !in ancestors) ancestors[type] = supertypes(type)
                val names = ancestors[type] ?: return@filterTo true
                bounds.any { it.name in names }
            }
            if (kept.isNotEmpty()) answer[id] = kept
            // Filtering only removes objects. The final row is unchanged iff its size is unchanged.
            if (kept.size == objects.size) answer.unchanged.add(id)
        }
        return answer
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
