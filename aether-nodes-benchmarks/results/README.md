# Benchmark results

This directory holds one JMH JSON file for each recorded run and one summary row per run. The JSON is the source of
truth for scores, errors, units, parameters and confidence intervals; the table highlights only selected comparisons.

## Build and run

From the repository root:

```text
mvn -B -pl aether-nodes-benchmarks -am package -DskipTests
java -jar aether-nodes-benchmarks/target/benchmarks.jar '<regex>' -rf json \
     -rff aether-nodes-benchmarks/results/<yyyy-MM-dd>-<topic>.json
```

Omit `'<regex>'` to run the complete suite. Add `-prof gc` to include allocation rate and normalized bytes per operation.
The default `jmh-result.json` and `cp.txt` names are ignored by Git, so a run intended for comparison must write to a
dated file in this directory.

Scores document observed performance; they never gate a build. A regression greater than 20 percent against the latest
entry for the same benchmark, parameters and comparable machine is reported to the maintainer for investigation.

## Kit benchmarks (provisional, taken under load)

The four 2026-10-01 kit runs are provisional observations from an Intel Core i5-13600K with 20 logical CPUs and
31.2 GiB RAM, Temurin 25.0.3+9 LTS, and Debian 12.11 on Linux 5.15.167.4 WSL2. Other stage builds were using the
machine throughout. The measuring JVMs were pinned to logical CPUs 0-3 and every invocation was bounded independently.
These files are not a baseline for the 20 percent regression rule. They must be re-taken on a quiet machine before the
release with each class's annotated fork, warm-up and measurement settings and without the `-provisional` suffix.

| File | Benchmarks and parameters | Command, load average and environment |
| --- | --- | --- |
| `2026-10-01-kit-jvmsig-provisional.json` | 9 methods, 9 combinations | Intel Core i5-13600K, 20 logical CPUs, 31.2 GiB RAM; Temurin 25.0.3+9 LTS; Debian 12.11 on Linux 5.15.167.4 WSL2. Command: `taskset -c 0-3 timeout 300 java -jar aether-nodes-benchmarks/target/benchmarks.jar 'benchmarks\.kits\.JvmsigBenchmark\.' -f 1 -wi 3 -i 5 -prof gc -rf json -rff aether-nodes-benchmarks/results/2026-10-01-kit-jvmsig-provisional.json`. `/proc/loadavg` before: `29.45 29.57 28.02 8/1199 488577`; after: `24.35 27.81 27.51 18/997 509090`. Other stage builds were using the machine. |
| `2026-10-01-kit-jvmsig-first-call-provisional.json` | 3 methods, 3 combinations, 20 fresh-JVM samples each | Intel Core i5-13600K, 20 logical CPUs, 31.2 GiB RAM; Temurin 25.0.3+9 LTS; Debian 12.11 on Linux 5.15.167.4 WSL2. Command: `taskset -c 0-3 timeout 300 java -jar aether-nodes-benchmarks/target/benchmarks.jar 'benchmarks\.kits\.JvmsigFirstCallBenchmark\.' -rf json -rff aether-nodes-benchmarks/results/2026-10-01-kit-jvmsig-first-call-provisional.json`. `/proc/loadavg` before: `20.59 26.73 27.16 7/1167 520029`; after: `17.56 25.66 26.80 13/950 528537`. Other stage builds were using the machine. |
| `2026-10-01-kit-lines-provisional.json` | 5 methods, 5 combinations; `size=10485760` | Intel Core i5-13600K, 20 logical CPUs, 31.2 GiB RAM; Temurin 25.0.3+9 LTS; Debian 12.11 on Linux 5.15.167.4 WSL2. Command: `taskset -c 0-3 timeout 300 java -jar aether-nodes-benchmarks/target/benchmarks.jar 'benchmarks\.kits\.LinesBenchmark\.' -f 1 -wi 3 -i 5 -prof gc -rf json -rff aether-nodes-benchmarks/results/2026-10-01-kit-lines-provisional.json`. `/proc/loadavg` before: `14.01 24.32 26.34 2/827 531491`; after: `12.20 22.47 25.62 19/1085 539304`. Other stage builds were using the machine. |
| `2026-10-01-kit-config-provisional.json` | 5 methods, 6 combinations; defaults `100000`, `10000`, `128`, `100`, and two lookups | Intel Core i5-13600K, 20 logical CPUs, 31.2 GiB RAM; Temurin 25.0.3+9 LTS; Debian 12.11 on Linux 5.15.167.4 WSL2. Command: `taskset -c 0-3 timeout 300 java -jar aether-nodes-benchmarks/target/benchmarks.jar 'benchmarks\.kits\.ConfigBenchmark\.' -f 1 -wi 3 -i 5 -prof gc -rf json -rff aether-nodes-benchmarks/results/2026-10-01-kit-config-provisional.json`. `/proc/loadavg` before: `12.71 22.24 25.51 13/1110 542786`; after: `20.72 22.96 25.58 36/1347 561545`. Other stage builds were using the machine. |

