package qilin.ucfs

import driver.Main
import driver.PTAFactory
import driver.PTAOption
import driver.PTAPattern
import qilin.core.PTA
import qilin.core.PTAScene
import qilin.pta.PTAConfig
import soot.options.Options

/**
 * Drives Qilin from Kotlin: parse Qilin CLI options, set up Soot once, then run the
 * context-insensitive core analysis (Spark, `-pta=insens`) for a main class.
 *
 * Qilin keeps global singletons (PTAConfig, PTAScene, Soot Scene), so one session per JVM
 * application path; [runSpark] may be called for several main classes of that path
 * (the same pattern as `qilin.test.util.JunitTests`).
 */
object QilinSession {
    private var setUpFor: List<String>? = null

    /** Parses Qilin options (same syntax as `driver.Main`) and loads classes into Soot. */
    fun setUp(args: List<String>) {
        if (setUpFor == args) return
        check(setUpFor == null) { "Qilin/Soot are global singletons: one setUp per JVM (was $setUpFor)" }
        PTAOption().parseCommandLine(args.toTypedArray())
        Main.setupSoot()
        setUpFor = args
    }

    /**
     * Runs another Qilin analysis ([pattern], e.g. `2c`) on the current main class after a scene reset, as the Qilin
     * JUnit tests do between runs. Nodes of an earlier analysis stay valid as objects but belong to its own PAG.
     */
    fun runPattern(pattern: String): PTA {
        checkNotNull(setUpFor) { "call setUp first" }
        PTAScene.junitReset()
        val p = PTAPattern(pattern)
        PTAConfig.v().ptaConfig.ptaPattern = p
        PTAConfig.v().ptaConfig.ptaName = p.toString()
        val pta = PTAFactory.createPTA(p)
        pta.pureRun()
        return pta
    }

    /** Runs Spark (`insens`) on [mainClass] and returns the solved analysis. */
    fun runSpark(mainClass: String? = null): PTA {
        checkNotNull(setUpFor) { "call setUp first" }
        if (mainClass != null) {
            PTAScene.junitReset()
            PTAConfig.v().appConfig.MAIN_CLASS = mainClass
            Options.v().set_main_class(mainClass)
            PTAScene.v().setMainClass(PTAScene.v().getSootClass(mainClass))
        }
        return runOwn("insens")
    }

    /**
     * Runs Qilin's analysis [pattern] (e.g. `1c`, `s-2c`, `2o`; context debloating `-cd -cda …` comes from the Qilin options)
     * on the scene as set up, without a reset (Kotlin study K3: the analysis is run instead of Spark).
     */
    fun runOwn(pattern: String): PTA {
        checkNotNull(setUpFor) { "call setUp first" }
        val p = PTAPattern(pattern)
        PTAConfig.v().ptaConfig.ptaPattern = p
        PTAConfig.v().ptaConfig.ptaName = p.toString()
        val pta = PTAFactory.createPTA(p)
        pta.pureRun()
        // with context debloating (-cd) the analysis is a DebloatedPTA: it delegates points-to queries to the analysis it wraps,
        // but its own reachable methods and call graph stay empty, so the dump reads the wrapped analysis
        return (pta as? qilin.pta.tools.DebloatedPTA)?.let { d ->
            qilin.pta.tools.DebloatedPTA::class.java.getDeclaredField("basePTA").apply { isAccessible = true }.get(d) as PTA
        } ?: pta
    }
}
