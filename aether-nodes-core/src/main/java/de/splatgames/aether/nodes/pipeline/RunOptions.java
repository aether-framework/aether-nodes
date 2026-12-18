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

package de.splatgames.aether.nodes.pipeline;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executor;

/**
 * Configures diagnostics, cancellation, execution, seeds, listeners and artifact dumps for one pipeline run.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=pipelineDump :
 * final StringBuilder dumped = new StringBuilder();
 * final PipelineListener listener = new PipelineListener() { };
 * final RunOptions options = RunOptions.defaults()
 *         .withDiagnosticPolicy(DiagnosticPolicy.TESTING)
 *         .withDumpAfter("parse", dumped)
 *         .withListener(listener);
 * final Phase<String, String> parse = Phase.<String, String>of("parse", (context, input) -> input.trim())
 *         .withDumper((artifact, out) -> out.append(artifact));
 * Pipeline.start(parse).run(" source ", options);
 * return dumped.toString();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Ownership and ordering</h2>
 * By default the pipeline creates and finishes a collector using {@link DiagnosticPolicy#DEFAULT}. A collector supplied
 * through {@link #withDiagnostics(Diagnostics)} stays caller-owned and is never finished; the configured diagnostic
 * policy then has no effect. The optional executor is caller-owned, is used only by per-unit phases, and is never shut
 * down. Without an executor, per-unit work runs on the calling thread.
 *
 * <p>Seed and dump registrations preserve first-registration order when their values are replaced. A linear phase may
 * read every configured seed. A graph phase may read declared requirements first and then any configured seed; only
 * seeds declared by the graph appear in a completed {@link ArtifactSet}. Listeners append and may repeat. Before hooks
 * use registration order and after hooks use reverse order.
 *
 * <h2>Thread safety and cost</h2>
 * Instances are immutable and thread-safe when referenced listeners, tokens, collectors, executors, destinations and
 * seed values support the caller's sharing pattern. Each copy retains immutable option-collection snapshots. Listener
 * copies cost O(k), dump copies O(d), seed copies O(s), and {@link #defaults()} returns a shared value.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Pipeline#run(Object, RunOptions)
 * @see PhaseGraph#run(RunOptions)
 */
public final class RunOptions {

    /**
     * Shared immutable option defaults.
     */
    @NotNull
    private static final RunOptions DEFAULTS = new RunOptions(
            null, DiagnosticPolicy.DEFAULT, Cancellation.NONE, List.of(), Map.of(), null, Map.of());

    /**
     * Caller-owned collector, or null when the pipeline creates one.
     */
    @Nullable
    private final Diagnostics diagnostics;

    /**
     * Policy used only when the pipeline creates its collector.
     */
    @NotNull
    private final DiagnosticPolicy diagnosticPolicy;

    /**
     * Cooperative cancellation token checked before phases and units.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Immutable listener registrations in call order.
     */
    @NotNull
    private final List<PipelineListener> listeners;

    /**
     * Immutable insertion-ordered dump targets keyed by phase name.
     */
    @NotNull
    private final Map<String, Appendable> dumps;

    /**
     * Immutable insertion-ordered dump phase names cached for access and validation.
     */
    @NotNull
    private final List<String> dumpedPhases;

    /**
     * Caller-owned executor used only for per-unit fan-out, or null for inline execution.
     */
    @Nullable
    private final Executor executor;

    /**
     * Immutable identity-keyed seed snapshot in first-registration order.
     */
    @NotNull
    private final Map<ArtifactKey<?>, Object> seeds;

    /**
     * Immutable seed-key order cached for access and graph validation.
     */
    @NotNull
    private final List<ArtifactKey<?>> seededKeys;