The line fixture contains 10,485,760 plain, 10,955,182 backslash-continuation and 10,798,708
indentation-continuation UTF-16 units. It yields 828,219 logical lines, of which 78,237 are continued, and 207,169
entries. Reader scores use a prepared line map; an application's first read also pays the separately benchmarked line-map
build. Classification materializes logical-line text during trial setup, so its score excludes that assembly. The last-wins
and unify fixtures resolve to 33,334 and 3,334 leaves. The deferred fixture has 129 leaves, schema validation checks
10,000 entries, and suggestion searches 1,000 candidates.

The error column is JMH's 99.9 percent score error. A row is not usable under load when that error exceeds half its
primary score; no target verdict or ratio is derived from such a row. Every other target row is met under load when its
derived figure satisfies the target and missed under load otherwise.

| Scenario | Recorded score and derived figure | Target | Verdict |
| --- | --- | --- | --- |
| Warm simple signature | 5,758.400 ± 2,964.465 ns/op; 15,176.040 ± 0.020 B/op; error exceeds half the primary score | at most 330 ns and 1.2 KB/op | not usable under load |
| Warm generic signature | 13,687.290 ± 3,134.122 ns/op; 27,911.904 ± 1.632 B/op | at most 530 ns and 1.9 KB/op | missed under load |
| First kit descriptor call in a fresh JVM | mean 86,347.254 ± 24,332.251 us/op; median 82,871.965 us; maximum 156,126.554 us across 20 samples | at most 5 ms | missed under load |
| Descriptor path class loading | `ClassLoadingTest` pins that the descriptor path does not load a generic-signature parser class | no `java.lang.classfile` signature class | met by deterministic test |
| Reader with no continuation | 13.482 ± 7.777 ms/op; error exceeds half the primary score, so no MB/s figure is derived | at least 500 MB/s | not usable under load |
| Backslash reader | 42.860 ± 15.219 ms/op; 255.605 MB/s from 10,955,182 units | at least 300 MB/s | missed under load |
| Classification | 46.531 ± 8.830 ms/op; 225.352 MB/s from 10,485,760 units | at least 150 MB/s | met under load |
| Last-wins resolution of 100,000 definitions | 175,008.222 ± 36,098.496 us/op; 1,750.082 ns/definition | at most 400 ns/definition | missed under load |
| Suggestion hit over 1,000 candidates | 172.092 ± 55.733 us/op | at most 1 ms | met under load |
| Suggestion miss over 1,000 candidates | 385.837 ± 202.481 us/op; error exceeds half the primary score | at most 1 ms | not usable under load |
| JDK warm descriptor reference | 55.405 ± 11.586 ns/op; 160.000 ± 0.001 B/op | reference | usable under load |
| JDK warm generic-signature parser reference | 318.942 ± 71.665 ns/op; 1,072.002 ± 0.001 B/op | reference | usable under load |
| JDK first descriptor call reference | mean 94.486 ± 129.404 us/op; error exceeds half the primary score | reference | not usable under load |

