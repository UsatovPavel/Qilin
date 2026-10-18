package qilin.ucfs

import org.junit.BeforeClass
import org.junit.Test
import qilin.core.pag.AllocNode
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** M7 D7.2: pairs read from a cfl-idr output reach Qilin's `reachingObjects` through the encoding and the import. */
class IdrImportTest {
    companion object {
        @JvmStatic
        @BeforeClass
        fun setUp() = CorePagTest.setUp()
    }

    @Test
    fun parsedPairsAreImportedAsPointsToSets() {
        val pta = QilinSession.runSpark(CorePagTest.FS1)
        val pag = CiPag.build(pta)
        for (enc in IdrExport.Encoding.values()) {
            val idr = IdrExport.build(pta, pag, enc)
            // a synthetic cfl-idr output: every Spark fact (o, x), written as the pair of this encoding
            val spark = SparkCompare.sparkSets(pta, pag)
            val n = pag.nodes.size
            val src = HashMap<Int, Int>(); val sink = HashMap<Int, Int>()
            val f = File.createTempFile("idr", ".dot"); idr.writeDot(f)
            val map = File(f.path.removeSuffix(".dot") + ".map.tsv")
            IdrRun.checkMap(idr, map)
            for (l in map.readLines().drop(1)) {
                val (i, k, b) = l.split("\t", limit = 3)
                if (k == "src") src[b.toInt()] = i.toInt()
                if (k == "sink") sink[b.toInt()] = i.toInt()
            }
            val pairs = spark.flatMap { (x, os) -> os.map { o -> if (enc == IdrExport.Encoding.VF) o to x else src.getValue(o) to sink.getValue(x) } }
            val text = "Under approximation paths: ${pairs.size}\n\nOver approximation paths (parity): 0\n\n" +
                "Under approximation path list:\n" + pairs.joinToString("") { "\t${it.first} ${it.second}\n" }
            val parsed = IdrRun.parse(text)
            assertEquals(pairs.toSet(), parsed.under)
            val pts = IdrRun.pointsTo(idr, parsed.under)
            assertEquals(spark.filterValues { it.isNotEmpty() }, pts, "$enc: encoding maps the pairs back")
            PtsImport.inject(pta, pag, pts)
            var checked = 0
            for ((x, os) in pts) {
                val got = pta.reachingObjects(pag.nodes[x]).toCIPointsToSet().toCollection().map { pag.idOf(it as AllocNode) }.toSet()
                assertEquals(os, got, "$enc: reachingObjects after import"); checked++
            }
            assertTrue(checked > 0)
        }
    }
}
