package qilin.stat;

import org.junit.Test;
import qilin.core.pag.ArrayElement;
import qilin.core.pag.LocalVarNode;
import qilin.core.sets.PointsToSet;
import qilin.test.util.JunitTests;
import qilin.pta.tools.Spark;
import soot.Context;
import soot.Local;
import soot.RefType;
import soot.SootField;
import soot.jimple.Jimple;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;

public class AliasStatTest extends JunitTests {
    private static class CountingSpark extends Spark {
        final Map<Local, Integer> reads = new IdentityHashMap<>();

        @Override
        public PointsToSet reachingObjects(Local local) {
            reads.merge(local, 1, Integer::sum);
            return super.reachingObjects(local);
        }

        LocalVarNode local(String name) {
            var type = RefType.v("java.lang.Object");
            return getPag().makeLocalVarNode(Jimple.v().newLocal(name, type), type, null);
        }
    }

    @Test
    public void reuseUnionsWithinOneFieldAndRebuildAfterImport() {
        var pta = new CountingSpark();
        var a = pta.local("a");
        var b = pta.local("b");
        var empty = pta.local("empty");
        var excluded = pta.local("excluded");
        var pag = pta.getPag();
        pag.makeContextVarNode(a, new Context() {}).getP2Set().add(7);
        pag.makeContextVarNode(a, new Context() {}).getP2Set().add(9);
        var bContext = pag.makeContextVarNode(b, new Context() {});
        bContext.getP2Set().add(9);

        var stat = new AliasStat(pta);
        stat.assignMap.put(a, Set.of(excluded));
        stat.assignMap.put(b, Set.of(excluded));
        stat.globalMap.put(ArrayElement.v(), Map.of(
                true, Set.of(a, b), false, Set.of(a, b, empty, excluded)));
        stat.globalMap.put(new SootField("second", a.getType()), Map.of(true, Set.of(a), false, Set.of(b)));
        stat.aliasesProcessing();
        assertEquals(4, stat.getGlobalAliasesIncludingStSt());
        // The evaluator computes application and whole-program totals separately.
        assertEquals(Map.of(a.getVariable(), 4, b.getVariable(), 4, empty.getVariable(), 2), pta.reads);

        bContext.discardP2Set();
        pta.reads.clear();
        stat.aliasesProcessing();
        assertEquals(0, stat.getGlobalAliasesIncludingStSt());
        assertEquals(3, pta.reads.size());
    }
}
