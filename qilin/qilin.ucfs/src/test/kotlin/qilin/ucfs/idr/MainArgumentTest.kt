package qilin.ucfs.idr

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertNotSame
import kotlin.test.assertTrue
import kotlin.test.assertSame
import qilin.core.PTAScene
import qilin.ucfs.QilinSession
import qilin.ucfs.benchmark.CorePagTest
import soot.Scene
import soot.jimple.ArrayRef
import soot.jimple.AssignStmt
import soot.jimple.IntConstant
import soot.jimple.Jimple
import soot.jimple.NewArrayExpr

class MainArgumentTest {
    @Test
    fun matchTheArgumentOfTheSameEntryAcrossAnalyses() {
        CorePagTest.setUp()
        fun argument() = PTAScene.v().fakeMainMethod.activeBody.units
            .filterIsInstance<AssignStmt>().map { it.rightOp }.filterIsInstance<NewArrayExpr>().single()
        val spark = assertNotNull(MainArgument.capture(QilinSession.runSpark(CorePagTest.FS1)))
        val first = argument()
        val oracle = assertNotNull(MainArgument.capture(QilinSession.runPattern("s-2c")))
        val second = argument()
        assertNotSame(first, second)
        assertSame(first, spark.expression)
        assertSame(second, oracle.expression)
        assertTrue(oracle.sameOrigin(spark))
    }

    @Test
    fun rejectOtherEntriesAndChangedSyntheticArguments() {
        CorePagTest.setUp()
        val first = assertNotNull(MainArgument.capture(QilinSession.runSpark(CorePagTest.FS1)))
        val pta = QilinSession.runSpark("qilin.microben.core.array.MultiArraySimple")
        val second = assertNotNull(MainArgument.capture(pta))
        assertFalse(first.sameOrigin(second))
        val units = PTAScene.v().fakeMainMethod.activeBody.units
        val call = units.last.clone() as soot.Unit
        units.add(call)
        assertNull(MainArgument.capture(pta))
        units.remove(call)
        val store = units.filterIsInstance<AssignStmt>().map { it.leftOp }.filterIsInstance<ArrayRef>().single()
        val index = store.index
        try {
            store.index = IntConstant.v(1)
            assertNull(MainArgument.capture(pta))
        } finally {
            store.index = index
        }
        assertNotNull(MainArgument.capture(pta))
    }

    @Test
    fun matchReorderedInitializersButRequireTheSameEntrySet() {
        CorePagTest.setUp()
        val pta = QilinSession.runSpark(CorePagTest.FS1)
        val units = PTAScene.v().fakeMainMethod.activeBody.units
        val calls = Scene.v().classes.filter { it.resolvingLevel() >= soot.SootClass.SIGNATURES }.flatMap { it.methods }.filter { it.isStaticInitializer }.take(2)
            .map { Jimple.v().newInvokeStmt(Jimple.v().newStaticInvokeExpr(it.makeRef())) }
        val (a, b) = calls
        val original = assertNotNull(MainArgument.capture(pta))
        try {
            units.addFirst(a)
            units.addFirst(b)
            val both = assertNotNull(MainArgument.capture(pta))
            assertFalse(both.sameOrigin(original))
            units.remove(a)
            units.addFirst(a)
            assertTrue(both.sameOrigin(assertNotNull(MainArgument.capture(pta))))
        } finally {
            units.remove(a)
            units.remove(b)
        }
    }
}
