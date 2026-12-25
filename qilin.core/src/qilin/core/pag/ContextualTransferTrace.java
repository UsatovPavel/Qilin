package qilin.core.pag;

import soot.MethodOrMethodContext;
import soot.Unit;
import soot.jimple.toolkits.callgraph.Edge;

import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** Provenance for the completed native PAG, including duplicate ordinary and invocation transfers. */
public final class ContextualTransferTrace {
    public enum Kind { ARGUMENT, RETURN, EXCEPTION }

    /** The target context and the call site's caller context are both part of the label. */
    public record Invocation(MethodOrMethodContext caller, Unit site, MethodOrMethodContext callee) { }
    public record Endpoints(Node from, Node to) { }
    public record CallTransfer(Endpoints endpoints, Invocation invocation, Kind kind) { }

    private final Map<Node, Map<Node, Boolean>> ordinaryByCallAssignment = new HashMap<>();
    private final Set<CallTransfer> calls = new LinkedHashSet<>();

    void recordOrdinary(Node from, Node to) {
        var callDestinations = ordinaryByCallAssignment.get(from);
        if (callDestinations != null) {
            callDestinations.replace(to, true);
        }
    }

    void recordCall(Node from, Node to, Edge call, Kind kind, boolean alreadyInPag) {
        // Before the first call insertion, an existing PAG edge has ordinary provenance.
        // For later calls, retain the first observation and any intervening ordinary insertion.
        ordinaryByCallAssignment.computeIfAbsent(from, ignored -> new HashMap<>())
                .putIfAbsent(to, alreadyInPag);
        var endpoints = new Endpoints(from, to);
        var invocation = new Invocation(call.getSrc(), call.srcUnit(), call.getTgt());
        calls.add(new CallTransfer(endpoints, invocation, kind));
    }

    public boolean isCallOnly(Node from, Node to) {
        var callDestinations = ordinaryByCallAssignment.get(from);
        return callDestinations != null && Boolean.FALSE.equals(callDestinations.get(to));
    }

    public Set<CallTransfer> calls() {
        return Collections.unmodifiableSet(calls);
    }
}
