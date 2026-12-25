import static org.cfl_idr_with_gll.QueryRefinementKt.getQueryMRWithPartialCalls;

import org.ucfs.input.*;
import org.ucfs.rsm.symbol.Term;

import java.nio.file.*;
import java.util.*;

public class PackedPAR {
    static Map<Integer, Integer> endpoints(Path p) throws Exception {
        var r = new HashMap<Integer, Integer>();
        for (String l : Files.readAllLines(p)) {
            var a = l.split("\t");
            if (r.put(Integer.valueOf(a[0]), Integer.valueOf(a[1])) != null)
                throw new IllegalArgumentException(l);
        }
        return r;
    }

    public static void main(String[] args) throws Exception {
        Path d = Path.of(args[0]), out = Files.createDirectory(Path.of(args[1]));
        if (!Files.readString(d.resolve("status.txt")).trim().equals("complete-filtered-partial-calls-v1"))
            throw new IllegalArgumentException("Expected a filtered graph with partial call boundaries");
        var graph = new CallLoopInputGraph();
        var labels = new HashMap<String, TerminalInputLabel>();
        var objects = endpoints(d.resolve("objects.tsv"));
        var queries = endpoints(d.resolve("queries.tsv"));
        long loops = 0, edges = 0;
        try (var f = Files.newBufferedReader(d.resolve("edges.tsv"))) {
            String l;
            while ((l = f.readLine()) != null) {
                var a = l.split("\t");
                int x = Integer.parseInt(a[0]), y = Integer.parseInt(a[2]);
                graph.addVertex(x);
                graph.addVertex(y);
                graph.addEdge(
                        x,
                        labels.computeIfAbsent(a[1], s -> new TerminalInputLabel(new Term<>(s))),
                        y);
                edges++;
            }
        }
        try (var f = Files.newBufferedReader(d.resolve("masks.tsv"))) {
            String l;
            while ((l = f.readLine()) != null) {
                var a = l.split("\t");
                int x = Integer.parseInt(a[0]);
                var sites = BitSet.valueOf(Base64.getDecoder().decode(a[2]));
                boolean open =
                        switch (a[1]) {
                            case "op--" -> true;
                            case "cp--" -> false;
                            default -> throw new IllegalArgumentException(a[1]);
                        };
                if (!graph.callSites(x, open).isEmpty())
                    throw new IllegalArgumentException("duplicate mask at " + x);
                graph.addCallLoops(x, open, sites);
                if (!graph.callSites(x, open).equals(sites))
                    throw new IllegalStateException("loop mask mismatch");
                loops += sites.cardinality();
            }
        }
        long physical = graph.getEdges().values().stream().mapToLong(List::size).sum();
        if (physical != edges
                || objects.isEmpty()
                || queries.isEmpty()
                || !graph.getVertices().containsAll(objects.keySet())
                || !graph.getVertices().containsAll(queries.keySet()))
            throw new IllegalStateException("invalid filtered graph or missing endpoints");
        System.out.printf(
                "V=%d E=%d physical=%d loops=%d objects=%d queries=%d packed=true%n",
                graph.getVertices().size(),
                edges + loops,
                physical,
                loops,
                objects.size(),
                queries.size());
        long start = System.nanoTime();
        var paths =
                getQueryMRWithPartialCalls(
                        graph,
                        objects.keySet(),
                        queries.keySet(),
                        phase ->
                                System.out.printf(
                                        "%s vertices=%d edges=%d roots=%d ms=%d%n",
                                        phase.getPhase(),
                                        phase.getVertices(),
                                        phase.getLogicalEdges(),
                                        phase.getRoots(),
                                        (System.nanoTime() - start) / 1000000));
        System.out.println("PAR ms=" + (System.nanoTime() - start) / 1000000);
        try (var w = Files.newBufferedWriter(out.resolve("pairs.tsv"))) {
            for (var p : paths)
                w.write(
                        Objects.requireNonNull(queries.get(p.getTarget()))
                                + "\t"
                                + Objects.requireNonNull(objects.get(p.getSource()))
                                + "\n");
        }
        Files.writeString(out.resolve("status.txt"), "complete-single-par-v1\n");
    }
}
