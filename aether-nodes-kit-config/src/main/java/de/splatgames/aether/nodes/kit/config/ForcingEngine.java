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

package de.splatgames.aether.nodes.kit.config;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticBuilder;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.kit.config.value.ConfigValue;
import de.splatgames.aether.nodes.kit.config.value.DeferredValue;
import de.splatgames.aether.nodes.kit.config.value.ForceContext;
import de.splatgames.aether.nodes.kit.config.value.UnknownValue;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;

/**
 * Forces deferred definitions within one resolution and blackholes active definitions by identity.
 *
 * <p>The engine is confined to the resolving thread. Memoization is keyed by the candidate definition or by the leaf
 * slot for a deferred value returned by a merge strategy. Result frames count against the depth limit but do not add a
 * second cycle-detection key.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ForcingEngine {

    /**
     * Maximum number of individual cycle steps included in a diagnostic.
     */
    private static final int MAX_REPORTED_CYCLE_STEPS = 16;

    /**
     * Message used by every force-context accessor after computation return.
     */
    @NotNull
    private static final String CLOSED_MESSAGE = "force context used after its computation returned";

    /**
     * Resolver that owns leaf lookup and nesting validation.
     */
    @NotNull
    private final ConfigResolver resolver;

    /**
     * Resolution-scoped diagnostic collector.
     */
    @NotNull
    private final Diagnostics diagnostics;

    /**
     * Cooperative cancellation signal.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Active resource limits.
     */
    @NotNull
    private final ConfigLimits limits;

    /**
     * Completed or poisoned values keyed by definition or merged-leaf identity.
     */
    @NotNull
    private final IdentityHashMap<Object, ConfigValue> memo = new IdentityHashMap<>();

    /**
     * Active evaluation frames in outermost-to-innermost order.
     */
    @NotNull
    private final ArrayList<Frame> stack = new ArrayList<>();

    /**
     * Non-result frame index keyed by definition or merged-leaf identity.
     */
    @NotNull
    private final IdentityHashMap<Object, Integer> active = new IdentityHashMap<>();

    /**
     * Creates forcing state for one resolver invocation.
     *
     * <p>Touching the depth diagnostic initializes its enum and message template while the Java stack is still shallow.
     *
     * @param resolver the owning resolver
     * @param diagnostics the resolution collector
     * @param cancellation the cancellation signal
     * @param limits the active limits
     * @throws NullPointerException if an argument is {@code null}
     */
    ForcingEngine(@NotNull final ConfigResolver resolver,
            @NotNull final Diagnostics diagnostics,
            @NotNull final Cancellation cancellation,
            @NotNull final ConfigLimits limits
    ) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
        this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
        this.limits = Objects.requireNonNull(limits, "limits");
        KitConfigCodes.EVALUATION_TOO_DEEP.template();
    }

    /**
     * Returns a definition's effective value, forcing its deferred chain at most once.
     *
     * @param definition the candidate definition used as the identity key
     * @param path the normalized leaf path
     * @return the effective non-deferred value, or a poisoned unknown after a reported failure
     * @throws NullPointerException if an argument is {@code null} or the computation returns {@code null}
     */
    @NotNull
    ConfigValue force(@NotNull final Definition definition, @NotNull final ConfigPath path) {
        Objects.requireNonNull(definition, "definition");
        Objects.requireNonNull(path, "path");
        final ConfigValue effective = this.resolver.effectiveValue(definition);
        if (!(effective instanceof final DeferredValue deferred)) {
            return effective;
        }
        return this.forceValue(definition, path, definition, deferred);
    }

    /**
     * Forces a deferred value produced directly by a strategy, keyed by its leaf slot rather than its winner.
     *
     * @param leafKey the leaf-slot identity key
     * @param path the normalized leaf path
     * @param winner the outcome winner exposed through the context
     * @param value the deferred merged value
     * @return the forced value, or a poisoned unknown after a reported failure
     * @throws NullPointerException if an argument is {@code null} or the computation returns {@code null}
     */
    @NotNull
    ConfigValue forceMerged(@NotNull final Object leafKey,
            @NotNull final ConfigPath path,
            @NotNull final Definition winner,
            @NotNull final DeferredValue value
    ) {
        Objects.requireNonNull(leafKey, "leafKey");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(winner, "winner");
        Objects.requireNonNull(value, "value");
        return this.forceValue(leafKey, path, winner, value);
    }

    /**
     * Returns a memoized value without starting a computation.
     *
     * @param definition the exact definition identity
     * @return the memoized value, or {@code null} when the definition has not been forced
     * @throws NullPointerException if {@code definition} is {@code null}
     */
    @Nullable
    ConfigValue forcedOrNull(@NotNull final Definition definition) {
        return this.memo.get(Objects.requireNonNull(definition, "definition"));
    }

    /**
     * Reports lookup re-entry into a leaf whose strategy is still running.
     *
     * @param path the re-entered normalized path
     * @return the poisoned value shared by the active cycle
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalStateException if no active frame explains the re-entry
     */
    @NotNull
    ConfigValue reportLeafCycle(@NotNull final ConfigPath path) {
        Objects.requireNonNull(path, "path");
        for (int index = 0; index < this.stack.size(); index++) {
            final Frame frame = this.stack.get(index);
            if (frame.path().equals(path)) {
                return this.reportCycle(index);
            }
        }
        throw new IllegalStateException("lookup re-entered " + path + " without an active frame");
    }

    /**
     * Runs one deferred chain under a single identity key.
     *
     * @param key the definition or merged-leaf identity key
     * @param path the normalized leaf path
     * @param definition the definition exposed by contexts and used for anchors
     * @param initial the first deferred value
     * @return the memoized terminal value
     */
    @NotNull
    private ConfigValue forceValue(@NotNull final Object key,
            @NotNull final ConfigPath path,
            @NotNull final Definition definition,
            @NotNull final DeferredValue initial
    ) {
        final ConfigValue memoized = this.memo.get(key);
        if (memoized != null) {
            return memoized;
        }
        final Integer activeIndex = this.active.get(key);
        if (activeIndex != null) {
            return this.reportCycle(activeIndex);
        }
        if (this.stack.size() == this.limits.maxForceDepth()) {
            return this.reportTooDeep(path, key, definition);
        }

        final int firstPushed = this.stack.size();
        final Frame first = new Frame(key, path, definition, false);
        try {
            this.stack.add(first);
            this.active.put(key, firstPushed);
            this.cancellation.checkCancelled();
            Frame frame = first;
            DeferredValue deferred = initial;
            while (true) {
                final FrameContext context = new FrameContext(frame, this.stack.size());
                final ConfigValue computed;
                try {
                    computed = Objects.requireNonNull(
                            deferred.computation().compute(context),
                            "deferred computation returned null at " + path);
                } finally {
                    context.close();
                }

                final ConfigValue poisoned = this.memo.get(key);
                if (poisoned != null) {
                    return poisoned;
                }
                if (computed instanceof final DeferredValue next) {
                    if (this.stack.size() == this.limits.maxForceDepth()) {
                        return this.reportTooDeep(path, key, definition);
                    }
                    frame = new Frame(key, path, definition, true);
                    this.stack.add(frame);
                    this.cancellation.checkCancelled();
                    deferred = next;
                    continue;
                }

                final ConfigValue result;
                if (this.resolver.exceedsValueNesting(computed)) {
                    final ErrorReported proof = this.resolver.reportNested(
                            path,
                            this.limits.maxValueNesting(),
                            ConfigResolver.valueAnchor(definition));
                    result = UnknownValue.poisoned(proof);
                } else {
                    result = computed;
                }
                if (!this.memo.containsKey(key)) {
                    this.memo.put(key, result);
                }
                return Objects.requireNonNull(this.memo.get(key));
            }
        } finally {
            while (this.stack.size() > firstPushed) {
                this.stack.removeLast();
            }
            this.active.remove(key);
        }
    }

    /**
     * Emits one bounded cycle diagnostic and poisons every frame participating in the cycle.
     *
     * @param from the first cycle frame index
     * @return the shared poisoned value
     */
    @SuppressWarnings("CheckReturnValue")
    @NotNull
    private ConfigValue reportCycle(final int from) {
        final Frame reentered = this.stack.get(from);
        final Span primary = ConfigResolver.valueAnchor(reentered.definition());
        final DiagnosticBuilder builder = this.diagnostics.build(
                KitConfigCodes.EVALUATION_CYCLE,
                primary,
                KitConfigCodes.EVALUATION_CYCLE.template().bind(
                        Arg.code("path", reentered.path().toString())));
        if (primary == null) {
            builder.note("evaluation of this value depends on itself");
        } else {
            builder.primaryLabel("evaluation of this value depends on itself");
        }

        final List<Frame> chain = new ArrayList<>();
        for (int index = from; index < this.stack.size(); index++) {
            final Frame frame = this.stack.get(index);
            if (!frame.result()) {
                chain.add(frame);
            }
        }
        final int reported = Math.min(chain.size(), MAX_REPORTED_CYCLE_STEPS);
        for (int index = 0; index < reported; index++) {
            final Frame current = chain.get(index);
            final Frame next = index + 1 < chain.size() ? chain.get(index + 1) : chain.getFirst();
            final String text = "`" + current.path() + "` uses `" + next.path() + "`";
            final Span anchor = ConfigResolver.valueAnchor(current.definition());
            if (anchor == null) {
                builder.note(text);
            } else {
                builder.note(anchor, text);
            }
        }
        if (chain.size() > MAX_REPORTED_CYCLE_STEPS) {
            builder.note((chain.size() - MAX_REPORTED_CYCLE_STEPS)
                    + " further steps of the cycle are not listed");
        }
        final ErrorReported proof = builder.emitError();
        final ConfigValue poison = UnknownValue.poisoned(proof);
        for (int index = from; index < this.stack.size(); index++) {
            this.memo.put(this.stack.get(index).key(), poison);
        }
        return poison;
    }

    /**
     * Emits one depth diagnostic unless the active chain is already poisoned, then poisons every active frame and the
     * refused key.
     *
     * @param refusedPath the path whose frame could not be pushed
     * @param refusedKey the definition or merged-leaf identity that could not be pushed
     * @param refused the definition used to anchor the refusal
     * @return the shared poisoned value
     */
    @SuppressWarnings("CheckReturnValue")
    @NotNull
    private ConfigValue reportTooDeep(@NotNull final ConfigPath refusedPath,
            @NotNull final Object refusedKey,
            @NotNull final Definition refused
    ) {
        final ConfigValue existing = this.memo.get(this.stack.getLast().key());
        if (existing != null) {
            this.memo.put(refusedKey, existing);
            return existing;
        }

        final ConfigPath outermost = this.stack.getFirst().path();
        final Span primary = ConfigResolver.valueAnchor(refused);
        final DiagnosticBuilder builder = this.diagnostics.build(
                KitConfigCodes.EVALUATION_TOO_DEEP,
                primary,
                KitConfigCodes.EVALUATION_TOO_DEEP.template().bind(
                        Arg.code("path", outermost.toString()),
                        Arg.number("limit", this.limits.maxForceDepth())));
        final String label = "`" + refusedPath + "` would be evaluation "
                + (this.limits.maxForceDepth() + 1);
        if (primary == null) {
            builder.note(label);
        } else {
            builder.primaryLabel(label);
        }
        builder.help("break the chain of deferred values or raise maxForceDepth for trusted input");
        final ErrorReported proof = builder.emitError();
        final ConfigValue poison = UnknownValue.poisoned(proof);
        for (final Frame frame : this.stack) {
            this.memo.put(frame.key(), poison);
        }
        this.memo.put(refusedKey, poison);
        return poison;
    }

    /**
     * Describes one active computation or one deferred result in the same leaf chain.
     *
     * @param key the definition or merged-leaf identity key
     * @param path the normalized leaf path
     * @param definition the definition exposed to the computation
     * @param result whether the frame forces a deferred result from the preceding computation
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Frame(@NotNull Object key,
            @NotNull ConfigPath path,
            @NotNull Definition definition,
            boolean result
    ) {

        /**
         * Validates one active frame.
         *
         * @throws NullPointerException if a reference component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Frame {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(definition, "definition");
        }
    }

    /**
     * Exposes one active frame only for the duration of its computation call.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class FrameContext implements ForceContext {

        /**
         * Active frame represented by the context.
         */
        @NotNull
        private final Frame frame;

        /**
         * One-based depth captured when the frame became active.
         */
        private final int depth;

        /**
         * Whether the computation call has returned.
         */
        private boolean closed;

        /**
         * Creates an open context for the top frame.
         *
         * @param frame the active frame
         * @param depth the one-based stack depth
         */
        private FrameContext(@NotNull final Frame frame, final int depth) {
            this.frame = frame;
            this.depth = depth;
        }

        /**
         * Returns the active normalized leaf path.
         *
         * @return the frame path
         * @throws IllegalStateException after computation return
         */
        @Override
        @NotNull
        public ConfigPath path() {
            this.checkOpen();
            return this.frame.path();
        }

        /**
         * Returns the definition represented by the active frame.
         *
         * @return the candidate or merged-outcome winner
         * @throws IllegalStateException after computation return
         */
        @Override
        @NotNull
        public Definition definition() {
            this.checkOpen();
            return this.frame.definition();
        }

        /**
         * Returns the resolution collector.
         *
         * @return the active diagnostics collector
         * @throws IllegalStateException after computation return
         */
        @Override
        @NotNull
        public Diagnostics diagnostics() {
            this.checkOpen();
            return ForcingEngine.this.diagnostics;
        }

        /**
         * Normalizes, resolves, and forces another path after polling cancellation.
         *
         * @param path the path to look up
         * @return the forced leaf or rebuilt table, or {@code null} when absent
         * @throws NullPointerException if {@code path} is {@code null}
         * @throws IllegalStateException after computation return
         */
        @Override
        @Nullable
        public ConfigValue lookup(@NotNull final ConfigPath path) {
            this.checkOpen();
            Objects.requireNonNull(path, "path");
            ForcingEngine.this.cancellation.checkCancelled();
            return ForcingEngine.this.resolver.lookupForced(path);
        }

        /**
         * Returns the depth of the represented frame.
         *
         * @return the one-based depth including deferred result frames
         * @throws IllegalStateException after computation return
         */
        @Override
        @Range(from = 1, to = Integer.MAX_VALUE)
        public int depth() {
            this.checkOpen();
            return this.depth;
        }

        /**
         * Closes every context operation permanently.
         */
        private void close() {
            this.closed = true;
        }

        /**
         * Rejects context use after the computation has returned.
         *
         * @throws IllegalStateException when closed
         */
        private void checkOpen() {
            if (this.closed) {
                throw new IllegalStateException(CLOSED_MESSAGE);
            }
        }

        /**
         * Returns a bounded description of the active frame.
         *
         * @return text in the form {@code ForceContext[path=a.b, depth=2]}
         * @throws IllegalStateException after computation return
         */
        @Override
        @NotNull
        public String toString() {
            this.checkOpen();
            return "ForceContext[path=" + this.frame.path() + ", depth=" + this.depth + "]";
        }
    }
}
