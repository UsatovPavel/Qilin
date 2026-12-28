package qilin.core.reflection;

import qilin.core.PTAScene;
import soot.Body;
import soot.Local;
import soot.RefType;
import soot.SootClass;
import soot.Trap;
import soot.Type;
import soot.Unit;
import soot.UnitBox;
import soot.jimple.AssignStmt;
import soot.jimple.InstanceInvokeExpr;
import soot.jimple.NewExpr;
import soot.jimple.internal.JAssignStmt;
import soot.jimple.internal.JInvokeStmt;
import soot.jimple.internal.JNewExpr;
import soot.jimple.internal.JSpecialInvokeExpr;
import soot.jimple.internal.JimpleLocal;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Add possible successful allocations for direct x.getClass().newInstance() in application code.
 * The loaded application classes bound the candidates. Access and exceptional exits can make
 * a candidate infeasible. A library subclass or a dynamically loaded class can be absent.
 */
final class PrototypeAllocations {
    private static final String GET_CLASS = "<java.lang.Object: java.lang.Class getClass()>";

    static void augment(Body body, Map<Unit, Collection<Unit>> effects, String newInstance) {
        if (!body.getMethod().getDeclaringClass().isApplicationClass()) return;
        Unit previous = null;
        for (Unit read : body.getUnits()) {
            if (read instanceof AssignStmt result && result.getLeftOp() instanceof Local dest
                    && result.getRightOp() instanceof InstanceInvokeExpr call
                    && call.getMethodRef().getSignature().equals(newInstance)
                    && previous instanceof AssignStmt getClass
                    && getClass.getLeftOp() == call.getBase()
                    && getClass.getRightOp() instanceof InstanceInvokeExpr get
                    && get.getMethodRef().getSignature().equals(GET_CLASS)
                    && get.getBase().getType() instanceof RefType source
                    && source.getSootClass().isApplicationClass()
                    && !hasOtherEntry(body, read)) {
                var added = new ArrayList<>(effects.get(read));
                addCandidates(body, source, dest, added);
                effects.put(read, added);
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

    private static void addCandidates(Body body, RefType source, Local dest, Collection<Unit> added) {
        Set<Type> recorded = new HashSet<>();
        for (Unit unit : added) {
            if (unit instanceof AssignStmt a && a.getRightOp() instanceof NewExpr) {
                recorded.add(a.getRightOp().getType());
            }
        }
        var scene = PTAScene.v();
        var ctor = scene.getSubSigNumberer().findOrAdd("void <init>()");
        for (SootClass cls : scene.getApplicationClasses()) {
            if (cls.isPhantom() || !cls.isConcrete() || !cls.declaresMethod(ctor)
                    || recorded.contains(cls.getType())
                    || !scene.getOrMakeFastHierarchy().canStoreType(cls.getType(), source)) continue;
            Local fresh = new JimpleLocal("prototype/" + body.getLocalCount(), cls.getType());
            body.getLocals().add(fresh);
            added.add(new JAssignStmt(fresh, new JNewExpr(cls.getType())));
            added.add(new JInvokeStmt(new JSpecialInvokeExpr(fresh,
                    cls.getMethod(ctor).makeRef(), Collections.emptyList())));
            added.add(new JAssignStmt(dest, fresh));
        }
    }
}
