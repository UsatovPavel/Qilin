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

/** Model the reflective branch of ArrayList.toArray(T[]) without assuming a list size. */
public final class ArrayCopies {
    private static final String TO_ARRAY = "<java.util.ArrayList: java.lang.Object[] toArray(java.lang.Object[])>";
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

    void register(Edge e) {
        if (!e.tgt().getName().equals("copyOf") || !e.tgt().getSignature().equals(COPY)
                || !e.src().getSignature().equals(TO_ARRAY)
                || !e.src().hasActiveBody() || !e.tgt().hasActiveBody()) return;
        Body src = e.src().getActiveBody();
        Local input = src.getParameterLocal(0);
        if (!from(src, e.srcStmt().getInvokeExpr().getArg(2), input,
                "<java.lang.Object: java.lang.Class getClass()>")) return;
        Body dst = e.tgt().getActiveBody();
        var pag = pta.getPag();
        var arg = pag.getMethodPAG(e.src()).nodeFactory().getNode(input);
        VarNode watch = (VarNode) pta.parameterize(arg, e.srcCtxt());
        for (Unit u : dst.getUnits()) {
            if (!(u instanceof AssignStmt call) || !(call.getLeftOp() instanceof Local local)
                    || !call.containsInvokeExpr() || !call.getInvokeExpr().getMethodRef().getSignature().equals(NEW)
                    || !from(dst, call.getInvokeExpr().getArg(0), dst.getParameterLocal(2),
                        "<java.lang.Class: java.lang.Class getComponentType()>")) continue;
            var dest = (LocalVarNode) pag.getMethodPAG(e.tgt()).nodeFactory().getNode(local);
            Target target = new Target(call, dest, e.tgtCtxt());
            if (pending.computeIfAbsent(watch, k -> new HashSet<>()).add(target)) {
                watch.getP2Set().forall(visitor(target));
            }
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
                if (!(source.getType() instanceof ArrayType type) || !(type.getElementType() instanceof RefLikeType)
                        || type.toString().equals("java.lang.Object[]")) return;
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
