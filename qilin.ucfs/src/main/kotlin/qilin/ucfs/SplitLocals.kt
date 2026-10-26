package qilin.ucfs

import qilin.util.PTAUtils
import soot.Body
import soot.toolkits.scalar.LocalSplitter

/**
 * Kotlin study K4 (RQ3): the PAG gets one variable per DU-UD web of a local instead of one per Jimple local. Soot's ASM frontend
 * gives one local to unrelated values (operand-stack values of the same height, a dead named local reused for a call result,
 * the receiver and the result of a call), and a flow-insensitive analysis merges them inside the method (KD10, KD14, KD17).
 * Splitting by webs keeps every definition-use chain intact, so no flow is lost.
 */
object SplitLocals {
    var bodies = 0
        private set
    var failed = 0 // bodies the splitter rejected; they stay as Soot built them (printed in STATS)
        private set

    fun install() {
        PTAUtils.bodyHook = java.util.function.Consumer<Body> { b ->
            if (b.units.isEmpty()) return@Consumer // Qilin's synthetic FakeMain body is filled later
            try {
                LocalSplitter.v().transform(b)
                bodies++
            } catch (e: RuntimeException) {
                failed++
            }
        }
    }
}
