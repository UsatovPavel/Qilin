package qilin.core.builder;

import qilin.core.PTA;
import qilin.core.PTAScene;
import qilin.core.pag.AllocNode;
import qilin.core.pag.Node;
import qilin.core.pag.LocalVarNode;
import qilin.core.pag.VarNode;
import qilin.core.sets.P2SetVisitor;
import qilin.core.sets.PointsToSetInternal;
import soot.ArrayType;
import soot.Body;
import soot.Context;
import soot.Local;
import soot.RefLikeType;
import soot.Unit;
import soot.Value;
import soot.jimple.AssignStmt;
import soot.jimple.InstanceInvokeExpr;
import soot.jimple.internal.JNewArrayExpr;
import soot.jimple.toolkits.callgraph.Edge;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;

/** Model reflective array creation in toArray(T[]) without assuming a collection size. */
public final class ArrayCopies {
    private static final String TO_ARRAY = "<java.util.ArrayList: java.lang.Object[] toArray(java.lang.Object[])>";
    private static final String DIRECT = "<java.util.AbstractCollection: java.lang.Object[] toArray(java.lang.Object[])>";
    private static final String GET_CLASS = "<java.lang.Object: java.lang.Class getClass()>";
    private static final String COMPONENT = "<java.lang.Class: java.lang.Class getComponentType()>";
    private static final String COPY = "<java.util.Arrays: java.lang.Object[] copyOf(java.lang.Object[],int,java.lang.Class)>";
    private static final String NEW = "<java.lang.reflect.Array: java.lang.Object newInstance(java.lang.Class,int)>";

    private final PTA pta;
    private final Map<VarNode, Set<Target>> pending = new HashMap<>();
    private final Map<Site, AllocNode> sites = new LinkedHashMap<>();
    private record Target(AssignStmt call, LocalVarNode local, Context context) {}
    private record Site(AssignStmt call, LocalVarNode local, ArrayType type) {}

    ArrayCopies(PTA pta) {
        this.pta = pta;
    }

    // The exported graph is context insensitive. Keep these allocation edges apart from
    // MethodPAG, which would otherwise replay them in every later context of copyOf.
    public void forEachAllocation(BiConsumer<AllocNode, VarNode> visit) {
        sites.forEach((site, heap) -> visit.accept(heap, site.local()));
    }

    public static boolean isCopy(AllocNode heap) {
        return heap.getNewExpr() instanceof CopyExpr;
    }

    // A pre-analysis and its context-sensitive pass share Jimple expressions, never PAG nodes.
    public static final class Sites {
        private record Key(AssignStmt call, ArrayType type) {}
        private final Map<Key, JNewArrayExpr> expressions = new HashMap<>();

        public void recordLogged(AssignStmt call, ArrayType type, JNewArrayExpr expression) {
            expressions.put(new Key(call, type), expression);
        }

        private JNewArrayExpr expression(AssignStmt call, ArrayType type) {
            return expressions.computeIfAbsent(new Key(call, type),
                    k -> new CopyExpr(type, call.getInvokeExpr().getArg(1)));
        }
    }

    private static final class CopyExpr extends JNewArrayExpr {
        CopyExpr(ArrayType type, Value size) {
            super(type.getElementType(), size);
        }
    }

    private static boolean from(Body body, Value result, Value receiver, String method) {
        for (Unit u : body.getUnits()) {
            if (u instanceof AssignStmt a && a.getLeftOp() == result
                    && a.getRightOp() instanceof InstanceInvokeExpr get
                    && get.getBase() == receiver && get.getMethodRef().getSignature().equals(method)) return true;
        }
        return false;
    }

    private void watch(VarNode source, Target target) {
        if (pending.computeIfAbsent(source, k -> new HashSet<>()).add(target)) {
            source.getP2Set().forall(visitor(target));
        }
    }

