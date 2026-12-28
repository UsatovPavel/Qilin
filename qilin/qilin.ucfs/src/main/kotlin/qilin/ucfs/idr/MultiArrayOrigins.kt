package qilin.ucfs.idr

import java.util.IdentityHashMap
import qilin.core.PTA
import soot.SootMethod
import soot.jimple.AssignStmt

/**
 * Spark and the oracle share Soot instructions, but create fresh synthetic allocation
 * expressions per dimension. Match only unchanged instructions with an identical expansion.
 */
internal class MultiArrayOrigins(pta: PTA) {
    private data class Site(
        val method: SootMethod,
        val index: Int,
        val body: List<String>,
        val types: List<String>,
        val expressions: List<Any>,
    )

    private val sites = IdentityHashMap<AssignStmt, Site?>()
    private val main = MainArgument.capture(pta)

    init {
        for (mpag in pta.pag.method2ContextsMap.keys) {
            val arrays = mpag.nodeFactory().multiArrays()
            if (arrays.isEmpty()) continue
            val units = mpag.body.units.toList()
            val body = units.map { it.toString() }
            for (site in arrays) {
                val statement = site.statement()
                val levels = site.levels()
                val index = units.indexOfFirst { it === statement }
                sites[statement] = if (index < 0 || sites.containsKey(statement)) null else Site(
                    mpag.method, index, body,
                    levels.map { it.type.toString() }, levels.map { it.newExpr }
                )
            }
        }
    }

    fun unmatched(mapped: Map<Any, Any>): List<String> = buildList {
        for (site in sites.values.filterNotNull()) {
            for ((dimension, expr) in site.expressions.withIndex()) {
                if (expr !in mapped) add("method=${site.method} unit=${site.index} dimension=$dimension type=${site.types[dimension]}")
            }
        }
    }

    fun matchAllocations(other: MultiArrayOrigins): Map<Any, Any> {
        val result = matchLevels(other)
        if (main != null && other.main != null && main.sameOrigin(other.main)) {
            result[main.expression] = other.main.expression
            val source = main.initialString
            val target = other.main.initialString
            if (source != null && target != null) result[source] = target
        }
        return result
    }

    fun match(other: MultiArrayOrigins): Map<Any, Any> = matchLevels(other)

    private fun matchLevels(other: MultiArrayOrigins): MutableMap<Any, Any> {
        val result = IdentityHashMap<Any, Any>()
        for ((statement, a) in sites) {
            if (a == null) continue
            val b = other.sites[statement] ?: continue
            if (a.method !== b.method || a.index != b.index || a.body != b.body || a.types != b.types) continue
            for (i in a.expressions.indices) result[a.expressions[i]] = b.expressions[i]
        }
        return result
    }
}
