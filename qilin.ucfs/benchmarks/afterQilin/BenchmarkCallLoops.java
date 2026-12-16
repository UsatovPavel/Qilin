import static org.cfl_idr_with_gll.QueryRefinementKt.getQueryMROverApproxStreaming;

import org.ucfs.input.CallLoopInputGraph;
import org.ucfs.input.InputGraph;
import org.ucfs.input.Edge;
import org.ucfs.input.TerminalInputLabel;
import org.ucfs.rsm.symbol.Term;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.io.DataOutputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.BitSet;
import java.util.HexFormat;
import java.util.TreeMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;

public class BenchmarkCallLoops {
    private record Mask(boolean open, BitSet sites) {}
    private static final int MAGIC = 0x53504731;
    private static final int NORMAL = -1;
    private static final int RESET = -2;
    private static final TerminalInputLabel NORMAL_TERM = new TerminalInputLabel(new Term<>("normal"));

    public static void main(String[] args) throws Exception {
        if (args.length != 4) throw new IllegalArgumentException("input output explicit|packed audit|solve|plan");
        final boolean packed = switch (args[2]) {
            case "packed" -> true;
            case "explicit" -> false;
            default -> throw new IllegalArgumentException("invalid packing");
        };
        final boolean audit = args[3].equals("audit");
        final boolean plan = args[3].equals("plan");
        if (!audit && !plan && !args[3].equals("solve")) throw new IllegalArgumentException("invalid stage");
        var input = Path.of(args[0]);
        var output = Path.of(args[1]);
        Files.createDirectory(output);
        long started = System.nanoTime();
        long raw = run(input, output, packed, audit, plan);
        if (audit || plan) return;
        metric("par-and-graph-ms", elapsed(started));

        if (!Boolean.getBoolean("cflidr.benchmark.skip-native-comparison")) {
            stage("compare-native-endpoints");
            started = System.nanoTime();
            compare(input.resolve("native-pairs.tsv"), output, raw);
            metric("native-compare-ms", elapsed(started));
        }
        Files.writeString(output.resolve("status.txt"), "complete-single-par-v1\n");
    }

