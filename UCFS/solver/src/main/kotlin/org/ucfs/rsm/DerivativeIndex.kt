package org.ucfs.rsm

import org.ucfs.grammar.combinator.regexp.Alternative
import org.ucfs.grammar.combinator.regexp.Concat
import org.ucfs.grammar.combinator.regexp.Many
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
        // A custom leaf can consume symbols it does not declare. Inspect the
        // actual leaves, even when getAlphabet() on a leaf returns an empty set.
        var exact = true
        val todo = ArrayDeque<Regexp>()
        todo.addLast(root)
        while (todo.isNotEmpty()) {
            when (val expr = todo.removeLast()) {
                is Alternative -> {
                    todo.addLast(expr.right)
                    todo.addLast(expr.left)
                }
                is Concat -> {
                    todo.addLast(expr.tail)
                    todo.addLast(expr.head)
                }
                is Many -> todo.addLast(expr.exp)
                is DerivedSymbol -> {
                    if (expr !is Term<*> && expr.javaClass != Nt::class.java) exact = false
                    for (symbol in expr.getAlphabet()) order.putIfAbsent(symbol, order.size)
                }
                else -> Unit
            }
        }
        standard = exact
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
