package org.cfl_idr_with_gll.grammar

import org.ucfs.grammar.combinator.regexp.Nt
import org.ucfs.grammar.combinator.regexp.Regexp
import org.ucfs.grammar.combinator.regexp.or
import org.ucfs.grammar.combinator.regexp.times
import org.ucfs.rsm.symbol.Term

internal fun isTransfer(label: String) = label == "pass" || label == "put" || label == "take"

internal data class PartialLabels(val reset: Boolean = false, val transfer: Boolean = false) {
	// Only the outer start rule consumes a transfer. In particular, beta's
	// recursive field production must refer to the segment, never to the start.
	fun startRule(segment: Nt, start: Nt): Regexp {
		if (!transfer) return segment
		return segment or (segment * Term("pass") * start) or
			(segment * Term("put") * Term("take") * start)
	}
}
