package qilin.ucfs.after;

import driver.Main;
import driver.PTAFactory;
import driver.PTAOption;

import qilin.core.pag.*;
import qilin.pta.PTAConfig;
import qilin.pta.tools.StagedPTA;

import soot.jimple.spark.pag.SparkField;

import java.nio.file.*;
import java.util.*;

public class ExportFiltered {
    static Map<Node, Set<AllocNode>> domains = new HashMap<>();
    static StagedPTA pta;
    static Map<SparkField, Map<AllocNode, List<ContextField>>> fields = new HashMap<>();

    static Node mapped(Node n) {
        if (n instanceof AllocNode a) return pta.getPag().findAllocNode(a.base().getNewExpr());
        if (n instanceof VarNode v) return pta.getPag().findValNode(v.base().getVariable());
        return n;
    }

    static Set<AllocNode> domain(Node x) {
        x = mapped(x);
        if (x == null) return Set.of();
        return domains.computeIfAbsent(
                x,
                n -> {
                    var r = new HashSet<AllocNode>();
                    if (n instanceof AllocNode a) r.add(a.base());
                    else pta.reachingObjects(n).iterator().forEachRemaining(a -> r.add(a.base()));
                    return r;
                });
    }

    static boolean app(VarNode v) {
        return v instanceof LocalVarNode l
                        && l.getMethod() != null
                        && l.getMethod().getDeclaringClass().isApplicationClass()
                || v instanceof GlobalVarNode g
                        && g.getDeclaringClass() != null
                        && g.getDeclaringClass().isApplicationClass();
    }

    static boolean keep(IdrGraph g, LabeledEdge e) {
        Node a = g.getVertices().get(e.getFrom()).getNode(),
                b = g.getVertices().get(e.getTo()).getNode();
        String l = e.getLabel();
        if (l.startsWith("ob--") || l.startsWith("cb--")) {
            boolean reversed = l.endsWith("r");
            boolean baseFirst = l.startsWith("cb--");
            Node base = baseFirst ? a : b, value = baseFirst ? b : a;
            SparkField field =
                    g.getFields().get(Integer.parseInt(l, 4, l.length() - (reversed ? 1 : 0), 10));
            var map = fields.get(field);
            if (map == null) return false;
            var possible = domain(value);
            if (possible.isEmpty()) return false;
            if (mapped(base) == null) return false;
            var it = pta.reachingObjects(mapped(base)).iterator();
            while (it.hasNext()) {
                var matches = map.get(it.next().base());
                if (matches == null) continue;
                for (var cf : matches)
                    if (cf != null && !Collections.disjoint(possible, domain(cf))) return true;
            }
            return false;
        }
        if (a.equals(b)) return true;
        return !Collections.disjoint(domain(a), domain(b));
    }

    static BitSet reach(List<LabeledEdge> edges, int n, Set<Integer> seeds, boolean reverse) {
        var adj = new HashMap<Integer, List<Integer>>();
        for (var e : edges)
            adj.computeIfAbsent(reverse ? e.getTo() : e.getFrom(), k -> new ArrayList<>())
                    .add(reverse ? e.getFrom() : e.getTo());
        var seen = new BitSet(n);
        var queue = new ArrayDeque<>(seeds);
        while (!queue.isEmpty()) {
            int x = queue.remove();
            if (seen.get(x)) continue;
            seen.set(x);
            for (int y : adj.getOrDefault(x, List.of())) if (!seen.get(y)) queue.add(y);
        }
        return seen;
    }

