package qilin.ucfs.benchmark

import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import qilin.CoreConfig
import qilin.core.PTA
import qilin.stat.SimplifiedEvaluator
import qilin.ucfs.QilinSession
import qilin.ucfs.results.PointsToSetsImport

class SelectedMetricsTest {
    companion object {
        private const val ALIAS = "#globalAlias_incstst:"

        @JvmStatic
        @BeforeClass
        fun setUp() = CorePagTest.setUp()
    }

    @get:Rule val folder = TemporaryFolder()

    private fun report(pta: PTA, requested: Collection<String>? = null): List<String> {
        val evaluator = SimplifiedEvaluator(pta)
        evaluator.begin()
        if (requested == null) evaluator.end() else evaluator.endForMetrics(requested)
        return evaluator.toString().lines().map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("Time (sec):") }
    }

    @Test
    fun selectedMetricsMatchFullReportAndExplicitAliasRequestsStillWork() {
        val pta = QilinSession.runSpark(CorePagTest.FS1)
        val keys = PointsToSetsImport.METRICS
        val selected = report(pta, keys)
        assertFalse(selected.any { it.startsWith(ALIAS) })
        val full = report(pta)
        assertTrue(full.single { it.startsWith(ALIAS) }.substringAfter(ALIAS).trim().toInt() >= 0)
        assertEquals(full.filterNot { it.startsWith(ALIAS) }, selected)
        assertEquals(full, report(pta, keys + ALIAS))
        assertEquals(keys.associateWith { key ->
            full.single { it.startsWith(key) }.substringAfter(key).trim()
        }, PointsToSetsImport.qilinMetrics(pta))
        assertEquals(full, report(pta))
    }

    @Test
    fun writingStatisticsKeepsAliasesEvenWhenClientOnlyReadsFiveMetrics() {
        val pta = QilinSession.runSpark(CorePagTest.FS1)
        val output = CoreConfig.v().outConfig
        val oldDir = output.outDir
        val oldStats = output.dumpStats
        val oldSimple = output.dumpSimpleStats
        try {
            for (simple in listOf(false, true)) {
                val dir = folder.newFolder()
                output.outDir = dir.absolutePath
                output.dumpStats = !simple
                output.dumpSimpleStats = simple
                assertEquals(5, PointsToSetsImport.qilinMetrics(pta).size)
                val file = dir.walkTopDown().single { it.name == "Statistics.txt" }
                assertTrue(file.readText().contains(ALIAS))
            }
        } finally {
            output.outDir = oldDir
            output.dumpStats = oldStats
            output.dumpSimpleStats = oldSimple
        }
    }
}