    /**
     * Stores defensive snapshots of all option collections.
     *
     * @param diagnostics the optional caller-owned collector
     * @param diagnosticPolicy the collector policy
     * @param cancellation the cancellation token
     * @param listeners the listener registrations
     * @param dumps the insertion-ordered dump targets
     * @param executor the optional caller-owned fan-out executor
     * @param seeds the insertion-ordered seed snapshot
     */
    private RunOptions(@Nullable final Diagnostics diagnostics, @NotNull final DiagnosticPolicy diagnosticPolicy,
                       @NotNull final Cancellation cancellation,
                       @NotNull final List<PipelineListener> listeners,
                       @NotNull final Map<String, Appendable> dumps,
                       @Nullable final Executor executor,
                       @NotNull final Map<ArtifactKey<?>, Object> seeds) {
        this.diagnostics = diagnostics;
        this.diagnosticPolicy = diagnosticPolicy;
        this.cancellation = cancellation;
        this.listeners = List.copyOf(listeners);
        this.dumps = Collections.unmodifiableMap(new LinkedHashMap<>(dumps));
        this.dumpedPhases = List.copyOf(this.dumps.keySet());
        this.executor = executor;
        this.seeds = Collections.unmodifiableMap(new LinkedHashMap<>(seeds));
        this.seededKeys = List.copyOf(this.seeds.keySet());
    }

    /**
     * Returns the shared option value with owned diagnostics and no cancellation, listeners, dumps, executor or seeds.
     *
     * @return the same immutable default instance on every call
     */
    @NotNull
    @Contract(pure = true)
    public static RunOptions defaults() {
        return DEFAULTS;
    }