    private static long run(Path input, Path output, boolean packed, boolean audit, boolean plan) throws Exception {
        var file = input.resolve("graph.bin");
        int n, count, labelCount;
        var opens = new BitSet();
        var closes = new BitSet();
        int resets = 0;
        stage("read-symbolic-mask-alphabet");
        try (var stream = open(file)) {
            if (stream.readInt() != MAGIC) throw new IOException("Unexpected common graph magic");
            n = stream.readInt();
            count = stream.readInt();
            labelCount = stream.readInt();
            for (int i = 0; i < count; i++) {
                stream.readInt();
                stream.readInt();
                int code = stream.readInt();
                if (code == RESET) resets++;
                else if (code >= 0) {
                    // Reverse traversal swaps both call brackets and edge directions.
                    if ((code & 1) == 1) opens.set(code / 2);
                    else closes.set(code / 2);
                }
            }
            if (stream.read() != -1) throw new IOException("Unexpected trailing edge data");
        }
        var alphabet = (BitSet) opens.clone();
        alphabet.or(closes);
        if (alphabet.cardinality() != labelCount) throw new IOException("Inconsistent label count");
        metric("mask-opening-labels", closes.cardinality());
        metric("mask-closing-labels", opens.cardinality());

        var queries = readEndpoints(input.resolve("queries.tsv"));
        var objects = readEndpoints(input.resolve("objects.tsv"));
        long expectedOrdinary = count + 2L * resets + queries.size() + objects.size();
        long expectedLoops = (resets + (long) queries.size()) * closes.cardinality()
            + (resets + (long) objects.size()) * opens.cardinality();
        metric("graph-expected-ordinary-arcs", expectedOrdinary);
        metric("graph-expected-logical-call-loops", expectedLoops);
        metric("graph-explicit-loop-heap-lower-bound-bytes", 20L * expectedLoops);
        if (plan) {
            Files.writeString(output.resolve("status.txt"), "complete-call-loop-plan-v1\n");
            return 0;
        }
        if (!packed && 20L * expectedLoops >= Runtime.getRuntime().maxMemory()) {
            throw new IllegalArgumentException("explicit loop Edge objects plus references alone exceed the heap budget");
        }
        InputGraph<Integer, TerminalInputLabel> graph = packed ? new CallLoopInputGraph() : new InputGraph<>();
        var expectedMasks = audit ? new HashMap<Integer, Mask>() : null;
        var ordinaryVertices = new BitSet(n);
        var labels = new TerminalInputLabel[Math.multiplyExact(2, labelCount)];
        int port = n;
        stage("build-common-symbolic-graph");
        long started = System.nanoTime();
        try (var stream = open(file)) {
            stream.skipNBytes(16);
            for (int i = 0; i < count; i++) {
                int to = stream.readInt();
                int from = stream.readInt();
                int code = stream.readInt();
                addOrdinaryVertex(graph, ordinaryVertices, from, n);
                addOrdinaryVertex(graph, ordinaryVertices, to, n);
                if (code == RESET) {
                    int closePort = port++, openPort = port++;
                    graph.addVertex(closePort);
                    graph.addVertex(openPort);
                    graph.addEdge(from, NORMAL_TERM, closePort);
                    addLoops(graph, labels, expectedMasks, closePort, false, opens);
                    graph.addEdge(closePort, NORMAL_TERM, openPort);
                    addLoops(graph, labels, expectedMasks, openPort, true, closes);
                    graph.addEdge(openPort, NORMAL_TERM, to);
                } else {
                    graph.addEdge(from, code == NORMAL ? NORMAL_TERM : terminal(labels, code ^ 1), to);
                }
                if ((i + 1) % 1_000_000 == 0) metric("physical-arcs-read", i + 1);
            }
        }
        var sourceNumbers = new HashMap<Integer, Integer>();
        for (var entry : queries.entrySet()) {
            int original = entry.getKey();
            addOrdinaryVertex(graph, ordinaryVertices, original, n);
            int source = port++;
            graph.addVertex(source);
            addLoops(graph, labels, expectedMasks, source, true, closes);
            graph.addEdge(source, NORMAL_TERM, original);
            sourceNumbers.put(source, entry.getValue());
        }
        var targetNumbers = new HashMap<Integer, Integer>();
        for (var entry : objects.entrySet()) {
            int original = entry.getKey();
            addOrdinaryVertex(graph, ordinaryVertices, original, n);
            int target = port++;
            graph.addVertex(target);
            graph.addEdge(original, NORMAL_TERM, target);
            addLoops(graph, labels, expectedMasks, target, false, opens);
            targetNumbers.put(target, entry.getValue());
        }
        metric("graph-build-ms", elapsed(started));
        metric("graph-vertices", graph.getVertices().size());
        long physical = graph.getEdges().values().stream().mapToLong(java.util.List::size).sum();
        if (physical != expectedOrdinary + (packed ? 0 : expectedLoops)) {
            throw new IOException("unexpected physical edge count " + physical);
        }
        metric("graph-ordinary-arcs", expectedOrdinary);
        metric("graph-physical-arcs", physical);
        metric("graph-physical-loop-arcs", packed ? 0 : expectedLoops);
        metric("graph-logical-call-loops", expectedLoops);
        metric("graph-distinct-opening-masks", packed && !closes.isEmpty() ? 1 : 0);
        metric("graph-distinct-closing-masks", packed && !opens.isEmpty() ? 1 : 0);
        metric("par-application-roots", sourceNumbers.size());
        metric("par-object-targets", targetNumbers.size());

        if (audit) {
            var digest = audit(graph, sourceNumbers, targetNumbers, expectedMasks, expectedOrdinary, expectedLoops);
            Files.writeString(output.resolve("logical-graph.sha256"), digest + "\n");
            Files.writeString(output.resolve("status.txt"), "complete-call-loop-graph-audit-v1\n");
            return 0;
        }
        stage("single-global-par");
        metric("par-invocations", 1);
        long parStarted = System.nanoTime();
        var paths = getQueryMROverApproxStreaming(graph, sourceNumbers.keySet(), targetNumbers.keySet(), phase -> {
            System.out.printf("#single-par-phase: %s ms=%d starts=%d vertices=%d logical-arcs=%d pairs=%d%n",
                    phase.getPhase(), elapsed(parStarted), phase.getStarts().size(), phase.getVertices(),
                    phase.getLogicalEdges(), phase.getRoots());
            System.out.flush();
        });
        metric("par-ms", elapsed(parStarted));
        stage("write-raw-endpoints");
        try (var writer = Files.newBufferedWriter(output.resolve("raw-par.tsv"))) {
            for (var path : paths) {
                var query = sourceNumbers.get(path.getSource());
                var object = targetNumbers.get(path.getTarget());
                if (query == null || object == null) throw new IOException("PAR emitted non-client endpoint");
                writePair(writer, query, object);
            }
        }
        metric("raw-par-pairs", paths.size());
        return paths.size();
    }

