package qilin.ucfs.idr

import java.io.StringWriter
import java.nio.file.Files
import org.junit.Test
import qilin.core.PointsToAnalysis
import qilin.core.pag.AllocNode
import qilin.core.pag.LocalVarNode
import qilin.core.pag.MergedNewExpr
import qilin.core.pag.Parm
import soot.Local
import soot.Modifier
import soot.Scene
import soot.SootClass
import soot.SootMethod
import soot.VoidType
import soot.jimple.Jimple
import soot.jimple.ClassConstant
import soot.jimple.IntConstant
import soot.jimple.StringConstant
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ReceiverTypesTest {
    @Test
    fun newDumpUsesRegularOutputPermissionsAndLeavesNoStagingFile() {
        val dir = Files.createTempDirectory("par-test").toFile()
        try {
            val ordinary = dir.resolve("ordinary").apply { writeText("") }
            val dump = dir.resolve("raw")
            val result = ReceiverTypes.collectAndDump(emptyList(), ParFacts { }, dump)
            assertEquals(0L, result.rawPairs)
            assertEquals("", dump.readText())
            assertEquals(setOf("ordinary", "raw"), dir.list()!!.toSet())
            if (Files.getFileStore(dir.toPath()).supportsFileAttributeView("posix")) {
                assertEquals(Files.getPosixFilePermissions(ordinary.toPath()), Files.getPosixFilePermissions(dump.toPath()))
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun restrictOnlyProvenReceiversAndHandlers() {
        qilin.pta.PTAConfig.v()
        val scene = Scene.v()
        fun cls(name: String, parent: SootClass? = null, flags: Int = 0) = SootClass(name, flags).also {
            scene.addClass(it)
            if (parent != null) it.superclass = parent
        }
        val root = cls("java.lang.Object")
        val string = cls("java.lang.String", root)
        val clazz = cls("java.lang.Class", root)
        val iface = cls("test.Listener", root, Modifier.INTERFACE)
        val base = cls("test.Base", root).apply { addInterface(iface) }
        val sub = cls("test.Sub", base)
        val unknown = cls("test.Missing").apply { setPhantomClass() }
        val ambiguous = cls("test.Incomplete", unknown)
        val ex = cls("java.lang.Throwable", root)
        val one = cls("test.One", ex)
        val two = cls("test.Two", ex)
        val j = Jimple.v()
        val m = SootMethod("work", emptyList(), VoidType.v()).also { base.addMethod(it) }
        val body = j.newBody(m).also { m.activeBody = it }
        fun receiver(method: SootMethod) = LocalVarNode(
            Parm(method, PointsToAnalysis.THIS_NODE), method.declaringClass.type, method
        )
        fun local(name: String, c: SootClass) = j.newLocal(name, c.type).also { body.locals.add(it) }
        val self = local("self", base)
        val reused = local("reused", root)
        val caught = local("caught", ex)
        val unbound = local("unbound", ex)
        val entry = j.newIdentityStmt(self, j.newThisRef(base.type))
        val end = j.newReturnVoidStmt()
        val handler = j.newIdentityStmt(caught, j.newCaughtExceptionRef())
        body.units.add(entry)
        body.units.add(j.newAssignStmt(reused, self))
        body.units.add(j.newAssignStmt(reused, StringConstant.v("hello")))
        val overwritten = local("overwritten", base)
        body.units.add(j.newIdentityStmt(overwritten, j.newThisRef(base.type)))
        body.units.add(j.newAssignStmt(overwritten, j.newNewExpr(sub.type)))
        body.units.add(end)
        body.units.add(handler)
        body.units.add(j.newIdentityStmt(unbound, j.newCaughtExceptionRef()))
        for (c in listOf(one, two)) body.traps.add(j.newTrap(c, entry, end, handler))
        fun node(v: Local) = LocalVarNode(v, v.type, m)
        fun alloc(c: SootClass) = AllocNode(j.newNewExpr(c.type), c.type, m)
        fun recv(c: SootClass) = receiver(SootMethod("call", emptyList(), VoidType.v()).also { c.addMethod(it) })
        val arr = j.newNewArrayExpr(ex.type, IntConstant.v(1))
        val nodes = listOf(
            receiver(m), node(self), node(caught), node(reused), node(unbound), recv(iface), recv(root),
            alloc(sub), AllocNode(StringConstant.v("hello"), string.type, null),
            AllocNode(MergedNewExpr.v(one.type), one.type, null), alloc(two), AllocNode(arr, arr.type, m),
            alloc(ambiguous), AllocNode("synthetic", string.type, null),
            AllocNode(ClassConstant.v("Ltest/Base;"), clazz.type, null), node(overwritten)
        )
        val all = (7..14).toSet()
        val raw = (0..6).associateWith { all } + (15 to all)
        val filtered = ReceiverTypes.filterNodes(nodes, raw)
        assertEquals(setOf(7, 12, 13), filtered[0])
        assertEquals(filtered[0], filtered[1])
        assertEquals(setOf(9, 10, 12, 13), filtered[2])
        assertEquals(all, filtered[3])
        assertEquals(all, filtered[4])
        assertEquals(filtered[0], filtered[5])
        assertEquals(all, filtered[6])
        assertEquals(all, filtered[15])
        assertTrue(raw.values.all { it == (7..14).toSet() })

        val dump = StringWriter()
        val facts = ParFacts { sink ->
            for (obj in all) for (id in raw.keys) sink.accept(id, obj)
        }
        val typed = ReceiverTypes.collect(nodes, facts, dump)
        assertEquals(64L, typed.rawPairs)
        assertEquals(filtered, typed.pointsTo)
        assertEquals(typed, ReceiverTypes.collect(nodes, facts, null))
        assertEquals(64, dump.toString().lines().count { it.isNotEmpty() })
        assertEquals(raw.flatMap { (id, os) -> os.map { "$id\t$it" } }.toSet(), dump.toString().trim().lines().toSet())
        val rejected = StringWriter()
        val empty = ReceiverTypes.collect(nodes, ParFacts { sink ->
            sink.accept(0, 8)
            assertEquals("0\t8\n", rejected.toString())
        }, rejected)
        assertEquals(1L, empty.rawPairs)
        assertTrue(empty.pointsTo.isEmpty())

        // Reflection can describe an allocation by an abstract base only.
        val upper = cls("test.Abstract", root)
        val abstractObject = alloc(upper)
        upper.modifiers = Modifier.ABSTRACT
        val detached = cls("test.Different", root)
        detached.addInterface(SootClass(iface.name, Modifier.INTERFACE))
        val uncertain = nodes + listOf(abstractObject, alloc(detached))
        val inputs = mapOf(0 to setOf(16, 17))
        assertEquals(inputs, ReceiverTypes.filterNodes(uncertain, inputs))
    }
}