    /**
     * Returns options using a caller-owned diagnostic collector.
     *
     * <p>The pipeline emits into the supplied collector but never finishes it. The result carries a snapshot, which is
     * empty when the collector was configured without retention. {@link #diagnosticPolicy()} is ignored while a
     * supplied collector is present.
     *
     * @param diagnostics the open root collector owned by the caller
     * @return an independent option value
     * @throws NullPointerException if {@code diagnostics} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public RunOptions withDiagnostics(@NotNull final Diagnostics diagnostics) {
        return new RunOptions(Objects.requireNonNull(diagnostics, "diagnostics"), this.diagnosticPolicy,
                this.cancellation, this.listeners, this.dumps, this.executor, this.seeds);
    }

    /**
     * Returns options using a policy when the pipeline creates its diagnostic collector.
     *
     * <p>The setting has no effect while {@link #diagnostics()} is non-null.
     *
     * @param policy the replacement collector policy
     * @return an independent option value
     * @throws NullPointerException if {@code policy} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public RunOptions withDiagnosticPolicy(@NotNull final DiagnosticPolicy policy) {
        return new RunOptions(this.diagnostics, Objects.requireNonNull(policy, "policy"), this.cancellation,
                this.listeners, this.dumps, this.executor, this.seeds);
    }

    /**
     * Returns options using a different cooperative cancellation token.
     *
     * @param cancellation the token checked before phases and exposed through their contexts
     * @return an independent option value
     * @throws NullPointerException if {@code cancellation} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public RunOptions withCancellation(@NotNull final Cancellation cancellation) {
        return new RunOptions(this.diagnostics, this.diagnosticPolicy,
                Objects.requireNonNull(cancellation, "cancellation"), this.listeners, this.dumps,
                this.executor, this.seeds);
    }

    /**
     * Returns options with one listener appended after all existing registrations.
     *
     * <p>Registering the same instance repeatedly creates repeated independent registrations.
     *
     * @param listener the listener to append
     * @return an independent option value
     * @throws NullPointerException if {@code listener} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public RunOptions withListener(@NotNull final PipelineListener listener) {
        Objects.requireNonNull(listener, "listener");
        final List<PipelineListener> copied = new ArrayList<>(this.listeners.size() + 1);
        copied.addAll(this.listeners);
        copied.add(listener);
        return new RunOptions(this.diagnostics, this.diagnosticPolicy, this.cancellation, copied, this.dumps,
                this.executor, this.seeds);
    }

    /**
     * Returns options requesting a dump immediately after one named phase succeeds.
     *
     * <p>A second call for the same phase replaces its destination while preserving its original validation order. The
     * pipeline validates all requested names and dumpers before it creates a collector or starts a phase.
     *
     * @param phase the non-null phase name validated when the run starts
     * @param out the destination left open by the dumper
     * @return an independent option value
     * @throws NullPointerException if {@code phase} or {@code out} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public RunOptions withDumpAfter(@NotNull final String phase, @NotNull final Appendable out) {
        Objects.requireNonNull(phase, "phase");
        Objects.requireNonNull(out, "out");
        final Map<String, Appendable> copied = new LinkedHashMap<>(this.dumps);
        copied.put(phase, out);
        return new RunOptions(this.diagnostics, this.diagnosticPolicy, this.cancellation, this.listeners, copied,
                this.executor, this.seeds);
    }

    /**
     * Returns options using an executor for per-unit phases.
     *
     * <p>The executor is not owned and is never shut down. It may execute commands on the calling thread. Whole-input
     * phases never use it, and graph nodes remain sequential relative to one another.
     *
     * <!-- @formatter:off -->
     * <p>{@snippet lang=java id=pipelineForEach :
     * final Phase<List<String>, List<Integer>> measure =
     *         Phase.forEach("measure", (context, input) -> input.length());
     * try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
     *     final PipelineResult<List<Integer>> result = Pipeline.start(measure).run(
     *             List.of("a", "bbb", "cc"), RunOptions.defaults().withExecutor(executor));
     *     return result.status() + ":" + result.output();
     * }
     * }
     * <!-- @formatter:on -->
     *
     * @param executor the caller-owned executor used for per-unit fan-out
     * @return an independent option value
     * @throws NullPointerException if {@code executor} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public RunOptions withExecutor(@NotNull final Executor executor) {
        return new RunOptions(this.diagnostics, this.diagnosticPolicy, this.cancellation, this.listeners, this.dumps,
                Objects.requireNonNull(executor, "executor"), this.seeds);
    }

    /**
     * Returns options with a typed seed available to phase contexts.
     *
     * <p>A later value for the same key identity replaces the value while retaining the key's first registration
     * position. The existing seed snapshot is copied in O(s) time.
     *
     * <!-- @formatter:off -->
     * <p>{@snippet lang=java id=graphRun :
     * final ArtifactKey<String> source = ArtifactKey.of("source");
     * final ArtifactKey<List<String>> words = ArtifactKey.of("words");
     * final ArtifactKey<Integer> count = ArtifactKey.of("count");
     * final GraphPhase tokenize = GraphPhase.builder("tokenize")
     *         .requires(source)
     *         .produces(words)
     *         .action(context -> context.produce(words, List.of(context.require(source).split("\\s+"))))
     *         .build();
     * final GraphPhase measure = GraphPhase.builder("measure")
     *         .requires(words)
     *         .produces(count)
     *         .action(context -> context.produce(count, context.require(words).size()))
     *         .build();
     * final PhaseGraph graph = PhaseGraph.builder()
     *         .seed(source)
     *         .add(measure)
     *         .add(tokenize)
     *         .build();
     * final PipelineResult<ArtifactSet> result = graph.run(
     *         RunOptions.defaults().withSeed(source, "alpha beta gamma"));
     * final ArtifactSet artifacts = result.outputOrThrow();
     * return artifacts.get(count) + ":"
     *         + artifacts.keys().stream().map(ArtifactKey::name).toList();
     * }
     * <!-- @formatter:on -->
     *
     * @param <T> seed value type
     * @param key the shared seed identity
     * @param value the non-null seed value
     * @return an independent option value
     * @throws NullPointerException if {@code key} or {@code value} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public <T> RunOptions withSeed(@NotNull final ArtifactKey<T> key, @NotNull final T value) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        final Map<ArtifactKey<?>, Object> copied = new LinkedHashMap<>(this.seeds);
        copied.put(key, value);
        return new RunOptions(this.diagnostics, this.diagnosticPolicy, this.cancellation, this.listeners, this.dumps,
                this.executor, copied);
    }

    /**
     * Returns the optional caller-owned collector.
     *
     * @return the supplied collector, or {@code null} when the pipeline owns one
     */
    @Nullable
    @Contract(pure = true)
    public Diagnostics diagnostics() {
        return this.diagnostics;
    }

