package micro.m03
import kcheck.Check

import java.util.function.Supplier

// SAM conversions to Java interfaces; a Comparator called back by the JRE (Collections.sort -> TimSort/Arrays)
fun main() {
    val o1 = Any() // @o1:java.lang.Object
    val o2 = Any() // @o2:java.lang.Object
    val s1 = Supplier<Any> { o1 }
    val s2 = Supplier<Any> { o2 }
    Check.key("g1", s1.get())
    Check.key("g2", s2.get())
    val l = java.util.ArrayList<String>()
    l.add("b"); l.add("a"); l.add("c")
    java.util.Collections.sort(l, java.util.Comparator<String> { x, y -> x.compareTo(y) })
    println(l)
}