    public static void main(String[] args) throws Exception {
        var d = Files.createDirectory(Path.of(args[0]));
        new PTAOption().parseCommandLine(Arrays.copyOfRange(args, 1, args.length));
        Main.setupSoot();
        pta = (StagedPTA) PTAFactory.createPTA(PTAConfig.v().getPtaConfig().ptaPattern);
        pta.run();
        var spark = pta.getPrePTA();
        System.out.println("Spark class " + spark.getClass());
        var g = IdrExport.exportSymbolic(spark, IdrCalls.CS);
        var methods = new LinkedHashMap<soot.SootMethod, Integer>();
        var ids = new HashMap<soot.Unit, Integer>();
        for (int id = 0; id < g.getSites().size(); id++) ids.put(g.getSites().get(id), id);
        try (var out = Files.newBufferedWriter(d.resolve("cg.tsv"))) {
            for (var e : spark.getCallGraph()) {
                if (e.src() == null || e.tgt() == null) continue;
                int a = methods.computeIfAbsent(e.src(), k -> methods.size());
                int b = methods.computeIfAbsent(e.tgt(), k -> methods.size());
                out.write(a + "\t" + ids.getOrDefault(e.srcUnit(), -1) + "\t" + b + "\n");
            }
        }
        try (var out = Files.newBufferedWriter(d.resolve("homes.tsv"))) {
            for (var v : g.getVertices())
                if (v.getLayer() == Layer.OBJ && v.getNode() instanceof AllocNode o)
                    out.write(
                            g.sourceVertex(o)
                                    + "\t"
                                    + (o.getMethod() == null
                                            ? -1
                                            : methods.computeIfAbsent(
                                                    o.getMethod(), k -> methods.size()))
                                    + "\n");
        }
        try (var out = Files.newBufferedWriter(d.resolve("methods.tsv"))) {
            for (var e : methods.entrySet()) out.write(e.getValue() + "\t" + e.getKey() + "\n");
        }
        int n = g.getVertices().size();
        System.out.println(
                "Spark " + n + " " + g.getEdges().size() + " " + g.getLogicalCallLoops());
        for (var cf : pta.getPag().getContextFields())
            if (cf.hasBase())
                fields.computeIfAbsent(cf.getField(), k -> new HashMap<>())
                        .computeIfAbsent(cf.getBase().base(), k -> new ArrayList<>())
                        .add(cf);
        System.out.println("field keys " + fields.size());
        var qs = new TreeMap<Integer, Integer>();
        var os = new TreeMap<Integer, Integer>();
        var vars = new HashSet<VarNode>();
        for (var v : g.getVertices()) {
            if (mapped(v.getNode()) instanceof VarNode x && app(x)) vars.add(x);
            if (v.getLayer() == Layer.OBJ && mapped(v.getNode()) instanceof AllocNode a)
                os.put(g.sourceVertex((AllocNode) v.getNode()), a.getNumber());
        }
        for (var v : pta.getPag().getContextVarNodeMap().keySet()) if (app(v)) vars.add(v);
        try (var w = Files.newBufferedWriter(d.resolve("native.tsv"));
                var all = Files.newBufferedWriter(d.resolve("all-queries.tsv"))) {
            for (var x : vars) {
                var orig = spark.getPag().findValNode(x.getVariable());
                int id = orig instanceof VarNode y ? g.answerVertex(y) : -1;
                all.write(id + "\t" + x.getNumber() + "\n");
                if (id >= 0) qs.put(id, x.getNumber());
                for (var a : domain(x)) w.write(x.getNumber() + "\t" + a.getNumber() + "\n");
            }
        }
        var kept = new ArrayList<LabeledEdge>();
        try (var w = Files.newBufferedWriter(d.resolve("spark.tsv"))) {
            for (var e : g.getEdges()) {
                boolean pass = keep(g, e);
                w.write(
                        e.getFrom()
                                + "\t"
                                + e.getLabel()
                                + "\t"
                                + e.getTo()
                                + "\t"
                                + (pass ? 1 : 0)
                                + "\n");
                if (pass) kept.add(e);
            }
        }
        for (String kind : List.of("ob--", "cb--", "op--", "cp--")) {
            long count = kept.stream().filter(e -> e.getLabel().startsWith(kind)).count();
            System.out.println(kind + " retained " + count);
        }
        BitSet live = reach(kept, n, os.keySet(), false);
        live.and(reach(kept, n, qs.keySet(), true));
        long physical = 0, loops = 0;
        try (var w = Files.newBufferedWriter(d.resolve("edges.tsv"))) {
            for (var e : kept)
                if (live.get(e.getFrom()) && live.get(e.getTo())) {
                    w.write(e.getFrom() + "\t" + e.getLabel() + "\t" + e.getTo() + "\n");
                    physical++;
                }
        }
        var loopCounts = new TreeMap<String, Long>();
        try (var w = Files.newBufferedWriter(d.resolve("masks.tsv"))) {
            for (var mask : g.getCallLoops())
                if (live.get(mask.getVertex())) {
                    w.write(
                            mask.getVertex()
                                    + "\t"
                                    + (mask.getOpen() ? "op--" : "cp--")
                                    + "\t"
                                    + Base64.getEncoder().encodeToString(mask.sites().toByteArray())
                                    + "\n");
                    loops += mask.count();
                    var vertex = g.getVertices().get(mask.getVertex());
                    var variable = ((VarNode) vertex.getNode()).getVariable();
                    var key = variable.getClass().getSimpleName() + "/" + vertex.getLayer();
                    loopCounts.merge(key, (long) mask.count(), Long::sum);
                }
        }
        System.out.println("Loops by variable kind and layer " + loopCounts);
        for (String name : List.of("objects", "queries")) {
            try (var w = Files.newBufferedWriter(d.resolve(name + ".tsv"))) {
                for (var e : (name.equals("objects") ? os : qs).entrySet())
                    if (live.get(e.getKey())) w.write(e.getKey() + "\t" + e.getValue() + "\n");
            }
        }
        System.out.println(
                "kept "
                        + kept.size()
                        + " live "
                        + live.cardinality()
                        + " physical "
                        + physical
                        + " loops "
                        + loops);
        if (live.isEmpty() || physical == 0)
            throw new IllegalStateException("empty filtered graph");
        Files.writeString(d.resolve("status.txt"), "complete-filtered-partial-calls-v1\n");
    }
}
