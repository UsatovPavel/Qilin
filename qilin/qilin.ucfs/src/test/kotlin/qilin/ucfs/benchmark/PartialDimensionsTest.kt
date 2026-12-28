package qilin.ucfs.benchmark

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import qilin.core.pag.LocalVarNode
import qilin.ucfs.QilinSession
import soot.jimple.NewMultiArrayExpr

class PartialDimensionsTest {
    @Test
    fun onlyExplicitSizesCreateArrayLevelsInBothAnalyses() {
        CutShortcutTest.setUp()
        val name = "qilin.ucfs.benchmark.csprogs.PartialDimensions"
        fun checkLevels(pta: qilin.core.PTA) {
            val main = pta.pag.method2ContextsMap.keys.single {
                it.method.name == "main" && it.method.declaringClass.name == name
            }
            val sites = main.nodeFactory().multiArrays()
            assertEquals(listOf(2, 3, 2), sites.map { (it.statement().rightOp as NewMultiArrayExpr).sizeCount })
            assertEquals(listOf(2, 3, 2), sites.map { it.levels().size })
            assertEquals(listOf("int[][][]", "int[][]"), sites.last().levels().map { it.type.toString() })
            val actual = pta.pag.contextVarNodeMap.entries.single { (v, _) ->
                v is LocalVarNode && v.method === main.method && v.variable.toString() == "actual"
            }
            val values = actual.value.values.flatMap { pta.reachingObjects(it).toCollection() }
            assertTrue(values.any { it.base().method?.name == "make" })
        }
        checkLevels(QilinSession.runSpark(name))
        checkLevels(QilinSession.runPattern("s-2c"))
    }
}
