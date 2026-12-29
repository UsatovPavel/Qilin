package org.cfl_idr_with_gll

import org.ucfs.input.TerminalInputLabel
import org.ucfs.rsm.symbol.Term

/**
 * Only for physical PARTIAL PAR after mate filtering. In beta both signs of a
 * call have the continuation of normal. In single-bit alpha both signs of any
 * field flip the same bit. Keep the representative for the life of this RSM.
 */
internal class PhaseAlphabet private constructor(val field: String?) {
    private val representative = TerminalInputLabel(Term(if (field == null) "normal" else "ob--$field"))

    fun project(label: TerminalInputLabel): TerminalInputLabel {
        val name = (label.terminal as? Term<*>)?.value as? String ?: return label
        val replace = if (field == null) {
            name.startsWith("op--") || name.startsWith("cp--")
        } else {
            name.startsWith("ob--") || name.startsWith("cb--")
        }
        return if (replace) representative else label
    }

    companion object {
        fun fields(names: List<String>) = names.firstOrNull()?.let { PhaseAlphabet(it) }
        fun calls() = PhaseAlphabet(null)
    }
}
