package micro.m00

import kcheck.Check

class Box(var v: Any)

fun main() {
    val a = Any()
    val b = Box(a)
    Check.key("a", a)
    Check.key("bv", b.v)
}
