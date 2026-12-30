## Harness:
 all repositories(Qilin, CFL-IDR, UCFS) merged in one to concentrate development and maintain contracts with CI. 
Each PR remain relate to only one of repos.
## Incremental GLL
Created implementation of Incremental GLL.
Incremental in 2 dimensions:  if drop edges not calculate paths which not depend on this edges
if know about  {B, C, D} to vertex, already calculated {A, B} reachability.  - after calc only {C, D}.
Add some other optimizations. Now not saying about it because end of these optimizations not visible.

## Benchmark problem
If calculate on Farmer - 4s. If calculate in other NJR graphs - OOM/time limit. Most of graph vertexes is from JVM. Choose to bound depth of calls from program JVM methods. Result - on 5 depth limit CFL-IDR count to the end. Will use bounded by depth JVM graph for benchmarks. 

## 