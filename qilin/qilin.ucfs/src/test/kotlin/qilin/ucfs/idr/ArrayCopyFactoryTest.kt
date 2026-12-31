package qilin.ucfs.idr

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue
import qilin.core.pag.AllocNode
import qilin.ucfs.QilinSession
import qilin.ucfs.graph.ImportedGraph
import soot.Scene

class ArrayCopyFactoryTest {
    @Test
    fun typedArrayAndCopiedElementReachCallerAndExport() {
        val main = "qilin.ucfs.benchmark.csprogs.TypedCopy"
        val jre = File("../artifact/benchmarks/JREs/jre1.6.0_45").canonicalPath
        QilinSession.setUp(listOf("-apppath", System.getProperty("csprogs.dir"), "-mainclass", main,
            "-se", "-jre=$jre", "-clinit=ONFLY", "-precisearray"))
        val spark = QilinSession.runSpark()
        val body = Scene.v().getSootClass(main).getMethodByName("observe").activeBody
        fun objects(index: Int) = spark.reachingObjects(body.getParameterLocal(index)).toCollection()
            .map { it.base() }.toSet()
        val input = objects(0)
        val result = objects(1)
        val original = objects(3)
        assertTrue(input.isNotEmpty() && result.containsAll(input))
        val copies = (result - input).filter {
            it.type.toString() == "$main\$Item[]" && it.method?.declaringClass?.name == "java.util.Arrays"
        }
        assertTrue(copies.isNotEmpty())
        assertTrue(original.isNotEmpty() && objects(2).containsAll(original))

        val graph = ImportedGraph.build(spark)
        val vf = IdrExport.build(spark, graph)
        for (copy: AllocNode in copies) {
            val id = graph.idOf(copy)
            assertTrue(id >= 0 && vf.edges.any { it.src == id && it.label == "normal" })
        }
    }
}