    // AbstractCollection allocates at the direct call, in the caller's context.
    // The array component may itself be an array, e.g. String[] for String[][].
    private void registerDirect(Edge e) {
        if (!e.src().getSignature().equals(DIRECT) || !e.src().hasActiveBody()
                || !(e.srcStmt() instanceof AssignStmt call) || !(call.getLeftOp() instanceof Local local)
                || !call.containsInvokeExpr() || !call.getInvokeExpr().getMethodRef().getSignature().equals(NEW)) return;
        Body body = e.src().getActiveBody();
        Local input = body.getParameterLocal(0);
        Value component = call.getInvokeExpr().getArg(0);
        for (Unit u : body.getUnits()) {
            if (!(u instanceof AssignStmt a) || a.getLeftOp() != component
                    || !(a.getRightOp() instanceof InstanceInvokeExpr get)
                    || !get.getMethodRef().getSignature().equals(COMPONENT)
                    || !from(body, get.getBase(), input, GET_CLASS)) continue;
            var factory = pta.getPag().getMethodPAG(e.src()).nodeFactory();
            // A Jimple local can be reassigned to a later copyOf result. Watch only incoming arguments.
            VarNode source = (VarNode) pta.parameterize(factory.caseParm(0), e.srcCtxt());
            watch(source, new Target(call, (LocalVarNode) factory.getNode(local), e.srcCtxt()));
            return;
        }
    }

    void register(Edge e) {
        if (e.tgt().getName().equals("newInstance") && e.tgt().getSignature().equals(NEW)) {
            registerDirect(e);
            return;
        }
        if (!e.tgt().getName().equals("copyOf") || !e.tgt().getSignature().equals(COPY)
                || !e.src().getSignature().equals(TO_ARRAY)
                || !e.src().hasActiveBody() || !e.tgt().hasActiveBody()) return;
        Body src = e.src().getActiveBody();
        Local input = src.getParameterLocal(0);
        if (!from(src, e.srcStmt().getInvokeExpr().getArg(2), input, GET_CLASS)) return;
        Body dst = e.tgt().getActiveBody();
        var pag = pta.getPag();
        var arg = pag.getMethodPAG(e.src()).nodeFactory().getNode(input);
        VarNode source = (VarNode) pta.parameterize(arg, e.srcCtxt());
        for (Unit u : dst.getUnits()) {
            if (!(u instanceof AssignStmt call) || !(call.getLeftOp() instanceof Local local)
                    || !call.containsInvokeExpr() || !call.getInvokeExpr().getMethodRef().getSignature().equals(NEW)
                    || !from(dst, call.getInvokeExpr().getArg(0), dst.getParameterLocal(2), COMPONENT)) continue;
            var dest = (LocalVarNode) pag.getMethodPAG(e.tgt()).nodeFactory().getNode(local);
            watch(source, new Target(call, dest, e.tgtCtxt()));
        }
    }

    public void propagate(VarNode node, PointsToSetInternal delta) {
        var targets = pending.get(node);
        if (targets != null) for (Target target : targets) delta.forall(visitor(target));
    }

    private P2SetVisitor visitor(Target target) {
        return new P2SetVisitor(pta) {
            @Override
            public void visit(Node source) {
                if (!(source.getType() instanceof ArrayType type) || !(type.getElementType() instanceof RefLikeType)) return;
                // Only Arrays.copyOf has a separate non-reflective Object[] branch.
                if (type.toString().equals("java.lang.Object[]")
                        && target.local().getMethod().getSignature().equals(COPY)) return;
                var expression = PTAScene.v().arrayCopySites.expression(target.call(), type);
                // TamiFlex already emits the assignment into the method body for this exact type.
                if (!(expression instanceof CopyExpr)) return;
                Site site = new Site(target.call(), target.local(), type);
                var pag = pta.getPag();
                var heap = sites.computeIfAbsent(site, k -> pag.makeAllocNode(
                        expression, type, k.local().getMethod()));
                pag.addEdge(pta.parameterize(pta.heapAbstractor().abstractHeap(heap), target.context()),
                        pta.parameterize(target.local(), target.context()));
            }
        };
    }
}
