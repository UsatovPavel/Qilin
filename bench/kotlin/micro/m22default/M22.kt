package micro.m22
import kcheck.Check

// interface with a body (JVM default method since language version 2.2) and a JRE default method (Comparator.reversed)
interface G { fun get(x: Any): Any = x }

class G1 : G

class G2 : G { override fun get(x: Any): Any = x }

fun main() {
    val o1 = Any() // @o1:java.lang.Object
    val o2 = Any() // @o2:java.lang.Object
    val g1: G = G1()
    val g2: G = G2()
    Check.key("r1", g1.get(o1))
    Check.key("r2", g2.get(o2))
    val l = java.util.ArrayList<String>()
    l.add("a"); l.add("b")
    java.util.Collections.sort(l, Comparator<String> { a, b -> a.compareTo(b) }.reversed())
    println(l)
}
