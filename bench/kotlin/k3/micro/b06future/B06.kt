package k3.b06
import kcheck.Check

import java.util.concurrent.Callable
import java.util.concurrent.Executors

// H2 pair of s06async: an executor and blocking Future.get
fun main() {
    val ex = Executors.newSingleThreadExecutor()
    val o1 = Any() // @o1:java.lang.Object
    val o2 = Any() // @o2:java.lang.Object
    val d1 = ex.submit(Callable<Any> { o1 })
    val d2 = ex.submit(Callable<Any> { o2 })
    val r1 = d1.get()
    val r2 = d2.get()
    Check.key("r1", r1)
    Check.key("r2", r2)
    ex.shutdown()
}
