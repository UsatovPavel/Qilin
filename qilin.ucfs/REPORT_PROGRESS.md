## Note: this is handwritten document, add it to policy files (each machine change show and approved by human)

# Introduction
Static analysys - gain knowledge about program before their launch. 
Task in static analysys: retrieve which objects can be pointed by variable. “Points-to” relation.[2005]
Qilin - existed toolbox to solve this task at Java. How it works: code converted to labeled oriented graph by Soot[2001]. Optional pre-analysys (such as s-), pick one from analysys and solve it. 
UCFS. It is algorithm to solve task at graph, start set of vertixes, end set of vertexes and grammatic. Task - which ends can be reached from starts. Grammatic - which and how labels can be used in path.
CFL-IDR. It implements of algorithms from article what can be fast and with good precision solve points-to analysys task. With context-sensitive - knowing from where method is called/object is accessed. 
Main goal for this science work - integrate UCFS/CFL-IDR into Qilin and bench it against native Qilin analysys. 
Integration provides opportunity to use different grammars for analysis in Qilin. Grammar more high-level abstraction than algorithm or code. 
# Current progress
Current contributions: 
https://github.com/UsatovPavel/Qilin/ (Module UCFS: integration, transform graph to count types in analysis (precisious))
https://github.com/UsatovPavel/cfl-idr-with-gll (optimization: graph preparation support, )
https://github.com/UsatovPavel/UCFS (optimizations, [forward reference])
https://github.com/FormalLanguageConstrainedPathQuerying/UCFS/pull/53 - one of optimization, which provide mode not count SPRF - big structure in UCFS 
## Module UCFS in Qilin
Created this module, see README.md  and [INTEGRATIONS.md](http://integrations.md/) to details. This report not complete document, really need to look in.
This module provides integration. Evaluation provides [link on [FLOW.md](http://flow.md/)] requirements and this[link on place in FLOW.md]  benchmarks
### Context-insensitive
Basic points-to analysys[2005] realizate. Works correctly (same pairs variables-objects) 2-5 times slower than Qilin analysys Spark[link to results in benchmark.md ].
### Context-sensitive
Founded most effective Qilin solution by time in DeCapo bencharks - s-2c analysys. 
s- called preparatory analysys. 2c - main analysys. 
Basic(fastest) analysys from article in experiments - PAR.
PAR solve in microbenchmarks and Farmer correct as s-2c. Other analysis from article shows same pair number results[link].
But at most of programs OOM/ TL. 
# Problem
Sample described in issue[link on issue]
CFL-IDR operates on graph with balanced labeled brackets. But exists cases when variable can point to object, but path between variables in graph Soot not balanced.  
Why - 3 cases: a) variable is static - so going in/out function calls not matter - variable can be accessed in different place. b) start c) end
Case: 
```java
{
var x = new A()
func(x)
}
void func(Object x){
	var b = x;
}
```
to say what b can point to x we must ignore fact what between x and b only open -(func-  and not ).
Currently we solve it with add loops on start and end vertexes and static vertexes. 
This loops represent 99.7% of edges in big graphs( for DeCapo programs). This solution is bottleneck. 
# Optimizations
Currently optimized UCFS to work ~2.5 times  better . [Link to 7 optimization]
Also have optimizations which not works [Link to its]
But it insignificant than  loops overhead.

# Experiments
## Integrate after s-2c
Hypothesis: we have s-2c, which works for programs. How about use  anshttps://github.com/UsatovPavel/cfl-idr-with-gll/pull/1wer (objects what cannot be reachable for variable) of s-2c to bound paths in initial graph. 
Result: -50% of initial vertexes, -80% of loops. But same OOM [link to Benchmarks]
Related PR with CFL-IDR modification for it[link]
## Kotlin application
is more for future works than applicable to our goal. Should not continue.
Hypotesis: Kotlin is backward-compatitible with Java. So we can analys it
Need to modify Qilin for that so task.
Result: context-insensitve success: analysed Clikt, Markdown 15-30 times slower than Spark. Correctly (same pairs).
s-2c have timeout on it. 
[Link to experimental branch with Kotlin experiments]
# Conclusion
Both integrations ready.  
Context-sensitive analysis optimization in progress. Problem in graph not-balanced function calls.
