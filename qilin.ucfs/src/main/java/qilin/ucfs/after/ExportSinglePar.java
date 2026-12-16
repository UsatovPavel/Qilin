package qilin.ucfs.after;

import driver.Main;
import driver.PTAFactory;
import driver.PTAOption;

import qilin.pta.PTAConfig;
import qilin.ucfs.after.ContextualIdr.Arc;

import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Set;

public class ExportSinglePar {
    private static final int MAGIC = 0x53504731;
    private static final int NORMAL = -1;
    private static final int RESET = -2;

    public static void main(String[] args) throws IOException {
        var dir = Path.of(args[0]);
        Files.createDirectory(dir);
        new PTAOption().parseCommandLine(Arrays.copyOfRange(args, 1, args.length));
        Main.setupSoot();
        var pta = PTAFactory.createPTA(PTAConfig.v().getPtaConfig().ptaPattern);
        pta.getPag().enableContextualTransferTrace();
        long started = System.nanoTime();
        pta.run();
        metric("native-ms", elapsed(started));

        started = System.nanoTime();
        var snapshot = ContextualIdr.export(pta, true);
        metric("snapshot-ms", elapsed(started));
        snapshot.getCounters().forEach((key, value) -> metric("raw-" + key, value));
        var all = snapshot.getArcs();
        var queries = snapshot.getQueries();
        var objects = snapshot.getObjects();
        int n = snapshot.getVertices().length;
        stage("plain-reachability");
        var fromObjects = new Adjacency(n, all, false).reachable(objects.keySet());
        var toQueries = new Adjacency(n, all, true).reachable(queries.keySet());
        fromObjects.and(toQueries);
        metric("retained-vertices", fromObjects.cardinality());

        stage("export-physical-graph");
        var denseSites = new int[snapshot.getCounters().get("contextual-call-labels")];
        Arrays.fill(denseSites, -1);
        var opens = new BitSet();
        var closes = new BitSet();
        int retained = 0, resetArcs = 0, nextSite = 0;
        var graph = dir.resolve("graph.bin");
        try (var stream =
                new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(graph)))) {
            stream.writeInt(MAGIC);
            stream.writeInt(n);
            stream.writeInt(0); // Retained arc count is finalized after the stream closes.
            stream.writeInt(0); // Number of densely re-labelled physical call symbols.
            for (Arc arc : all) {
                if (!fromObjects.get(arc.getFrom()) || !fromObjects.get(arc.getTo())) continue;
                String label = arc.getLabel();
                int code;
                if (label.equals("normal")) {
                    code = NORMAL;
                } else if (label.equals("contextual-call-reset")) {
                    code = RESET;
                    resetArcs++;
                } else {
                    if (!label.startsWith("op--") && !label.startsWith("cp--")) {
                        throw new IOException("Unknown physical label " + label);
                    }
                    int idx = Integer.parseInt(label, 4, label.length(), 10);
                    if (denseSites[idx] < 0) denseSites[idx] = nextSite++;
                    int site = denseSites[idx];
                    boolean open = label.charAt(0) == 'o';
                    if (open) opens.set(site);
                    else closes.set(site);
                    code = Math.addExact(Math.multiplyExact(site, 2), open ? 0 : 1);
                }
                stream.writeInt(arc.getFrom());
                stream.writeInt(arc.getTo());
                stream.writeInt(code);
                retained++;
            }
        }
        try (var header = new RandomAccessFile(graph.toFile(), "rw")) {
            header.seek(8);
            header.writeInt(retained);
            header.writeInt(nextSite);
        }
        var both = (BitSet) opens.clone();
        both.and(closes);
        metric("retained-arcs", retained);
        metric("retained-reset-arcs", resetArcs);
        metric("retained-call-labels", nextSite);
        metric("retained-open-only-labels", opens.cardinality() - both.cardinality());
        metric("retained-close-only-labels", closes.cardinality() - both.cardinality());
        metric("retained-bidirectional-labels", both.cardinality());

        stage("export-endpoints");
        long nativePairs = 0, activeQueries = 0, activeObjects = 0;
        try (var queryFile = Files.newBufferedWriter(dir.resolve("queries.tsv"));
                var objectFile = Files.newBufferedWriter(dir.resolve("objects.tsv"));
                var pairFile = Files.newBufferedWriter(dir.resolve("native-pairs.tsv"))) {
            for (var entry : queries.entrySet()) {
                var v = entry.getValue();
                boolean active = fromObjects.get(entry.getKey());
                if (active) activeQueries++;
                queryFile.write(
                        entry.getKey()
                                + "\t"
                                + v.getNumber()
                                + "\t"
                                + v.base().getNumber()
                                + "\t"
                                + (active ? "1" : "0")
                                + "\n");
                for (var object : pta.reachingObjects(v).toCollection()) {
                    pairFile.write(v.getNumber() + "\t" + object.getNumber() + "\n");
                    nativePairs++;
                }
            }
            for (var entry : objects.entrySet()) {
                var o = entry.getValue();
                boolean active = fromObjects.get(entry.getKey());
                if (active) activeObjects++;
                objectFile.write(
                        entry.getKey()
                                + "\t"
                                + o.getNumber()
                                + "\t"
                                + o.base().getNumber()
                                + "\t"
                                + (active ? "1" : "0")
                                + "\n");
            }
        }
        metric("application-query-contexts", queries.size());
        metric("active-query-contexts", activeQueries);
        metric("object-contexts", objects.size());
        metric("active-object-contexts", activeObjects);
        metric("native-pairs", nativePairs);
        metric("export-ms", elapsed(started));
        Files.writeString(dir.resolve("status.txt"), "complete-single-par-export-v1\n");
    }

    /** Ordinary between-reachability includes RESET and does not consult points-to membership. */
    private static final class Adjacency {
        private final int[] offsets;
        private final int[] edges;

        Adjacency(int vertices, Set<Arc> arcs, boolean reverse) {
            offsets = new int[vertices + 1];
            for (Arc arc : arcs) offsets[(reverse ? arc.getTo() : arc.getFrom()) + 1]++;
            for (int v = 1; v < offsets.length; v++) offsets[v] += offsets[v - 1];
            int[] cursor = offsets.clone();
            edges = new int[arcs.size()];
            for (Arc arc : arcs) {
                int from = reverse ? arc.getTo() : arc.getFrom();
                edges[cursor[from]++] = reverse ? arc.getFrom() : arc.getTo();
            }
        }

        BitSet reachable(Set<Integer> initial) {
            var reached = new BitSet(offsets.length - 1);
            int[] queue = new int[offsets.length - 1];
            int tail = 0;
            for (int root : initial) {
                reached.set(root);
                queue[tail++] = root;
            }
            for (int head = 0; head < tail; head++) {
                int v = queue[head];
                for (int i = offsets[v]; i < offsets[v + 1]; i++) {
                    int to = edges[i];
                    if (reached.get(to)) continue;
                    reached.set(to);
                    queue[tail++] = to;
                }
            }
            return reached;
        }
    }

    private static void stage(String stage) {
        System.out.println("#single-par-export-stage: " + stage);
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
