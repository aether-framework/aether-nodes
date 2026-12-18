/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.aether.nodes.examples.snippets.core;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.pipeline.PipelineCodes;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.CycleStrategy;
import de.splatgames.aether.nodes.pipeline.query.InputDef;
import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.pipeline.query.QueryCycle;
import de.splatgames.aether.nodes.pipeline.query.QueryCycleException;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;

import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Supplies complete batch-query examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class QuerySnippets {

    /**
     * Recursive memoized Fibonacci definition.
     */
    private static final QueryDef<Integer, Integer> FIB = QueryDef.of("fib", QuerySnippets::fib);

    /**
     * Simple child query used by the fan-out snippet.
     */
    private static final QueryDef<String, Integer> PARSE_FILE = QueryDef.of("parseFile", QuerySnippets::parseFile);

    /**
     * Diagnostic-producing query used by the accumulator snippet.
     */
    private static final QueryDef<String, Integer> CHECK_FILE = QueryDef.of("checkFile", QuerySnippets::checkFile);

    /**
     * Self-recursive definition used by the cycle-report snippet.
     */
    private static final QueryDef<String, Integer> CYCLIC = QueryDef.of("cyclic", QuerySnippets::cyclic);

    /**
     * Input edges for the reachability snippet.
     */
    private static final InputDef<String, List<String>> EDGES = InputDef.of("edges");

    /**
     * Reachability solved by fixpoint iteration over a cyclic graph.
     */
    private static final QueryDef<String, Set<String>> REACHABLE = QueryDef
            .<String, Set<String>>builder("reachable", QuerySnippets::reachable)
            .cycleStrategy(CycleStrategy.fixpoint(node -> Set.of(), QuerySnippets::union))
            .build();

    /**
     * Type size that falls back to zero for a recursive type.
     */
    private static final QueryDef<String, Integer> SIZE_OF = QueryDef
            .<String, Integer>builder("sizeOf", QuerySnippets::sizeOf)
            .cycleStrategy(CycleStrategy.fallback(QuerySnippets::recursiveSize))
            .build();

    /**
     * Example source location attached to converted query diagnostics.
     */
    private static final Span SPAN = Span.of(0, 0, 0);

    /**
     * Prevents construction of the snippet container.
     */
    private QuerySnippets() {
    }

    /**
     * Runs a recursively defined query with memoization.
     *
     * @return {@code 55}
     */
    public static int queryMemoization() {
        // @formatter:off
        // @start region="queryMemoization"
        final QueryEvaluator evaluator = QueryEvaluator.create();
        final int value = evaluator.get(FIB, 10);
        return value;
        // @end
        // @formatter:on
    }

    /**
     * Seeds and reads one fixed input.
     *
     * @return {@code "answer = 42"}
     */
    @NotNull
    public static String queryInputs() {
        // @formatter:off
        // @start region="queryInputs"
        final InputDef<String, String> source = InputDef.of("source");
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(source, "main.cfg", "answer = 42")
                .build();
        return evaluator.inputOrNull(source, "main.cfg");
        // @end
        // @formatter:on
    }

    /**
     * Fans out two child keys and retains key order.
     *
     * @return {@code 10}
     */
    public static int queryForkAll() {
        final QueryDef<String, Integer> combined = QueryDef.of("combined", (context, key) -> {
            // @formatter:off
            // @start region="queryForkAll"
            final List<Integer> values = context.forkAll(PARSE_FILE, List.of("a.cfg", "b.cfg"));
            return values.get(0) + values.get(1);
            // @end
            // @formatter:on
        });
        return QueryEvaluator.create().get(combined, "root");
    }

    /**
     * Reads two roots concurrently through one evaluator.
     *
     * @return {@code 10}
     * @throws Exception if the submitted read cannot complete
     */
    public static int queryConcurrent() throws Exception {
        // @formatter:off
        // @start region="queryConcurrent"
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final QueryEvaluator evaluator = QueryEvaluator.builder().executor(executor).build();
            final Future<Integer> other = executor.submit(() -> evaluator.get(PARSE_FILE, "b.cfg"));
            final int own = evaluator.get(PARSE_FILE, "a.cfg");
            return own + other.get();
        }
        // @end
        // @formatter:on
    }

    /**
     * Collects diagnostics transitively from one computed root.
     *
     * @return {@code 1}
     */
    public static int queryAccumulated() {
        // @formatter:off
        // @start region="queryAccumulated"
        final QueryEvaluator evaluator = QueryEvaluator.create();
        final List<Diagnostic> diagnostics =
                evaluator.accumulated(CHECK_FILE, "main.cfg", Accumulator.DIAGNOSTICS);
        return diagnostics.size();
        // @end
        // @formatter:on
    }

    /**
     * Converts a detected cycle to a structured diagnostic.
     *
     * @return {@code "AN0510"}
     */
    @NotNull
    public static String queryCycleReport() {
        // @formatter:off
        // @start region="queryCycleReport"
        final QueryEvaluator evaluator = QueryEvaluator.create();
        try {
            evaluator.get(CYCLIC, "root");
        } catch (final QueryCycleException exception) {
            final QueryCycle cycle = exception.cycle();
            if (cycle.isCanonicalMember(cycle.head().query(), cycle.head().key())) {
                final Diagnostic diagnostic = cycle.toDiagnostic(SPAN);
                assert diagnostic.code() == PipelineCodes.QUERY_CYCLE;
            }
        }
        // @end
        // @formatter:on
        return PipelineCodes.QUERY_CYCLE.id();
    }

    /**
     * Computes reachability over a cyclic graph by fixpoint iteration.
     *
     * @return the immutable sorted set {@code [a, b, c]}
     */
    @NotNull
    public static Set<String> queryFixpoint() {
        // @formatter:off
        // @start region="queryFixpoint"
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(EDGES, "a", List.of("b"))
                .input(EDGES, "b", List.of("a", "c"))
                .input(EDGES, "c", List.of())
                .build();
        final Set<String> reachable = evaluator.get(REACHABLE, "a");   // [a, b, c]
        // @end
        // @formatter:on
        return reachable;
    }

    /**
     * Recovers a recursive type-size cycle and retains its diagnostic.
     *
     * @return the fallback size {@code 0}
     */
    public static int queryFallback() {
        // @formatter:off
        // @start region="queryFallback"
        final QueryEvaluator evaluator = QueryEvaluator.create();
        final int size = evaluator.get(SIZE_OF, "Node");               // 0: Node contains itself
        final List<Diagnostic> reported = evaluator.accumulated(SIZE_OF, "Node", Accumulator.DIAGNOSTICS);
        assert reported.size() == 1 && reported.getFirst().code() == PipelineCodes.QUERY_CYCLE;
        // @end
        // @formatter:on
        return size;
    }

    /**
     * Computes one Fibonacci value through tracked recursive reads.
     *
     * @param context the active query context
     * @param value the non-negative input
     * @return the Fibonacci value
     */
    @NotNull
    private static Integer fib(@NotNull final QueryContext context, @NotNull final Integer value) {
        return value < 2 ? value : context.get(FIB, value - 1) + context.get(FIB, value - 2);
    }

    /**
     * Returns a file-name length for the fan-out example.
     *
     * @param context the active query context
     * @param name the file name
     * @return the name length
     */
    @NotNull
    private static Integer parseFile(@NotNull final QueryContext context, @NotNull final String name) {
        context.reportUntrackedRead();
        return name.length();
    }

    /**
     * Emits one diagnostic for the accumulator example.
     *
     * @param context the active query context
     * @param name the file name
     * @return the name length
     */
    @NotNull
    @SuppressWarnings("CheckReturnValue")
    private static Integer checkFile(@NotNull final QueryContext context, @NotNull final String name) {
        context.diagnostics().emit(Diagnostic.error(SPAN, "example error"));
        return name.length();
    }

    /**
     * Computes cyclic graph reachability from one node.
     *
     * @param context the active query context
     * @param node the graph node
     * @return an immutable sorted reachable-node set including {@code node}
     */
    @NotNull
    private static Set<String> reachable(@NotNull final QueryContext context, @NotNull final String node) {
        final TreeSet<String> result = new TreeSet<>();
        result.add(node);
        for (final String successor : context.input(EDGES, node)) {
            result.addAll(context.get(REACHABLE, successor));
        }
        return Collections.unmodifiableSortedSet(result);
    }

    /**
     * Returns the immutable sorted union used by fixpoint iteration.
     *
     * @param left the previous assumption
     * @param right the provider result
     * @return the immutable sorted union
     */
    @NotNull
    private static Set<String> union(@NotNull final Set<String> left, @NotNull final Set<String> right) {
        final TreeSet<String> result = new TreeSet<>(left);
        result.addAll(right);
        return Collections.unmodifiableSortedSet(result);
    }

    /**
     * Computes an example recursive type size.
     *
     * @param context the active query context
     * @param type the type name
     * @return the type size
     */
    @NotNull
    private static Integer sizeOf(@NotNull final QueryContext context, @NotNull final String type) {
        return "Node".equals(type) ? 4 + context.get(SIZE_OF, "Node") : 4;
    }

    /**
     * Reports the canonical recursive-size cycle and supplies zero.
     *
     * @param cycle the detected query cycle
     * @param type the recursive type name
     * @param diagnostics the fresh fallback collector
     * @return zero for a recursive type
     */
    @NotNull
    @SuppressWarnings("CheckReturnValue")
    private static Integer recursiveSize(@NotNull final QueryCycle cycle,
                                         @NotNull final String type,
                                         @NotNull final Diagnostics diagnostics) {
        if (cycle.isCanonicalMember(SIZE_OF, type)) {
            diagnostics.emit(cycle.toDiagnostic(SPAN));
        }
        return 0;
    }

    /**
     * Re-enters its own running memo slot.
     *
     * @param context the active query context
     * @param key the cycle key
     * @return no value because the read always raises a cycle exception
     */
    @NotNull
    private static Integer cyclic(@NotNull final QueryContext context, @NotNull final String key) {
        return context.get(CYCLIC, key);
    }
}
