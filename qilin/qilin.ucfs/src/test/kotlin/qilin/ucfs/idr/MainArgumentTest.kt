package qilin.ucfs.idr

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.assertNotSame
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
import soot.jimple.NewExpr

class MainArgumentTest {
    @Test
    fun matchTheArgumentOfTheSameEntryAcrossAnalyses() {
        CorePagTest.setUp()
        fun argument() = PTAScene.v().fakeMainMethod.activeBody.units
            .filterIsInstance<AssignStmt>().map { it.rightOp }.filterIsInstance<NewArrayExpr>().single()
        fun element() = PTAScene.v().fakeMainMethod.activeBody.units
            .filterIsInstance<AssignStmt>().map { it.rightOp }.filterIsInstance<NewExpr>().single()
        val spark = MultiArrayOrigins(QilinSession.runSpark(CorePagTest.FS1))
        val first = argument()
        val firstString = element()
        val oracle = MultiArrayOrigins(QilinSession.runPattern("s-2c"))
        val second = argument()
        val secondString = element()
        assertNotSame(firstString, secondString)
        assertFalse(secondString in oracle.match(spark))
        assertSame(firstString, oracle.matchAllocations(spark)[secondString])
        assertSame(secondString, spark.matchAllocations(oracle)[firstString])
        assertNotSame(first, second)
        assertFalse(second in oracle.match(spark))
        assertSame(first, oracle.matchAllocations(spark)[second])
        assertSame(second, spark.matchAllocations(oracle)[first])
    }

    @Test
    fun doNotTreatAMahjongRepresentativeAsAUniqueString() {
        CorePagTest.setUp()
        val spark = MultiArrayOrigins(QilinSession.runSpark(CorePagTest.FS1))
        val oracle = MultiArrayOrigins(QilinSession.runPattern("M-2c"))
        val definitions = PTAScene.v().fakeMainMethod.activeBody.units
            .filterIsInstance<AssignStmt>().map { it.rightOp }
        val mapped = oracle.matchAllocations(spark)
        assertTrue(definitions.filterIsInstance<NewArrayExpr>().single() in mapped)
        assertFalse(definitions.filterIsInstance<NewExpr>().single() in mapped)
    }

    @Test
    fun rejectOtherEntriesAndChangedSyntheticArguments() {
        CorePagTest.setUp()
        val first = MultiArrayOrigins(QilinSession.runSpark(CorePagTest.FS1))
        val pta = QilinSession.runSpark("qilin.microben.core.array.MultiArraySimple")
        val second = MultiArrayOrigins(pta)
        assertTrue(first.matchAllocations(second).isEmpty())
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
    fun doNotGuessTheStringWhenTheWriteOrAllocationIsAmbiguous() {
        CorePagTest.setUp()
        val pta = QilinSession.runSpark(CorePagTest.FS1)
        val units = PTAScene.v().fakeMainMethod.activeBody.units
        val assignments = units.filterIsInstance<AssignStmt>()
        val store = assignments.single { it.leftOp is ArrayRef }
        val origin = assignments.single { it.rightOp is NewExpr }
        for (extra in listOf(store, origin)) {
            val duplicate = extra.clone() as soot.Unit
            units.insertAfter(duplicate, extra)
            try {
                assertNull(MainArgument.capture(pta))
            } finally {
                units.remove(duplicate)
            }
        }
        val value = store.rightOp
        try {
            store.rightOp = Jimple.v().newLocal("unknown", value.type)
            assertNull(MainArgument.capture(pta))
        } finally {
            store.rightOp = value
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
