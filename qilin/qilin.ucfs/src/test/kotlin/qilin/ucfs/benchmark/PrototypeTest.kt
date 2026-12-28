package qilin.ucfs.benchmark

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertSame
import qilin.core.pag.LocalVarNode
import qilin.ucfs.QilinSession

class PrototypeTest {
    @Test
    fun twoFactorySitesCreateFreshObjectsAndRunConstructors() {
        val root = File("..").canonicalFile
        val factory = "qilin.fixture.Factory"
        QilinSession.setUp(listOf(
            "-apppath", File(root, "qilin.ucfs/build/classes/java/test").path,
            "-mainclass", factory, "-se", "--prototypeallocations",
            "-jre=" + File(root, "artifact/benchmarks/JREs/jre1.6.0_45").path, "-clinit=ONFLY"
        ))
        val spark = QilinSession.runSpark(factory)
        val origins = mutableMapOf<Pair<String, String>, Any>()
        for (pta in listOf(spark, QilinSession.runPattern("s-2c"))) {
            val locals = pta.pag.contextVarNodeMap
            for (method in listOf("first", "second", "inspect")) {
                val results = locals.flatMap { (v, contexts) ->
                    if (v !is LocalVarNode || v.method.declaringClass.name != factory ||
                        v.method.name != method || !v.toString().contains("Parm RETURN")) emptyList()
                    else contexts.values.flatMap { cv -> pta.reachingObjects(cv).toCollection().map { it.base() } }
                }.toSet()
                if (method == "inspect") {
                    assertEquals(setOf("java.lang.Object"), results.map { it.type.toString() }.toSet())
                    assertTrue(results.all { it.method.name == "<init>" })
                } else {
                    assertEquals(setOf(factory + "$" + "Circle", factory + "$" + "Square"),
                        results.map { it.type.toString() }.toSet())
                    assertTrue(results.all { it.method.name == method })
                    assertEquals(2, results.size, method)
                    for (o in results) {
                        val key = method to o.type.toString()
                        if (pta === spark) origins[key] = o.newExpr
                        else assertSame(origins[key], o.newExpr)
                    }
                }
            }
        }
    }
}
