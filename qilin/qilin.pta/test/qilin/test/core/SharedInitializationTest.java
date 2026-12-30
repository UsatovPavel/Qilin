package qilin.test.core;

import org.junit.Test;
import qilin.test.util.JunitTests;
import soot.Local;
import soot.Scene;
import soot.SootClass;
import soot.jimple.AssignStmt;
import soot.jimple.InvokeStmt;
import soot.jimple.StaticFieldRef;
import soot.jimple.StringConstant;
import soot.toolkits.graph.BriefUnitGraph;
import soot.toolkits.scalar.SimpleLocalDefs;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;

public class SharedInitializationTest extends JunitTests {
    public static class Example {
        static String left, right;
        static volatile String sink;

        static void first(String x) { sink = x; }
        static void second(String x) { sink = x; }
        static void literal(String x) { sink = x; }
        static void joined(String x) { sink = x; }

        static void route(int flag, boolean which) {
            String x;
            if (flag == 0) {
                x = left;
                first(x);
            } else if (flag == 1) {
                x = right;
                second(x);
            } else {
                if (which) x = "c";
                else x = "d";
                literal(x);
            }
            joined(x);
        }
    }

    @Test
    public void bothEarlyReadsKeepTheirFieldDefinitionAfterTheJoin() throws Exception {
        var scene = Scene.v();
        var classes = Example.class.getProtectionDomain().getCodeSource().getLocation();
        var previous = scene.getSootClassPath();
        try {
            scene.extendSootClassPath(Path.of(classes.toURI()).toString());
            checkRoute(scene.forceResolve(Example.class.getName(), SootClass.BODIES));
        } finally {
            scene.setSootClassPath(previous);
        }
    }

    private static void checkRoute(SootClass fixture) {
        var body = fixture.getMethodByName("route").retrieveActiveBody();
        var defs = new SimpleLocalDefs(new BriefUnitGraph(body), SimpleLocalDefs.FlowAnalysisMode.OmitSSA);
        var actual = new HashMap<String, Set<String>>();
        for (var unit : body.getUnits()) {
            if (!(unit instanceof InvokeStmt call)) continue;
            var invoke = call.getInvokeExpr();
            var origins = new HashSet<String>();
            for (var def : defs.getDefsOfAt((Local) invoke.getArg(0), call)) {
                var value = ((AssignStmt) def).getRightOp();
                if (value instanceof StaticFieldRef field) origins.add(field.getFieldRef().name());
                else if (value instanceof StringConstant literal) origins.add(literal.value);
                else throw new AssertionError(def);
            }
            actual.put(invoke.getMethodRef().getName(), origins);
        }
        assertEquals(Map.of("first", Set.of("left"), "second", Set.of("right"),
                "literal", Set.of("c", "d"), "joined", Set.of("left", "right", "c", "d")), actual);
    }
}
