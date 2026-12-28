package org.ucfs.rsm

import org.ucfs.grammar.combinator.regexp.Alternative
import org.ucfs.grammar.combinator.regexp.DerivedSymbol
import org.ucfs.grammar.combinator.regexp.Empty
import org.ucfs.grammar.combinator.regexp.Nt
import org.ucfs.grammar.combinator.regexp.Regexp
import org.ucfs.grammar.combinator.regexp.or
import org.ucfs.rsm.symbol.Term

/**
 * Build only nonempty derivatives. The DSL assembles long lists of productions
 * as (((p1 | p2) | p3) | ...). For a symbol absent from a production the
 * derivative is empty, the identity for alternative. Preserve the exact grouping
 * of right operands and the original alphabet order used to assign RSM IDs.
 */
internal class DerivativeIndex(root: Regexp) {
    private val order = LinkedHashMap<DerivedSymbol, Int>()
    private val standard: Boolean

    init {
        for (piece in pieces(root)) {
            for (symbol in piece.getAlphabet()) order.putIfAbsent(symbol, order.size)
        }
        // A custom DerivedSymbol can override derive to consume other labels.
        standard = order.keys.all { it is Term<*> || it.javaClass == Nt::class.java }
    }

    private fun pieces(root: Regexp): ArrayDeque<Regexp> {
        val parts = ArrayDeque<Regexp>()
        var expr = root
        while (expr is Alternative) {
            parts.addFirst(expr.right)
            expr = expr.left
        }
        parts.addFirst(expr)
        return parts
    }

    fun transitions(expr: Regexp): List<Pair<DerivedSymbol, Regexp>> {
        if (!standard) return order.keys.mapNotNull { symbol ->
            val next = expr.derive(symbol)
            if (next == Empty) null else symbol to next
        }
        val derivatives = HashMap<DerivedSymbol, Regexp>()
        for (piece in pieces(expr)) {
            for (symbol in piece.getAlphabet()) {
                val next = piece.derive(symbol)
                if (next != Empty) derivatives[symbol] = (derivatives[symbol] ?: Empty) or next
            }
        }
        return derivatives.keys.sortedBy(order::getValue).map { it to derivatives.getValue(it) }
    }
}
