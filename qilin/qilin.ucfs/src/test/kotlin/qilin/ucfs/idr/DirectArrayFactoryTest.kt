package qilin.ucfs.idr

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue
import qilin.ucfs.QilinSession
import qilin.ucfs.graph.ImportedGraph
import soot.Scene

class DirectArrayFactoryTest {
    @Test
    fun directFactoryReturnsTheArgumentArrayClassAndExportsTheNewSite() {
        val main = "qilin.ucfs.benchmark.csprogs.DirectArray"
        val jre = File("../artifact/benchmarks/JREs/jre1.6.0_45").canonicalPath
        QilinSession.setUp(listOf("-apppath", System.getProperty("csprogs.dir"), "-mainclass", main,
            "-se", "-jre=$jre", "-clinit=ONFLY", "-precisearray"))
        val spark = QilinSession.runSpark()
        val graph = ImportedGraph.build(spark)
        val vf = IdrExport.build(spark, graph)
        val client = Scene.v().getSootClass(main)
        fun objects(name: String, index: Int) = spark.reachingObjects(
            client.getMethodByName(name).activeBody.getParameterLocal(index)
        ).toCollection().map { it.base() }.toSet()
        val factory = "<java.util.AbstractCollection: java.lang.Object[] toArray(java.lang.Object[])>"
        for ((name, type) in listOf("observe" to "java.lang.String[][]", "observeObjects" to "java.lang.Object[]")) {
            val input = objects(name, 0)
            val result = objects(name, 1)
            assertTrue(input.isNotEmpty() && result.containsAll(input))
            val fresh = (result - input).filter { it.type.toString() == type && it.method?.signature == factory }
            assertTrue(fresh.isNotEmpty(), "Missing direct allocation of $type")
            for (heap in fresh) {
                val id = graph.idOf(heap)
                assertTrue(id >= 0 && vf.edges.any { it.src == id && it.label == "normal" })
            }
        }
        val original = objects("observe", 3)
        assertTrue(original.isNotEmpty() && objects("observe", 2).containsAll(original))
    }
}
