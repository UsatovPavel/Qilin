package qilin.test.core;

import org.junit.Test;
import qilin.core.VirtualCalls;
import qilin.test.util.JunitTests;
import soot.Scene;
import soot.SootClass;
import soot.SootMethod;
import soot.jimple.SpecialInvokeExpr;
import soot.jimple.Stmt;

import java.nio.file.Path;

import static org.junit.Assert.*;

public class DefaultDispatchTest extends JunitTests {
    public interface I {
        default Object pass(Object x) { return x; }
    }
    public interface J extends I {
        @Override default Object pass(Object x) { return this; }
    }
    public interface Left extends I {}
    public interface Right extends I {}
    public static class Diamond implements Left, Right {}
    public static class P implements I {}
    public static class D extends P implements J {}
    public static class OverridePass implements I {
        public Object pass(Object x) { return I.super.pass(x); }
    }
    public static class Inherited extends OverridePass implements J {}
    public interface Hidden extends I {
        Object pass(Object x);
    }
    public abstract static class NoBody implements Hidden {}
    public abstract static class NoClassBody extends P {
        public abstract Object pass(Object x);
    }

    private static SootMethod lookup(Class<?> receiver, SootMethod method) {
        return VirtualCalls.v().resolveNonSpecial(Scene.v().getSootClass(receiver.getName()).getType(),
                method.getNumberedSubSignature());
    }

    @Test
    public void dispatchUsesTheOriginalReceiverRegardlessOfCacheOrder() throws Exception {
        var scene = Scene.v();
        var previous = scene.getSootClassPath();
        try {
            var classes = I.class.getProtectionDomain().getCodeSource().getLocation();
            scene.extendSootClassPath(Path.of(classes.toURI()).toString());
            for (var c : new Class<?>[]{I.class, J.class, P.class, D.class, Left.class, Right.class,
                    Diamond.class, OverridePass.class, Inherited.class, Hidden.class, NoBody.class, NoClassBody.class}) {
                scene.forceResolve(c.getName(), SootClass.BODIES);
            }
            var i = scene.getSootClass(I.class.getName()).getMethodByName("pass");
            var j = scene.getSootClass(J.class.getName()).getMethodByName("pass");
            var impl = scene.getSootClass(OverridePass.class.getName()).getMethodByName("pass");
            for (boolean parentFirst : new boolean[]{true, false}) {
                VirtualCalls.reset();
                if (parentFirst) assertSame(i, lookup(P.class, i));
                assertSame(j, lookup(D.class, i));
                assertSame(i, lookup(P.class, i));
                assertSame(j, lookup(D.class, i));
            }
            assertSame(i, lookup(Diamond.class, i));
            assertSame(impl, lookup(Inherited.class, i));
            assertNull(lookup(NoBody.class, i));
            assertNull(lookup(NoClassBody.class, i));
            var body = impl.retrieveActiveBody();
            for (var unit : body.getUnits()) {
                if (unit instanceof Stmt stmt && stmt.containsInvokeExpr()
                        && stmt.getInvokeExpr() instanceof SpecialInvokeExpr call) {
                    assertSame(i, VirtualCalls.v().resolveSpecial(call, i.getNumberedSubSignature(), impl));
                    return;
                }
            }
            fail("Expected an explicit I.super.pass call");
        } finally {
            VirtualCalls.reset();
            scene.setSootClassPath(previous);
        }
    }
}
