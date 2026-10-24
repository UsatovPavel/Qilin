package qilin.ucfs

import org.ucfs.descriptors.Descriptor
import org.ucfs.descriptors.DescriptorsStorage
import org.ucfs.parser.Gll
import org.ucfs.sppf.SppfStorage

/**
 * Where GLL spends its work for a given RSM design (M13): handled descriptors per RSM state role, GSS nodes per
 * nonterminal, GSS edges, popped results and SPPF range nodes. Read by reflection after parse(); UCFS is not changed.
 * Printed as `PROFILE ...` lines.
 */
object RsmProfile {
    fun report(gll: Gll<Int, *>, d: RsmDesign) {
        val ctx = gll.ctx
        val hf = DescriptorsStorage::class.java.getDeclaredField("handledDescriptors").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val handled = hf.get(ctx.descriptors) as Set<Descriptor<Int>>
        val byRole = HashMap<String, Long>()
        for (desc in handled) byRole.merge(d.role[desc.rsmState] ?: desc.rsmState.id, 1L, Long::plus)
        val gssByNt = HashMap<String, Long>()
        var gssEdges = 0L; var popped = 0L
        for (n in ctx.gss.nodes.keys) {
            val nt = (n.rsm.nonterminal.name ?: "?").substringBefore('_')
            gssByNt.merge(nt, 1L, Long::plus)
            gssEdges += n.outgoingEdges.size; popped += n.popped.size
        }
        val sf = SppfStorage::class.java.getDeclaredField("createdSppfNodes").apply { isAccessible = true }
        val sppf = (sf.get(ctx.sppfStorage) as Map<*, *>).size
        println("PROFILE descriptors=${handled.size} gssNodes=${ctx.gss.nodes.size} gssEdges=$gssEdges popped=$popped sppfNodes=$sppf rsmStates=${d.states}")
        for ((r, c) in byRole.entries.sortedByDescending { it.value }) println("PROFILE-STATE $r $c")
        for ((nt, c) in gssByNt.entries.sortedByDescending { it.value }) println("PROFILE-GSS $nt $c")
        System.out.flush()
    }
}
