package correctness

import org.cfl_idr_with_gll.CallBoundary
import org.cfl_idr_with_gll.QueryPhase
import org.cfl_idr_with_gll.QuerySummary
import org.ucfs.input.InputGraph
import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

private typealias Link = Triple<Int, String, Int>

class AlphaOwnersTest {
    private fun graph(links: List<Link>) = InputGraph<Int, TerminalInputLabel>().apply {
        for ((u, label, v) in links) {
            addVertex(u)
            addVertex(v)
            addEdge(u, TerminalInputLabel(Term(label)), v)
        }
    }

    private fun support(s: QuerySummary) = s.graph.edges.flatMap { (v, row) ->
        row.map { Link(v, it.label.toString(), it.targetVertex) }
    }.groupingBy { it }.eachCount()

    private fun checkCut(links: List<Link>, cut: Set<Link>, ends: Set<Int>? = null) {
        // Keep an independent clean group with duplicate roots and two neutral extensions.
        val before = links + listOf(Link(20, "normal", 22), Link(21, "normal", 22),
            Link(22, "normal", 23), Link(23, "normal", 24))
        val targets = ends ?: before.map { it.third }.toSet()
        fun alpha() = QueryPhase(setOf(0, 1, 20, 21), targets, true, CallBoundary.PARTIAL, null)
        val session = alpha()
        session.parse(graph(before))
        val old = session.parse(graph(before))
        val after = support(old).keys.filterNot { it in cut }
        // Exercise the first update after a split, too.
        for (next in listOf(after, after.dropLast(1))) {
            val expected = alpha().parse(graph(next))
            val actual = session.parse(graph(next))
            assertEquals(expected.paths, actual.paths, "cut=$cut")
            assertEquals(expected.graph.vertices, actual.graph.vertices)
            assertEquals(support(expected), support(actual), "cut=$cut")
        }
    }

    @Test
    fun bothParitiesAndResetAcrossAnOddCycle() {
        val links = listOf(Link(0, "normal", 2), Link(1, "ob--x", 2), Link(2, "op--a", 3),
            Link(3, "reset", 4), Link(4, "cp--b", 5), Link(5, "normal", 2),
            Link(5, "cb--x", 6), Link(5, "normal", 7))
        for (drop in links.drop(2)) {
            checkCut(links, setOf(drop))
            checkCut(links, setOf(drop), setOf(6, 7, 24))
        }
    }

    @Test
    fun removingTheLastMateAlsoRemovesItsPartner() {
        val links = listOf(Link(0, "ob--f", 2), Link(2, "cb--f", 3),
            Link(1, "normal", 4), Link(4, "normal", 3))
        checkCut(links, setOf(links[1]))
    }

    @Test
    fun newEquivalentStartsAndAlternativePathsWithTheSameTarget() {
        val links = listOf(Link(0, "normal", 2), Link(1, "normal", 2), Link(0, "normal", 3),
            Link(2, "normal", 4), Link(3, "normal", 4), Link(3, "normal", 3))
        checkCut(links, setOf(links[2]), setOf(4, 24))
    }

    @Test
    fun deletingAnExitCannotPreserveADeadOddCycle() {
        val links = listOf(Link(0, "ob--x", 2), Link(2, "normal", 3), Link(3, "normal", 2),
            Link(3, "cb--x", 4), Link(1, "ob--x", 5), Link(5, "cb--x", 6))
        checkCut(links, setOf(links[3]))
        checkCut(links + Link(4, "normal", 0), setOf(links[3]))
    }

    @Test
    fun deletionMaskBoundaryAndFallback() {
        val links = (100..170).map { Link(0, "normal", it) }
        for (count in listOf(63, 64, 65)) checkCut(links, links.take(count).toSet())
    }

    @Test
    fun generatedCutsMatchNewForests() {
        val labels = listOf("normal", "reset", "op--a", "cp--a", "cp--b", "ob--x", "cb--x")
        repeat(100) { seed ->
            val random = Random(seed)
            val links = listOf(Link(0, "normal", 2), Link(1, "normal", 3)) +
                List(12) { Link(random.nextInt(2, 8), labels.random(random), random.nextInt(2, 8)) }
            checkCut(links, links.drop(2).shuffled(random).take(2).toSet())
        }
    }
}