    /**
     * Returns the policy used to create a pipeline-owned collector.
     *
     * @return the configured policy, ignored when {@link #diagnostics()} is non-null
     */
    @NotNull
    @Contract(pure = true)
    public DiagnosticPolicy diagnosticPolicy() {
        return this.diagnosticPolicy;
    }

    /**
     * Returns the cooperative token selected for the run.
     *
     * @return the configured token, or {@link Cancellation#NONE} by default
     */
    @NotNull
    @Contract(pure = true)
    public Cancellation cancellation() {
        return this.cancellation;
    }

    /**
     * Returns listener registrations in callback order, including repeated identities.
     *
     * @return the pre-built unmodifiable registration list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<PipelineListener> listeners() {
        return this.listeners;
    }

    /**
     * Returns dump phase names in first-registration order.
     *
     * @return the pre-built unmodifiable phase-name list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<String> dumpedPhases() {
        return this.dumpedPhases;
    }

    /**
     * Returns the executor selected for per-unit phases.
     *
     * @return the caller-owned executor, or {@code null} for calling-thread execution
     */
    @Nullable
    @Contract(pure = true)
    public Executor executor() {
        return this.executor;
    }

    /**
     * Returns seed keys in first-registration order.
     *
     * @return the pre-built unmodifiable key list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<ArtifactKey<?>> seededKeys() {
        return this.seededKeys;
    }

    /**
     * Finds a typed seed by key identity.
     *
     * @param <T> seed value type
     * @param key the shared seed identity
     * @return the configured value, or {@code null} when absent
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    @SuppressWarnings("unchecked") // withSeed binds each key identity to values of its declared type.
    public <T> T seed(@NotNull final ArtifactKey<T> key) {
        return (T) this.seeds.get(Objects.requireNonNull(key, "key"));
    }

    /**
     * Finds the destination configured for a validated phase name.
     *
     * @param phase the configured phase name
     * @return the destination, or {@code null} when no dump was requested
     * @throws NullPointerException if {@code phase} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    Appendable dumpTarget(@NotNull final String phase) {
        return this.dumps.get(Objects.requireNonNull(phase, "phase"));
    }

    /**
     * Returns the immutable seed snapshot for run initialization.
     *
     * @return identity-keyed values in registration order
     */
    @NotNull
    @Contract(pure = true)
    @Unmodifiable
    Map<ArtifactKey<?>, Object> seeds() {
        return this.seeds;
    }

    /**
     * Returns a bounded summary without rendering listeners, collectors, executors, seeds or dump destinations.
     *
     * @return ownership, policy, collaborator presence and ordered registration names
     */
    @NotNull
    @Override
    @SuppressWarnings("ReferenceEquality")
    public String toString() {
        return "RunOptions[diagnostics=" + (this.diagnostics == null ? "owned" : "supplied")
                + ", policy=" + this.diagnosticPolicy
                + ", cancellation=" + (this.cancellation == Cancellation.NONE ? "none" : "configured")
                + ", listeners=" + this.listeners.size()
                + ", dumps=" + this.dumpedPhases
                + ", executor=" + (this.executor == null ? "none" : "configured")
                + ", seeds=" + namesOf(this.seededKeys) + "]";
    }

    /**
     * Renders only stable key names for the bounded option summary.
     *
     * @param keys the immutable ordered key list
     * @return the list-style name rendering
     */
    @NotNull
    private static String namesOf(@NotNull final List<ArtifactKey<?>> keys) {
        final StringBuilder rendered = new StringBuilder("[");
        for (int index = 0; index < keys.size(); index++) {
            if (index > 0) {
                rendered.append(", ");
            }
            rendered.append(keys.get(index).name());
        }
        return rendered.append(']').toString();
    }
}
