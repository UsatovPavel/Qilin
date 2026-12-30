package driver;

import soot.Body;
import soot.G;
import soot.Local;
import soot.PackManager;
import soot.PhaseOptions;
import soot.Transform;
import soot.Unit;
import soot.ValueBox;
import soot.asm.AsmMethodSource;
import soot.jimple.AssignStmt;
import soot.jimple.ClassConstant;
import soot.jimple.Constant;
import soot.jimple.DefinitionStmt;
import soot.jimple.Jimple;
import soot.jimple.StringConstant;
import soot.jimple.toolkits.scalar.CopyPropagator;
import soot.toolkits.graph.ExceptionalUnitGraphFactory;
import soot.toolkits.scalar.SharedInitializationLocalSplitter;
import soot.toolkits.scalar.UnusedLocalEliminator;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Workaround for Soot 4.7.1 dropping earlier uses when jb.sils joins two clusters.
 * Keep the inherited preprocessing and replace only the split in transformOnly.
 */
final class SharedInitialization extends SharedInitializationLocalSplitter {
    private SharedInitialization() {
        super(null, false); // Soot initializes throw analysis once the scene has loaded.
    }

    static void install() {
        var pack = PackManager.v().getPack("jb");
        var original = pack.get("jb.sils");
        if (original == null || original.getTransformer().getClass() != SharedInitializationLocalSplitter.class) return;
        var options = PhaseOptions.v().getPhaseOptions(original);
        var replacement = new Transform("jb.sils", new SharedInitialization());
        pack.remove("jb.sils");
        pack.insertAfter(replacement, "jb.ls");
        options.forEach((key, value) -> PhaseOptions.v().setPhaseOption(replacement, key + ":" + value));
    }

    @Override
    public void transformOnly(Body body) {
        // A local without constant assignments never needs a split in jb.sils.
        Map<Local, Groups> groups = new LinkedHashMap<>();
        for (Unit unit : body.getUnits()) {
            if (unit instanceof AssignStmt assign && assign.getLeftOp() instanceof Local local
                    && assign.getRightOp() instanceof Constant) {
                groups.computeIfAbsent(local, ignored -> new Groups());
            }
        }
        if (!groups.isEmpty()) split(body, groups);
        UnusedLocalEliminator.v().transform(body);
        AsmMethodSource.ensureUniqueNames(body.getLocals());
    }

    private void split(Body body, Map<Local, Groups> groups) {
        var graph = ExceptionalUnitGraphFactory.createExceptionalUnitGraph(body, throwAnalysis, omitExceptingUnitEdges);
        var defs = G.v().soot_toolkits_scalar_LocalDefsFactory().newLocalDefs(graph, true);
        for (Unit unit : body.getUnits()) {
            for (var it = unit.getUseBoxesIterator(); it.hasNext();) {
                var box = it.next();
                if (box.getValue() instanceof Local local) {
                    var candidates = groups.get(local);
                    if (candidates != null) candidates.add(box, defs.getDefsOfAt(local, unit));
                }
            }
        }

        int suffix = 0;
        for (var entry : groups.entrySet()) {
            var components = entry.getValue().components;
            if (components.size() < 2) continue;
            for (var group : components) {
                if (group.needsSplit()) group.split(body, entry.getKey(), ++suffix);
            }
        }
    }

    private static final class Groups {
        final Set<Group> components = new LinkedHashSet<>();
        final Map<Unit, Group> owners = new IdentityHashMap<>(2);

        // Only ordinary definitions connect uses. A constant can be copied into several groups.
        void add(ValueBox use, List<Unit> reaching) {
            Group group = null;
            for (Unit def : reaching) {
                var owner = owners.get(def);
                if (owner == null || owner == group) continue;
                group = group == null ? owner : merge(group, owner);
            }
            if (group == null) {
                group = new Group();
                components.add(group);
            }
            group.uses.add(use);
            for (Unit unit : reaching) {
                var def = (DefinitionStmt) unit;
                if (def.getRightOp() instanceof Constant) {
                    group.constants.add((AssignStmt) def);
                } else if (owners.put(def, group) == null) {
                    group.definitions.add(def);
                }
            }
        }

        private Group merge(Group a, Group b) {
            if (a.definitions.size() < b.definitions.size()) return merge(b, a);
            components.remove(b);
            a.uses.addAll(b.uses);
            a.constants.addAll(b.constants);
            a.definitions.addAll(b.definitions);
            for (var def : b.definitions) owners.put(def, a);
            return a;
        }
    }

    private static final class Group {
        final List<ValueBox> uses = new ArrayList<>();
        final List<DefinitionStmt> definitions = new ArrayList<>();
        final Set<AssignStmt> constants = new LinkedHashSet<>();

        boolean needsSplit() {
            if (constants.isEmpty()) return false;
            if (!definitions.isEmpty()) return true;
            for (var assignment : constants) {
                var type = assignment.getRightOp().getType();
                if (type != StringConstant.getClassType() && type != ClassConstant.getClassType()) return true;
            }
            return false;
        }

        void split(Body body, Local original, int suffix) {
            Local copy = (Local) original.clone();
            copy.setName(original.getName() + "_" + suffix);
            body.getLocals().add(copy);
            for (var assignment : constants) {
                var init = Jimple.v().newAssignStmt(copy, assignment.getRightOp());
                body.getUnits().insertAfter(init, assignment);
                CopyPropagator.copyLineTags(init.getRightOpBox(), assignment);
            }
            for (var def : definitions) def.setLeftOp(copy);
            for (var use : uses) use.setValue(copy);
        }
    }
}