    private static void addLoops(InputGraph<Integer, TerminalInputLabel> graph, TerminalInputLabel[] labels,
                                 Map<Integer, Mask> expected, int vertex, boolean open, BitSet sites) {
        if (expected != null && expected.putIfAbsent(vertex, new Mask(open, sites)) != null) {
            throw new IllegalStateException("duplicate boundary port " + vertex);
        }
        if (graph instanceof CallLoopInputGraph packed) {
            packed.addCallLoops(vertex, open, sites);
        } else {
            for (int site = sites.nextSetBit(0); site >= 0; site = sites.nextSetBit(site + 1)) {
                graph.addEdge(vertex, terminal(labels, site * 2 + (open ? 0 : 1)), vertex);
            }
        }
    }

    /** Canonical full input audit, outside timing runs. Checks every expanded or masked label. */
    private static String audit(InputGraph<Integer, TerminalInputLabel> graph,
                                Map<Integer, Integer> sources, Map<Integer, Integer> targets,
                                Map<Integer, Mask> expected, long ordinary, long loops) throws Exception {
        var digest = MessageDigest.getInstance("SHA-256");
        long auditedOrdinary = 0, auditedLoops = 0;
        var edgeOrder = Comparator.comparing(Edge<Integer, TerminalInputLabel>::getTargetVertex)
            .thenComparing(edge -> edge.getLabel().toString());
        try (var out = new DataOutputStream(new DigestOutputStream(OutputStream.nullOutputStream(), digest))) {
            for (var endpoints : java.util.List.of(sources, targets)) {
                out.writeInt(endpoints.size());
                for (var pair : new TreeMap<>(endpoints).entrySet()) {
                    out.writeInt(pair.getKey());
                    out.writeInt(pair.getValue());
                }
            }
            out.writeInt(graph.getVertices().size());
            for (int from : graph.getVertices().stream().sorted().toList()) {
                out.writeInt(from);
                var port = expected.get(from);
                var opening = new BitSet();
                var closing = new BitSet();
                if (graph instanceof CallLoopInputGraph packed) {
                    opening = packed.callSites(from, true);
                    closing = packed.callSites(from, false);
                }
                var arcs = new ArrayList<Edge<Integer, TerminalInputLabel>>();
                for (var edge : graph.getEdges(from)) {
                    var label = edge.getLabel().toString();
                    if (port == null || edge.getTargetVertex() != from || label.equals("normal")) {
                        arcs.add(edge);
                        continue;
                    }
                    if (graph instanceof CallLoopInputGraph) throw new IOException("packed boundary has physical call loop");
                    BitSet actual;
                    if (label.startsWith("op--")) actual = opening;
                    else if (label.startsWith("cp--")) actual = closing;
                    else throw new IOException("unknown boundary label " + label);
                    int site = Integer.parseInt(label.substring(4));
                    if (actual.get(site)) throw new IOException("duplicated explicit boundary edge " + from + ": " + label);
                    actual.set(site);
                }
                for (boolean open : new boolean[]{true, false}) {
                    var actual = open ? opening : closing;
                    if (port != null && port.open() == open ? !actual.equals(port.sites()) : !actual.isEmpty()) {
                        throw new IOException("different boundary labels at port " + from);
                    }
                    auditedLoops += actual.cardinality();
                    byte[] bits = actual.toByteArray();
                    out.writeInt(bits.length);
                    out.write(bits);
                }
                arcs.sort(edgeOrder);
                auditedOrdinary += arcs.size();
                out.writeInt(arcs.size());
                for (var arc : arcs) {
                    out.writeInt(arc.getTargetVertex());
                    out.writeUTF(arc.getLabel().toString());
                }
            }
        }
        if (auditedOrdinary != ordinary || auditedLoops != loops) throw new IOException("different graph dimensions");
        return HexFormat.of().formatHex(digest.digest());
    }

