package qilin.core.pag;

import org.junit.Test;
import qilin.core.reflection.NopReflectionModel;
import qilin.core.reflection.ReflectionModel;
import soot.IntType;
import soot.Kind;
import soot.SootMethod;
import soot.VoidType;
import soot.jimple.Jimple;
import soot.jimple.toolkits.callgraph.Edge;
import soot.util.queue.ChunkedQueue;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class ContextualTransferTraceTest {
    @Test
    public void preservesOrdinaryAssignmentsInBothInsertionOrders() {
        qilin.pta.PTAConfig.v();
        var pag = new PAG(null) {
            @Override
            protected ReflectionModel createReflectionModel() {
                return new NopReflectionModel();
            }
        };
        pag.setEdgeQueue(new ChunkedQueue<>());
        pag.enableContextualTransferTrace();
        var trace = pag.getContextualTransferTrace();
        var from = new ValNode(IntType.v());
        var ordinaryBefore = new ValNode(IntType.v());
        var ordinaryAfter = new ValNode(IntType.v());
        var callOnly = new ValNode(IntType.v());
        var ordinaryOnly = new ValNode(IntType.v());
        var caller = new SootMethod("caller", List.of(), VoidType.v());
        var callee = new SootMethod("callee", List.of(), VoidType.v());
        var first = new Edge(caller, Jimple.v().newNopStmt(), callee, Kind.STATIC);
        var second = new Edge(caller, Jimple.v().newNopStmt(), callee, Kind.STATIC);
        var argument = ContextualTransferTrace.Kind.ARGUMENT;

        pag.addEdge(from, ordinaryOnly);
        pag.addEdge(from, ordinaryBefore);
        pag.addCallTransfer(from, ordinaryBefore, first, argument);
        pag.addCallTransfer(from, ordinaryAfter, first, argument);
        assertTrue(trace.isCallOnly(from, ordinaryAfter));
        pag.addEdge(from, ordinaryAfter);

        pag.addCallTransfer(from, callOnly, first, argument);
        pag.addCallTransfer(from, callOnly, second, argument);
        assertTrue(trace.isCallOnly(from, callOnly));
        assertFalse(trace.isCallOnly(from, ordinaryBefore));
        assertFalse(trace.isCallOnly(from, ordinaryAfter));
        assertFalse(trace.isCallOnly(from, ordinaryOnly));
        assertEquals(4, trace.calls().size());
        var callOnlySites = trace.calls().stream()
                .filter(call -> call.endpoints().to() == callOnly)
                .map(call -> call.invocation().site())
                .collect(Collectors.toSet());
        assertEquals(Set.of(first.srcUnit(), second.srcUnit()), callOnlySites);
        assertEquals(Set.of(ordinaryBefore, ordinaryAfter, callOnly, ordinaryOnly), pag.simpleLookup(from));
    }
}