Additional recorded operations put the uncached negative lookup at 30,160.893 ± 13,324.014 ns per invocation, or
7,540.223 ± 3,331.003 ns per each of its four failed lookups, below the 50 us investigation trigger. The imported-name
warm compiler measured 11,355.522 ± 6,101.153 ns/op and its cold-cache counterpart 51,661.665 ± 26,389.081 ns/op; both
are not usable under load. Indentation reading measured 34.576 ± 9.981 ms/op (312.315 MB/s), and joined logical-text
construction measured 67.479 ± 22.321 ms/op (162.349 MB/s). Unify resolution measured 10,812.548 ± 2,906.905 us/op and
the 128-link deferred chain 149.098 ± 36.962 us/op. Exhaustive validation measured 6,145.275 ± 2,882.763 us/op. The
complete scores, confidence data, allocations and iteration values remain unedited in the four JSON files.

Quiet-machine re-takes use the following commands, with no fork, warm-up or iteration overrides:

```text
taskset -c 0-3 timeout 300 java -jar aether-nodes-benchmarks/target/benchmarks.jar \
  'benchmarks\.kits\.JvmsigBenchmark\.' -prof gc -rf json \
  -rff aether-nodes-benchmarks/results/<yyyy-MM-dd>-kit-jvmsig.json
taskset -c 0-3 timeout 300 java -jar aether-nodes-benchmarks/target/benchmarks.jar \
  'benchmarks\.kits\.JvmsigFirstCallBenchmark\.' -rf json \
  -rff aether-nodes-benchmarks/results/<yyyy-MM-dd>-kit-jvmsig-first-call.json
taskset -c 0-3 timeout 300 java -jar aether-nodes-benchmarks/target/benchmarks.jar \
  'benchmarks\.kits\.LinesBenchmark\.' -prof gc -rf json \
  -rff aether-nodes-benchmarks/results/<yyyy-MM-dd>-kit-lines.json
taskset -c 0-3 timeout 300 java -jar aether-nodes-benchmarks/target/benchmarks.jar \
  'benchmarks\.kits\.ConfigBenchmark\.' -prof gc -rf json \
  -rff aether-nodes-benchmarks/results/<yyyy-MM-dd>-kit-config.json
```

## Recorded runs