    private static void compare(Path nativePairs, Path output, long raw) throws IOException {
        var missing = new HashSet<Long>();
        try (var reader = Files.newBufferedReader(nativePairs)) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (!missing.add(pair(line))) throw new IOException("Duplicate native pair");
            }
        }
        int nativeCount = missing.size();
        long matched = 0, parOnly = 0;
        try (var reader = Files.newBufferedReader(output.resolve("raw-par.tsv"));
             var equal = Files.newBufferedWriter(output.resolve("matched.tsv"));
             var extras = Files.newBufferedWriter(output.resolve("par-only.tsv"))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (missing.remove(pair(line))) {
                    equal.write(line);
                    equal.newLine();
                    matched++;
                } else {
                    extras.write(line);
                    extras.newLine();
                    parOnly++;
                }
            }
        }
        if (matched + parOnly != raw || nativeCount != missing.size() + matched) {
            throw new IOException("Invalid pair totals");
        }
        try (var writer = Files.newBufferedWriter(output.resolve("native-only.tsv"))) {
            for (long key : missing) writePair(writer, (int) (key >>> 32), (int) key);
        }
        metric("compared-native-pairs", nativeCount);
        metric("matched-pairs", matched);
        metric("par-only-pairs", parOnly);
        metric("native-only-pairs", missing.size());
    }

    private static void addOrdinaryVertex(InputGraph<Integer, TerminalInputLabel> graph, BitSet present, int id, int limit)
            throws IOException {
        if (id < 0 || id >= limit) throw new IOException("Original vertex outside graph: " + id);
        if (present.get(id)) return;
        present.set(id);
        graph.addVertex(id);
    }

    private static TerminalInputLabel terminal(TerminalInputLabel[] labels, int code) {
        var cached = labels[code];
        if (cached != null) return cached;
        var label = new TerminalInputLabel(new Term<>(((code & 1) == 0 ? "op--" : "cp--") + (code / 2)));
        labels[code] = label;
        return label;
    }

    private static Map<Integer, Integer> readEndpoints(Path path) throws IOException {
        var result = new HashMap<Integer, Integer>();
        var ids = new HashSet<Integer>();
        try (var reader = Files.newBufferedReader(path)) {
            String row;
            while ((row = reader.readLine()) != null) {
                String[] fields = row.split("\t");
                if (fields.length != 4) throw new IOException("Invalid endpoint row " + row);
                int number = Integer.parseInt(fields[1]);
                if (!ids.add(number)) throw new IOException("Duplicate endpoint number " + number);
                if (fields[3].equals("1") && result.put(Integer.parseInt(fields[0]), number) != null) {
                    throw new IOException("Duplicate active graph vertex " + row);
                }
            }
        }
        return result;
    }

    private static long pair(String row) {
        int tab = row.indexOf('\t');
        int query = Integer.parseInt(row, 0, tab, 10);
        int object = Integer.parseInt(row, tab + 1, row.length(), 10);
        return (long) query << 32 | Integer.toUnsignedLong(object);
    }

    private static void writePair(java.io.BufferedWriter writer, int query, int object) throws IOException {
        writer.write(Integer.toString(query));
        writer.write('\t');
        writer.write(Integer.toString(object));
        writer.newLine();
    }

    private static DataInputStream open(Path path) throws IOException {
        return new DataInputStream(new BufferedInputStream(Files.newInputStream(path), 1 << 20));
    }

    private static void stage(String phase) {
        System.out.println("#single-par-solve-stage: " + phase);
        System.out.flush();
    }

    private static void metric(String name, long value) {
        System.out.printf("#single-par-%s: %d%n", name, value);
        System.out.flush();
    }

    private static long elapsed(long started) {
        return (System.nanoTime() - started) / 1_000_000;
    }
}
