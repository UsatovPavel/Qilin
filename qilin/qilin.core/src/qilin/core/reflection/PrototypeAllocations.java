package qilin.core.reflection;

import qilin.core.PTAScene;
import soot.Body;
import soot.Local;
import soot.RefType;
import soot.SootClass;
import soot.Trap;
import soot.Unit;
import soot.UnitBox;
import soot.jimple.AssignStmt;
import soot.jimple.InstanceInvokeExpr;
import soot.jimple.NewExpr;
import soot.jimple.Stmt;
import soot.jimple.internal.JAssignStmt;
import soot.jimple.internal.JInvokeStmt;
import soot.jimple.internal.JNewExpr;
import soot.jimple.internal.JSpecialInvokeExpr;
import soot.jimple.internal.JimpleLocal;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.Set;

/** Add possible successful allocations for direct x.getClass().newInstance() in application code.
 * The loaded application classes bound the candidates. Access and exceptional exits can make
 * a candidate infeasible. A library subclass or a dynamically loaded class can be absent.
 */
final class PrototypeAllocations {
    private static final String GET_CLASS = "<java.lang.Object: java.lang.Class getClass()>";

    // A session reset clears reflectionBuilt, but retains the already instrumented method body.
    // Do not keep discarded bodies alive through the values of this table.
    private static final Map<Unit, Set<String>> installed = Collections.synchronizedMap(new WeakHashMap<>());

    static void augment(Body body, Map<Unit, Collection<Unit>> effects, String newInstance) {
        if (!body.getMethod().getDeclaringClass().isApplicationClass()) return;
        Unit previous = null;
        for (Unit read : body.getUnits()) {
            if (read instanceof Stmt result && result.containsInvokeExpr()
                    && result.getInvokeExpr() instanceof InstanceInvokeExpr call
                    && call.getMethodRef().getSignature().equals(newInstance)
                    && previous instanceof AssignStmt getClass
                    && getClass.getLeftOp() == call.getBase()
                    && getClass.getRightOp() instanceof InstanceInvokeExpr get
                    && get.getMethodRef().getSignature().equals(GET_CLASS)
                    && get.getBase().getType() instanceof RefType source
                    && source.getSootClass().isApplicationClass()
                    && !hasOtherEntry(body, read)) {
                Local dest = result instanceof AssignStmt a && a.getLeftOp() instanceof Local l ? l : null;
                if (dest != null || !(result instanceof AssignStmt)) {
                    effects.put(read, allocations(body, source, dest, read, effects.get(read)));
                }
            }
            previous = read;
        }
    }

    private static boolean hasOtherEntry(Body body, Unit read) {
        // A trap starting here is not a jump. Its handler, however, can be entered directly.
        for (Trap trap : body.getTraps()) {
            if (trap.getHandlerUnit() == read) return true;
        }
        for (Unit u : body.getUnits()) {
            for (UnitBox box : u.getUnitBoxes()) {
                if (box.getUnit() == read) return true;
            }
        }
        return false;
    }

    private static Collection<Unit> allocations(Body body, RefType source, Local dest, Unit read,
                                                Collection<Unit> logged) {
        // TamiflexModel emits one new and a no-arg constructor call per recorded class.
        // Reuse its new expressions and give each constructor its own receiver.
        Map<SootClass, NewExpr> candidates = new LinkedHashMap<>();
        for (Unit unit : logged) {
            if (unit instanceof AssignStmt a && a.getRightOp() instanceof NewExpr alloc) {
                candidates.put(((RefType) alloc.getType()).getSootClass(), alloc);
            }
        }
        var scene = PTAScene.v();
        var ctor = scene.getSubSigNumberer().findOrAdd("void <init>()");
        for (SootClass cls : scene.getApplicationClasses()) {
            if (cls.isPhantom() || !cls.isConcrete() || !cls.declaresMethod(ctor)
                    || !scene.getOrMakeFastHierarchy().canStoreType(cls.getType(), source)) continue;
            candidates.computeIfAbsent(cls, c -> new JNewExpr(c.getType()));
        }
        var added = new ArrayList<Unit>();
        // getMethodPAG serializes edits on this body.
        var existing = installed.computeIfAbsent(read, u -> new HashSet<>());
        for (var entry : candidates.entrySet()) {
            var cls = entry.getKey();
            if (!existing.add(cls.getName())) continue;
            Local fresh = new JimpleLocal("prototype/" + body.getLocalCount(), cls.getType());
            body.getLocals().add(fresh);
            added.add(new JAssignStmt(fresh, entry.getValue()));
            added.add(new JInvokeStmt(new JSpecialInvokeExpr(fresh,
                    cls.getMethod(ctor).makeRef(), Collections.emptyList())));
            if (dest != null) added.add(new JAssignStmt(dest, fresh));
        }
        return added;
    }
}
