package org.cfl_idr_with_gll.grammar

import org.cfl_idr_with_gll.CallBoundary
import org.cfl_idr_with_gll.terminal.ITerminalFormat
import org.cfl_idr_with_gll.terminal.ITerminalFormat.BracketType
import org.ucfs.grammar.combinator.Grammar
import org.ucfs.grammar.combinator.regexp.Epsilon
import org.ucfs.grammar.combinator.regexp.Nt
import org.ucfs.grammar.combinator.regexp.Regexp
import org.ucfs.grammar.combinator.regexp.or
import org.ucfs.grammar.combinator.regexp.times
import org.ucfs.rsm.symbol.Term

/**
 * PAR with partial call boundaries. Factor D (return D)* (call D)* into
 * individual balanced blocks Z, so paths meeting after a block share
 * the rest of the parse. Subscripts count field steps modulo two.
 */
internal fun partialAlphaGrammar(
	format: ITerminalFormat,
	calls: List<String>,
	fields: List<String>,
	reset: Boolean
): Grammar {
	if (calls.isEmpty()) return dyckAlphaGrammarKParity(format, calls, fields, 1, CallBoundary.PARTIAL, reset)
	return object : Grammar() {
		val S by Nt().asStart()
		val P0 by Nt()
		val P1 by Nt()
		val Q0 by Nt()
		val Q1 by Nt()
		val D0 by Nt()
		val D1 by Nt()
		val Z0 by Nt()
		val Z1 by Nt()
		val Call by Nt()
		val Return by Nt()

		init {
			val opens = mutableListOf<Regexp>()
			val closes = mutableListOf<Regexp>()
			val even = mutableListOf<Regexp>(Term("normal"))
			val odd = mutableListOf<Regexp>()
			for (id in calls) {
				val open = Term(format.generateLabel(BracketType.Parentheses, id, true))
				val close = Term(format.generateLabel(BracketType.Parentheses, id, false))
				opens.add(open)
				closes.add(close)
				even.add(open * D0 * close)
				odd.add(open * D1 * close)
			}
			for (id in fields) {
				odd.add(Term(format.generateLabel(BracketType.Brackets, id, true)))
				odd.add(Term(format.generateLabel(BracketType.Brackets, id, false)))
			}
			Call /= opens.reduce { a, b -> a or b }
			Return /= closes.reduce { a, b -> a or b }
			Z0 /= even.reduce { a, b -> a or b }
			Z1 /= odd.reduce { a, b -> a or b }

			D0 /= Epsilon or Z0 * D0 or Z1 * D1
			D1 /= Z0 * D1 or Z1 * D0
			// Only P allows unmatched returns. After an unmatched call,
			// Q can still take matched pairs via Z but cannot close that call.
			// A reset starts a new P without changing field parity. No D can cross it.
			fun continuation(rule: Regexp, next: Nt): Regexp =
				if (reset) rule or Term("reset") * next else rule
			P0 /= continuation(Epsilon or Z0 * P0 or Z1 * P1 or Return * P0 or Call * Q0, P0)
			P1 /= continuation(Z0 * P1 or Z1 * P0 or Return * P1 or Call * Q1, P1)
			Q0 /= continuation(Epsilon or Z0 * Q0 or Z1 * Q1 or Call * Q0, P0)
			Q1 /= continuation(Z0 * Q1 or Z1 * Q0 or Call * Q1, P1)
			S /= P0
		}
	}
}