| File | Date | Benchmarks | Machine | JDK | OS | Notes |
| --- | --- | --- | --- | --- | --- | --- |
| `2026-09-18-core-front-end.json` | 2026-09-18 | 25 methods, 61 parameter combinations | Intel Core i5-13600K, 20 logical CPUs, 31.2 GiB RAM | Temurin 25.0.3+9 LTS | Debian 12 on Linux 5.15.167.4 WSL2 | At 1 MiB, ASCII LF line-map build was 7.8% faster than CRLF and sequential lookup was 13.5% faster than random lookup. Framework integer decoding was 8.4% slower than the JDK region parser; framework floating decoding was 37.1% slower than the allocating JDK baseline. At interval one, direct reservation loop throughput was 7.0 times ordinary-step throughput under comparable compiler visibility. |
| `2026-09-22-json-model.json` | 2026-09-22 | 4 methods, 10 parameter combinations | Intel Core i5-13600K, 20 logical CPUs, 31.2 GiB RAM | Temurin 25.0.3+9 LTS | Debian 12 on Linux 5.15.167.4 WSL2 | Command: `java -jar aether-nodes-benchmarks/target/benchmarks.jar 'json\..*' -f 1 -wi 3 -i 5 -rf json -rff aether-nodes-benchmarks/results/2026-09-22-json-model.json`. Primitive integer writing was 2.9 times faster than boxed writing at 1,000 tokens and 2.8 times faster at 100,000 tokens. |
| `2026-09-24-json-rpc-round-trip.json` | 2026-09-24 | 1 method, 2 parameter combinations | Intel Core i5-13600K, 20 logical CPUs, 31.2 GiB RAM | Temurin 25.0.3+9 LTS | Debian 12 on Linux 5.15.167.4 WSL2 | Command: `java -jar aether-nodes-benchmarks/target/benchmarks.jar RpcRoundTrip -f 1 -wi 3 -i 5 -rf json -rff aether-nodes-benchmarks/results/2026-09-24-json-rpc-round-trip.json`. Eight-request invocations took 2.31 times the concurrency-one time (354.492 versus 153.148 us/op). |
| — (not run) | 2026-09-29 | `PositionBenchmark`, `DidChangeBenchmark` | Shared implementation host | JDK 25 | Linux WSL2 | Not run while the shared machine was busy; deterministic smoke tests passed, and no performance numbers were inferred. |
| — (not run) | 2026-09-30 | `SemanticTokensBenchmark` | Shared implementation host | JDK 25 | Linux WSL2 | Not run while parallel stage builds used the shared machine; the 1,000-token deterministic smoke test passed, and no performance numbers were inferred. |
| — (not run) | 2026-10-01 | `WasmDecodeValidateBenchmark` | Shared implementation host | JDK 25 | Linux WSL2 | Not run while parallel builds used the shared machine; the deterministic 100-function smoke test passed, and no performance numbers were inferred. |
| `2026-10-01-syntax-trees.json` | 2026-10-01 | 35 methods, 62 parameter combinations | Intel Core i5-13600K, 20 logical CPUs, 31.2 GiB RAM | Temurin 25.0.3+9 LTS | Debian 12 on Linux 5.15.167.4 WSL2 | Command: `taskset -c 0-3 timeout 1500 java -jar aether-nodes-benchmarks/target/benchmarks.jar 'benchmarks\.(syntax|tree|format)\.' -f 1 -wi 3 -i 5 -rf json -rff aether-nodes-benchmarks/results/2026-10-01-syntax-trees.json`. Load average was 2.93/14.11/16.91 before and 13.50/16.58/16.57 after. `SAME_LINE`/`FRESH` tree building reached 14.7 MB/s; `SHARED` and `BOUNDED` took 1.21 and 0.83 times `FRESH`, and `ALL_LEADING` took 0.99 times `SAME_LINE`. Retained entries per raw token were 0.000728 repetitive and 0.682 realistic. Arity-7 `element` took 3.18 times arity 8. Pointer resolution and covering-element lookup recorded means of 1,442 and 530 times token lookup, respectively; the high measurement errors make both order-of-magnitude observations. Generic fold took 37.0 and 35.3 times the hand-written switch at heights 10 and 14. Per-node no-op rewriting and dumping grew by 16.9 and 10.5 times from height 10 to 14. Finishing 10,000 edits took 25.5 times one edit, and verified formatting took 2.01 times plain formatting. |

The complete run used the command shown above without a benchmark regex or profiler. There is no preceding comparable
entry, so no regression comparison applies. `Cancellation.NONE` records the lower-bound cost of passing the ubiquitous
no-cancellation token; its monomorphic check can be hoisted by the JIT. Both budget charging loops use the same plain
budget hand-off, so their scores have comparable compiler visibility and measure optimized loops rather than individual
call costs.

A separate `-prof gc` cross-check used the annotated settings for
`LiteralsBenchmark.parseDoubleAether`, `LiteralsBenchmark.parseDoubleJdk` and `SourceTextBenchmark.slice`. Normalized
allocation was 138.25 B/op for framework floating decoding, 114.25 B/op for the JDK substring baseline, 58.66 B/op for
ASCII slices and 99.25 B/op for Unicode-rich slices. The profiler output was observational and is not a second committed
result file.

The syntax-tree run's realistic fixture contained 1,048,590 characters, 269,768 raw tokens, 124,555 descendant tokens,
83,037 nodes and a root of arity 20,836; the repetitive fixture contained 1,049,444 characters and 273,241 raw tokens.
Retained-entry ratios use each auxiliary metric's five `rawData` values, not its summed score. Pointer resolution and
covering-element lookup each scan every direct child along the relevant path or range; their recorded means are 1,442 and
530 times the binary-searching token lookup on the wide file root. Pointer resolution measured 346.5 plus or minus
626.8 us/op, and covering-element lookup measured 127.4 plus or minus 47.1 us/op, so these comparisons show an order of
magnitude rather than a precise ratio. No-op record rewriting and record dumping cost progressively more per node as the
balanced tree grows because active-path `IdentityTable` add/remove churn retains old insertion slots and repeatedly
rehashes them. These are current-code
observations rather than benchmark-suite repairs. No preceding comparable run exists, so no regression comparison
applies.
