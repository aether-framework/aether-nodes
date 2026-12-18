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

package de.splatgames.aether.nodes.ir.pass;

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.ControlException;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.FatalDiagnosticException;
import de.splatgames.aether.nodes.pipeline.PhaseTiming;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Debug;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * Runs an immutable ordered sequence of mutating passes with analysis invalidation.
 *
 * <h2>Usage</h2>
 * A builder captures every pass name when it is added, then snapshots its configuration at {@link Builder#build()}.
 * Duplicate names and empty pipelines are legal. The same immutable pipeline may run concurrently over distinct units
 * with distinct caches, or over distinct units of one cache.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=passPipelineRun :
 * final AnalysisCache<DemoFunction> analyses = AnalysisCache.create(DemoFunction::name);
 * final PassPipeline<DemoFunction> passes = PassPipeline.<DemoFunction>builder()
 *         .add(new RenumberNothing())
 *         .verifyPreserved(true)
 *         .build();
 * final PassRunResult result = passes.run(function, analyses, diagnostics);
 * return result.completed() ? "COMPLETED:" + result.timings().size() : "FAILED";
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Failure model</h2>
 * Cancellation, budgets and already-reported fatal diagnostics stop the run without {@code AN0551}. An unexpected pass,
 * verifier or preservation-recomputation failure emits {@code AN0551}. Every unsuccessful started pass clears all
 * analyses of its unit because mutation may be partial. {@link VirtualMachineError} and instrumentation-hook failures
 * propagate after the same clearing instead of producing a result.
 *
 * <h2>Preservation verification</h2>
 * Optional verification recomputes every surviving result in an uninstrumented scratch cache and compares it with
 * {@link Objects#equals(Object, Object)}. A mismatch emits {@code AN0552} and drops the entry plus its dependents. A
 * matching real-cache instance is left untouched. Result types therefore need structural equality; identity equality
 * reports every fresh value as changed. Verification is intended for tests and debug builds and is disabled by
 * default because it adds roughly one analysis computation per surviving cached result after every pass.
 *
 * <h2>Performance</h2>
 * Framework overhead per pass consists of one timing, one short-lived context and invalidation proportional to the
 * unit's cached analyses and dependency edges. {@link #forEachUnit(String, Function, PassPipeline, AnalysisCache)} adds
 * linear duplicate-id checking and, with an executor, one task and diagnostics fork per inner unit.
 *
 * @param <U> unit type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Pass
 * @see AnalysisCache
 */
@Debug.Renderer(text = "toString()")
public final class PassPipeline<U> {

    /**
     * Pass descriptors in captured execution order.
     */
    @NotNull
    private final List<PassEntry<U>> passes;

    /**
     * Captured pass names exposed without invoking user code.
     */
    @NotNull
    private final List<String> passNames;

    /**
     * Observer for pass events.
     */
    @NotNull
    private final PassInstrumentation instrumentation;

    /**
     * Whether surviving analyses are recomputed after each pass.
     */
    private final boolean verifyPreserved;

    /**
     * Optional structural verifier run after each normal pass body.
     */
    @Nullable
    private final BiFunction<? super U, Diagnostics, Integer> verifier;

    /**
     * Optional fan-out executor exposed through pass contexts.
     */
    @Nullable
    private final Executor executor;

    /**
     * Snapshots one builder into immutable execution state.
     *
     * @param builder source builder
     */
    private PassPipeline(@NotNull final Builder<U> builder) {
        this.passes = List.copyOf(builder.passes);
        final ArrayList<String> names = new ArrayList<>(this.passes.size());
        for (final PassEntry<U> entry : this.passes) {
            names.add(entry.name);
        }
        this.passNames = List.copyOf(names);
        this.instrumentation = builder.instrumentation;
        this.verifyPreserved = builder.verifyPreserved;
        this.verifier = builder.verifier;
        this.executor = builder.executor;
    }

    /**
     * Creates an empty reusable builder with verification and instrumentation disabled.
     *
     * @param <U> unit type
     * @return a new builder
     */
    @NotNull
    @Contract("-> new")
    public static <U> Builder<U> builder() {
        return new Builder<>();
    }

    /**
     * Creates a pass that runs one inner pipeline over each unit returned from an outer unit.
     *
     * <p>The inner and outer caches must be different objects. Unit ids must be unique within one returned list. The
     * executor comes from the outer pipeline that runs the returned pass, not from {@code inner}. Diagnostics from
     * concurrent units are joined in list order. An inner failure surfaces in both the inner pass diagnostic and an
     * outer {@code AN0551} naming the fan-out pass.
     *
     * @param <M> outer unit type
     * @param <U> inner unit type
     * @param name the non-blank fan-out pass name
     * @param units function returning inner units in deterministic order
     * @param inner immutable inner pipeline
     * @param innerAnalyses cache dedicated to inner units
     * @return a new fan-out pass
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code name} is blank
     */
    @NotNull
    @Contract("_, _, _, _ -> new")
    public static <M, U> Pass<M> forEachUnit(@NotNull final String name,
            @NotNull final Function<? super M, ? extends List<U>> units,
            @NotNull final PassPipeline<U> inner,
            @NotNull final AnalysisCache<U> innerAnalyses) {
        Objects.requireNonNull(name, "name");
        if (name.isBlank()) {
            throw new IllegalArgumentException("pass name must not be blank");
        }
        return new UnitFanOutPass<>(
                name,
                Objects.requireNonNull(units, "units"),
                Objects.requireNonNull(inner, "inner"),
                Objects.requireNonNull(innerAnalyses, "innerAnalyses"));
    }

    /**
     * Runs every configured pass without cooperative cancellation.
     *
     * @param unit the mutable unit
     * @param analyses the unit analysis cache
     * @param diagnostics the open diagnostics collector
     * @return the immutable terminal result
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if {@code diagnostics} is finished
     * @throws VirtualMachineError if a pass or hook raises one
     */
    @NotNull
    @Blocking
    public PassRunResult run(@NotNull final U unit,
            @NotNull final AnalysisCache<U> analyses,
            @NotNull final Diagnostics diagnostics) {
        return this.run(unit, analyses, diagnostics, Cancellation.NONE);
    }

    /**
     * Runs every configured pass with cooperative cancellation checked before each pass.
     *
     * <p>The supplied collector remains open; callers choose when to snapshot or finish it. A collector already
     * finished is rejected before any pass or cancellation check. An empty pipeline completes without checking the
     * token and does not touch the cache.
     *
     * @param unit the mutable unit
     * @param analyses the unit analysis cache
     * @param diagnostics the open diagnostics collector
     * @param cancellation the cooperative token
     * @return the immutable terminal result
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if {@code diagnostics} is finished
     * @throws VirtualMachineError if a pass or hook raises one
     */
    @NotNull
    @Blocking
    public PassRunResult run(@NotNull final U unit,
            @NotNull final AnalysisCache<U> analyses,
            @NotNull final Diagnostics diagnostics,
            @NotNull final Cancellation cancellation) {
        return this.runNested(unit, analyses, diagnostics, cancellation, null, null);
    }

    /**
     * Returns the number of pass invocations in one complete run.
     *
     * @return the non-negative pass count
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int passCount() {
        return this.passes.size();
    }

    /**
     * Returns captured pass names in execution order, including duplicates.
     *
     * @return the immutable ordered name list
     */
    @NotNull
    @Unmodifiable
    public List<String> passNames() {
        return this.passNames;
    }

    /**
     * Returns a bounded configuration summary without invoking user code.
     *
     * @return the pass count and preservation-verification setting
     */
    @NotNull
    @Override
    public String toString() {
        return "PassPipeline[passes=" + this.passes.size()
                + ", verifyPreserved=" + this.verifyPreserved + "]";
    }

    /**
     * Runs an inner pipeline with access to the enclosing fan-out unit's cache snapshot.
     *
     * @param unit inner unit
     * @param analyses inner cache
     * @param diagnostics inner diagnostics collector
     * @param cancellation linked fan-out token
     * @param outerAnalyses outer cache, or {@code null}
     * @param outerUnit outer unit, or {@code null}
     * @return the terminal result
     * @throws NullPointerException if a non-nullable argument is {@code null}
     * @throws IllegalStateException if {@code diagnostics} is finished
     */
    @NotNull
    PassRunResult runNested(@NotNull final U unit,
            @NotNull final AnalysisCache<U> analyses,
            @NotNull final Diagnostics diagnostics,
            @NotNull final Cancellation cancellation,
            @Nullable final AnalysisCache<?> outerAnalyses,
            @Nullable final Object outerUnit) {
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(analyses, "analyses");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(cancellation, "cancellation");
        if (diagnostics.isFinished()) {
            throw new IllegalStateException("the supplied diagnostic collector is already finished");
        }
        try {
            return this.execute(unit, analyses, diagnostics, cancellation, outerAnalyses, outerUnit);
        } catch (final Throwable thrown) {
            analyses.clear(unit);
            throw asUnchecked(thrown);
        }
    }

    /**
     * Executes the ordered pass loop after boundary validation.
     *
     * @param unit mutable unit
     * @param analyses active cache
     * @param diagnostics open collector
     * @param cancellation run token
     * @param outerAnalyses optional outer cache
     * @param outerUnit optional outer unit
     * @return the terminal result
     * @throws IllegalStateException if a pass or verifier violates its return contract
     */
    @NotNull
    private PassRunResult execute(@NotNull final U unit,
            @NotNull final AnalysisCache<U> analyses,
            @NotNull final Diagnostics diagnostics,
            @NotNull final Cancellation cancellation,
            @Nullable final AnalysisCache<?> outerAnalyses,
            @Nullable final Object outerUnit) {
        final ArrayList<PhaseTiming> timings = new ArrayList<>(this.passes.size());
        for (final PassEntry<U> entry : this.passes) {
            try {
                cancellation.checkCancelled();
            } catch (final CancelledException cancelled) {
                analyses.clear(unit);
                return new PassRunResult(false, true, entry.name, cancelled, timings);
            }

            this.instrumentation.beforePass(entry.name, unit);
            final RunPassContext<U> context = new RunPassContext<>(
                    analyses, diagnostics, cancellation, this.executor,
                    outerAnalyses, outerUnit, entry.name);
            final long started = System.nanoTime();
            final PreservedAnalyses preserved;
            try {
                preserved = invokePass(entry, context, unit);
            } catch (final Throwable thrown) {
                timings.add(new PhaseTiming(entry.name, System.nanoTime() - started, 0));
                return this.handleFailure(entry.name, unit, analyses, diagnostics, thrown, timings);
            }
            final long nanos = System.nanoTime() - started;
            timings.add(new PhaseTiming(entry.name, nanos, 0));
            this.instrumentation.afterPass(entry.name, unit, nanos, preserved);

            try {
                if (this.verifier != null) {
                    final Integer count = this.verifier.apply(unit, diagnostics);
                    if (count == null) {
                        throw new IllegalStateException("the verifier of pass " + entry.name + " returned null");
                    }
                    if (count < 0) {
                        throw new IllegalStateException("the verifier of pass " + entry.name
                                + " returned a negative count: " + count);
                    }
                    if (count > 0) {
                        analyses.clear(unit);
                        return new PassRunResult(false, false, entry.name, null, timings);
                    }
                }
                analyses.invalidate(unit, preserved);
                if (this.verifyPreserved) {
                    this.verifyPreserved(entry.name, unit, analyses, diagnostics, cancellation);
                }
            } catch (final Throwable thrown) {
                return this.handleFailure(entry.name, unit, analyses, diagnostics, thrown, timings);
            }
        }
        return new PassRunResult(true, false, null, null, timings);
    }

    /**
     * Invokes one pass body and invalidates its context before any failure handling runs.
     *
     * @param <U> unit type
     * @param entry captured pass descriptor
     * @param context active pass context
     * @param unit mutable unit
     * @return the non-null preservation claim
     * @throws IllegalStateException if the pass returns {@code null}
     */
    @NotNull
    private static <U> PreservedAnalyses invokePass(@NotNull final PassEntry<U> entry,
            @NotNull final RunPassContext<U> context,
            @NotNull final U unit) {
        try {
            final PreservedAnalyses returned = entry.pass.run(context, unit);
            if (returned == null) {
                throw new IllegalStateException("pass " + entry.name + " returned null");
            }
            return returned;
        } finally {
            context.invalidate();
        }
    }

    /**
     * Converts one abrupt pass-related exit to a result and required diagnostic.
     *
     * @param pass current captured pass name
     * @param unit unit whose cache is cleared
     * @param analyses active cache
     * @param diagnostics open collector
     * @param failure original failure
     * @param timings started-pass timings
     * @return a non-completed terminal result
     */
    @NotNull
    private PassRunResult handleFailure(@NotNull final String pass,
            @NotNull final U unit,
            @NotNull final AnalysisCache<U> analyses,
            @NotNull final Diagnostics diagnostics,
            @NotNull final Throwable failure,
            @NotNull final List<PhaseTiming> timings) {
        analyses.clear(unit);
        if (failure instanceof VirtualMachineError || failure instanceof StackOverflowError) {
            throw asUnchecked(failure);
        }
        if (failure instanceof CancelledException cancelled) {
            this.instrumentation.afterPassFailed(pass, unit, failure);
            return new PassRunResult(false, true, pass, cancelled, timings);
        }
        if (!(failure instanceof ControlException) && !(failure instanceof FatalDiagnosticException)) {
            PassDiagnostics.reportPassFailure(diagnostics, pass, failure);
        }
        this.instrumentation.afterPassFailed(pass, unit, failure);
        return new PassRunResult(false, false, pass, failure, timings);
    }

    /**
     * Recomputes surviving results in one independent scratch cache.
     *
     * @param pass current captured pass name
     * @param unit current mutated unit
     * @param analyses real cache
     * @param diagnostics open collector
     * @param cancellation run token
     */
    private void verifyPreserved(@NotNull final String pass,
            @NotNull final U unit,
            @NotNull final AnalysisCache<U> analyses,
            @NotNull final Diagnostics diagnostics,
            @NotNull final Cancellation cancellation) {
        final List<Analysis<U, ?>> surviving = analyses.cachedAnalyses(unit);
        if (surviving.isEmpty()) {
            return;
        }
        final AnalysisCache<U> scratch = analyses.newScratch();
        for (final Analysis<U, ?> analysis : surviving) {
            final Object cached = analyses.cached(analysis, unit);
            if (cached == null) {
                continue;
            }
            final Object recomputed = scratch.get(analysis, unit, cancellation);
            if (!Objects.equals(cached, recomputed)) {
                final String analysisName = Objects.requireNonNull(
                        analysis.name(), "analysis name used by preservation verification");
                PassDiagnostics.reportPreservedChanged(diagnostics, pass, analysisName);
                analyses.drop(unit, analysis);
            }
        }
    }

    /**
     * Converts callback throwables to the unchecked surface available to pass SPIs.
     *
     * @param failure failure to propagate
     * @return the original runtime exception or a wrapper for an unreachable checked throwable
     * @throws Error when {@code failure} is an error
     */
    @NotNull
    private static RuntimeException asUnchecked(@NotNull final Throwable failure) {
        if (failure instanceof RuntimeException runtime) {
            return runtime;
        }
        if (failure instanceof Error error) {
            throw error;
        }
        return new IllegalStateException("a pass callback threw a checked failure", failure);
    }

    /**
     * Captures one pass object and its name once at builder time.
     *
     * @param <U> unit type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class PassEntry<U> {

        /**
         * User pass implementation.
         */
        @NotNull
        private final Pass<U> pass;

        /**
         * Stable name captured at addition time.
         */
        @NotNull
        private final String name;

        /**
         * Creates one immutable descriptor.
         *
         * @param pass user pass implementation
         * @param name validated captured name
         */
        private PassEntry(@NotNull final Pass<U> pass, @NotNull final String name) {
            this.pass = pass;
            this.name = name;
        }
    }

    /**
     * Builds immutable pass pipelines while remaining reusable after each snapshot.
     *
     * <p>A builder is mutable and confined to one thread. It starts empty, uninstrumented, without an executor or
     * structural verifier and with preservation verification disabled.
     *
     * @param <U> unit type
     * @author Erik Pförtner
     * @since 0.1.0
     * @see PassPipeline#builder()
     */
    @CheckReturnValue
    public static final class Builder<U> {

        /**
         * Mutable descriptors in execution order.
         */
        @NotNull
        private final ArrayList<PassEntry<U>> passes = new ArrayList<>();

        /**
         * Configured observer, defaulting to the shared no-op.
         */
        @NotNull
        private PassInstrumentation instrumentation = NoInstrumentation.INSTANCE;

        /**
         * Whether to recompute every surviving result after every pass.
         */
        private boolean verifyPreserved;

        /**
         * Optional structural verifier.
         */
        @Nullable
        private BiFunction<? super U, Diagnostics, Integer> verifier;

        /**
         * Optional executor exposed to passes and fan-out.
         */
        @Nullable
        private Executor executor;

        /**
         * Creates one empty builder with conservative defaults.
         */
        private Builder() {
        }

        /**
         * Appends one pass and captures its name exactly once.
         *
         * <p>Duplicate names are allowed; timings then contain multiple entries with that name.
         *
         * @param pass the pass to append
         * @return this builder
         * @throws NullPointerException if {@code pass} is {@code null}
         * @throws IllegalStateException if the pass returns a null name
         * @throws IllegalArgumentException if the captured name is blank
         */
        @NotNull
        @Contract("_ -> this")
        public Builder<U> add(@NotNull final Pass<U> pass) {
            Objects.requireNonNull(pass, "pass");
            final String name = pass.name();
            if (name == null) {
                throw new IllegalStateException("pass of type " + simpleTypeName(pass) + " returned a null name");
            }
            if (name.isBlank()) {
                throw new IllegalArgumentException("pass name must not be blank");
            }
            this.passes.add(new PassEntry<>(pass, name));
            return this;
        }

        /**
         * Configures the observer for pass events.
         *
         * <p>Analysis events require creating the analysis cache with the same observer.
         *
         * @param instrumentation the thread-safe observer
         * @return this builder
         * @throws NullPointerException if {@code instrumentation} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder<U> instrumentation(@NotNull final PassInstrumentation instrumentation) {
            this.instrumentation = Objects.requireNonNull(instrumentation, "instrumentation");
            return this;
        }

        /**
         * Enables or disables scratch-cache verification of preservation claims.
         *
         * @param enabled whether every surviving result is recomputed after every pass
         * @return this builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder<U> verifyPreserved(final boolean enabled) {
            this.verifyPreserved = enabled;
            return this;
        }

        /**
         * Configures structural verification after each normally returned pass body.
         *
         * <p>The function reports diagnostics itself and returns their non-negative count. A positive count stops the
         * run before cache invalidation; a null or negative count is treated as a pass failure.
         *
         * @param verifier structural verifier receiving the mutated unit and active collector
         * @return this builder
         * @throws NullPointerException if {@code verifier} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder<U> verifyAfterEachPass(@NotNull final BiFunction<? super U, Diagnostics, Integer> verifier) {
            this.verifier = Objects.requireNonNull(verifier, "verifier");
            return this;
        }

        /**
         * Configures the executor exposed to passes and used by fan-out adaptors.
         *
         * @param executor the executor that may run pass work concurrently
         * @return this builder
         * @throws NullPointerException if {@code executor} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder<U> executor(@NotNull final Executor executor) {
            this.executor = Objects.requireNonNull(executor, "executor");
            return this;
        }

        /**
         * Snapshots the current configuration into an immutable pipeline.
         *
         * <p>The builder remains usable; later additions do not alter the returned pipeline.
         *
         * @return a new immutable pipeline
         */
        @NotNull
        @Contract("-> new")
        public PassPipeline<U> build() {
            return new PassPipeline<>(this);
        }

        /**
         * Returns a useful runtime type label for a pass-name contract failure.
         *
         * @param pass pass implementation
         * @return a non-empty simple or binary class name
         */
        @NotNull
        private static String simpleTypeName(@NotNull final Pass<?> pass) {
            final String simple = pass.getClass().getSimpleName();
            return simple.isEmpty() ? pass.getClass().getName() : simple;
        }
    }
}
