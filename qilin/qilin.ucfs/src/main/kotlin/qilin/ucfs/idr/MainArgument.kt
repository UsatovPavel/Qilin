package qilin.ucfs.idr

import qilin.CoreConfig
import qilin.core.PTA
import qilin.core.PTAScene
import qilin.parm.heapabst.AllocSiteAbstractor
import qilin.parm.heapabst.HeuristicAbstractor
import soot.Local
import soot.Scene
import soot.SootMethod
import soot.jimple.ArrayRef
import soot.jimple.AssignStmt
import soot.jimple.IntConstant
import soot.jimple.InvokeStmt
import soot.jimple.NewArrayExpr
import soot.jimple.NewExpr
import soot.jimple.StaticInvokeExpr

/** FakeMain is regenerated on reset. User methods keep their identity in this Soot scene. */
internal class MainArgument private constructor(
    private val entry: SootMethod,
    private val initializers: Map<Pair<Int, SootMethod>, Int>,
    private val mode: CoreConfig.ClinitMode,
    val expression: NewArrayExpr,
    val initialString: NewExpr?,
) {
    fun sameOrigin(other: MainArgument): Boolean =
        entry === other.entry && mode == other.mode && initializers == other.initializers

    companion object {
        /** Accept just FakeMainFactory's single-entry sequence, allowing reordered class initializers. */
        fun capture(pta: PTA): MainArgument? {
            val config = CoreConfig.v().ptaConfig
            if (!config.singleentry) return null
            val fake = PTAScene.v().fakeMainMethod
            val body = pta.pag.method2ContextsMap.keys.singleOrNull { it.method === fake }?.body ?: return null
            if (body.traps.isNotEmpty()) return null
            val initializers = mutableListOf<Pair<Int, SootMethod>>()
            var position = 0
            val units = body.units.filterNot { unit ->
                val invoke = (unit as? InvokeStmt)?.invokeExpr as? StaticInvokeExpr
                if (invoke == null || invoke.methodRef.name != "<clinit>") {
                    position++
                    return@filterNot false
                }
                val method = Scene.v().grabMethod(invoke.methodRef.signature) ?: return null
                if (!method.isStaticInitializer || invoke.argCount != 0 ||
                    method.declaringClass !== invoke.methodRef.declaringClass) return null
                initializers.add(position to method)
                true
            }
            if (units.size != 4) return null
            val string = units[0] as? AssignStmt ?: return null
            val array = units[1] as? AssignStmt ?: return null
            val write = units[2] as? AssignStmt ?: return null
            val call = (units[3] as? InvokeStmt)?.invokeExpr as? StaticInvokeExpr ?: return null
            val element = string.rightOp as? NewExpr ?: return null
            val expression = array.rightOp as? NewArrayExpr ?: return null
            val slot = write.leftOp as? ArrayRef ?: return null
            if (element.type.toString() != "java.lang.String" || expression.type.toString() != "java.lang.String[]" ||
                (expression.size as? IntConstant)?.value != 1 || (slot.index as? IntConstant)?.value != 0 ||
                string.leftOp !is Local || array.leftOp !is Local || string.leftOp === array.leftOp ||
                write.rightOp !== string.leftOp || slot.base !== array.leftOp ||
                call.argCount != 1 || call.getArg(0) !== array.leftOp) return null
            val entry = Scene.v().grabMethod(call.methodRef.signature) ?: return null
            if (!entry.isStatic || !entry.isConcrete || entry.subSignature != "void main(java.lang.String[])" ||
                entry.declaringClass !== call.methodRef.declaringClass || !entry.declaringClass.isApplicationClass) return null
            val node = pta.pag.findAllocNode(expression) ?: return null
            if (node.method !== fake || node.newExpr !== expression) return null
            // Mahjong may reuse the expression as a representative for other strings.
            // Keep the array correspondence even when the element is ambiguous.
            val initialString = when (pta.heapAbstractor().javaClass) {
                AllocSiteAbstractor::class.java, HeuristicAbstractor::class.java -> {
                    val allocation = pta.pag.findAllocNode(element)
                    element.takeIf {
                        allocation != null && allocation.method === fake &&
                            allocation.newExpr === it && allocation.type == it.type
                    }
                }
                else -> null
            }
            return MainArgument(
                entry, initializers.groupingBy { it }.eachCount(), config.clinitMode, expression, initialString
            )
        }
    }
}
