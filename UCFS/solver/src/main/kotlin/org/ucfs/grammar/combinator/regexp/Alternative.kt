package org.ucfs.grammar.combinator.regexp

import org.ucfs.rsm.symbol.Term


data class Alternative(
    val left: Regexp,
    val right: Regexp,
) : Regexp {
    // Grammar rules are assembled as (((a | b) | c) | ...). RSM construction
    // tests nullability and uses the rule as a HashMap key before taking any
    // derivative. Walk the left spine without a JVM frame per alternative.
    private inline fun <T> foldLeftSpine(first: (Regexp) -> T, combine: (T, Regexp) -> T): T {
        if (left !is Alternative) return combine(first(left), right)
        val pending = ArrayDeque<Regexp>()
        var node: Regexp = this
        while (node is Alternative) {
            pending.addLast(node.right)
            node = node.left
        }
        var result = first(node)
        while (pending.isNotEmpty()) result = combine(result, pending.removeLast())
        return result
    }

    override fun acceptEpsilon(): Boolean = foldLeftSpine({ it.acceptEpsilon() }) { nullable, next ->
        nullable || next.acceptEpsilon()
    }

    // Same 31 * left + right hash as the generated data class implementation.
    override fun hashCode(): Int = foldLeftSpine({ it.hashCode() }) { hash, next ->
        31 * hash + next.hashCode()
    }

    companion object {
        fun makeAlternative(left: Regexp, right: Regexp): Regexp {
            if (left is Empty) return right
            if (right is Empty) return left

            if (left is Alternative && (right == left.left || right == left.right)) {
                return left
            }
            if (right is Alternative && (left == right.left || left == right.right)) {
                return right
            }
            return if (left == right) left else Alternative(left, right)
        }
    }

    override fun derive(symbol: DerivedSymbol): Regexp {
        return makeAlternative(left.derive(symbol), right.derive(symbol))
    }

}

infix fun Regexp.or(other: Regexp): Regexp = Alternative.makeAlternative(left = this, other)

fun Option(exp: Regexp) = Alternative.makeAlternative(Epsilon, exp)