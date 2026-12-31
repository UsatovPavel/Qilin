package qilin.ucfs.idr

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import qilin.core.pag.AllocNode
import qilin.ucfs.QilinSession
import qilin.ucfs.graph.ImportedGraph

class DirectArrayLogTest {
    @Test
    fun keepLoggedTypeAndSupplyMissingTypeAtSameCall() {
        val main = "qilin.ucfs.benchmark.csprogs.DirectArray"
        val jre = File("../artifact/benchmarks/JREs/jre1.6.0_45").canonicalPath
        val log = File.createTempFile("typed-array", ".log")
        try {
            log.writeText("Array.newInstance;java.lang.String[][];java.util.AbstractCollection.toArray;;;\n")
            QilinSession.setUp(listOf("-apppath", System.getProperty("csprogs.dir"), "-mainclass", main,
                "-se", "-jre=$jre", "-clinit=ONFLY", "-precisearray", "-reflog", log.path))
            val graph = ImportedGraph.build(QilinSession.runSpark())
            val types = graph.nodes.filterIsInstance<AllocNode>().filter {
                it.method?.signature == "<java.util.AbstractCollection: java.lang.Object[] toArray(java.lang.Object[])>"
            }.map { it.type.toString() }
            assertEquals(1, types.count { it == "java.lang.String[][]" })
            assertEquals(1, types.count { it == "java.lang.Object[]" })
        } finally {
            log.delete()
        }
    }
}
