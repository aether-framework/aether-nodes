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

package de.splatgames.aether.nodes.preprocess.token.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticBuilder;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.preprocess.PreprocessCodes;
import de.splatgames.aether.nodes.preprocess.token.FunctionMacro;
import de.splatgames.aether.nodes.preprocess.token.MacroDefinition;
import de.splatgames.aether.nodes.preprocess.token.MacroScope;
import de.splatgames.aether.nodes.preprocess.token.MacroTable;
import de.splatgames.aether.nodes.preprocess.token.ObjectMacro;
import de.splatgames.aether.nodes.preprocess.token.ProceduralMacro;
import de.splatgames.aether.nodes.preprocess.token.TokenSlice;
import de.splatgames.aether.nodes.source.SourceLimitException;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.IntSupplier;

/**
 * Owns one token session's mutable macro environment, compile cache, and callback-scoped view.
 *
 * <p>Definitions are keyed by spelling for lookup only; snapshots sort through {@link MacroTable}. Compiled forms and
 * rejections are identity-keyed because equal shared definitions may still need independent source materialization.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class SessionScope implements MacroScope {

    /**
     * Identity marker for one rejected declarative definition.
     */
    @NotNull
    private static final Object REJECTED = new Object();

    /**
     * Immutable engine configuration.
     */
    @NotNull private final TokenEngineConfig config;
    /**
     * Active source-map lineage.
     */
    @NotNull private final SourceMap sources;
    /**
     * Run diagnostic collector.
     */
    @NotNull private final Diagnostics diagnostics;
    /**
     * Original predefined table.
     */
    @NotNull private final MacroTable predefined;
    /**
     * Session sequence allocator.
     */
    @NotNull private final IntSupplier sequenceIds;
    /**
     * Effective run cancellation.
     */
    @NotNull private final Cancellation cancellation;
    /**
     * Current environment by macro name.
     */
    @NotNull private final Map<String, MacroDefinition> environment;
    /**
     * Identity-keyed compiled values or {@link #REJECTED}.
     */
    @NotNull private final IdentityHashMap<MacroDefinition, Object> compiled = new IdentityHashMap<>();
    /**
     * Stable session-local macro-name identifiers.
     */
    @NotNull private final Map<String, Integer> nameIds = new HashMap<>();
    /**
     * Whether the initial predefined table is no longer the exact result snapshot.
     */
    private boolean changed;
    /**
     * Callback-scoped fallback anchor, or {@code null} while inactive.
     */
    @Nullable private Span callbackAnchor;
    /**
     * Whether callback methods are currently valid.
     */
    private boolean active;
    /**
     * First proof produced when warning policy promotes a scope diagnostic to an error.
     */
    @Nullable private ErrorReported errorProof;
    /**
     * Completed proportional environment and equivalence operations.
     */
    private long proportionalOperations;
    /**
     * Next proportional-operation cancellation threshold.
     */
    private long nextProportionalPoll = 1_024L;

    /**
     * Creates one environment with builtins installed before predefined entries.
     *
     * @param config immutable engine configuration
     * @param sources active source-map lineage
     * @param diagnostics run diagnostic collector
     * @param predefined immutable predefined table
     * @param sequenceIds session source-sequence allocator
     * @param cancellation effective run cancellation
     * @throws NullPointerException if an argument is {@code null}
     */
    public SessionScope(@NotNull final TokenEngineConfig config,
            @NotNull final SourceMap sources,
            @NotNull final Diagnostics diagnostics,
            @NotNull final MacroTable predefined,
            @NotNull final IntSupplier sequenceIds,
            @NotNull final Cancellation cancellation) {
        this.config = Objects.requireNonNull(config, "config");
        this.sources = Objects.requireNonNull(sources, "sources");
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
        this.predefined = Objects.requireNonNull(predefined, "predefined");
        this.sequenceIds = Objects.requireNonNull(sequenceIds, "sequenceIds");
        this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
        this.environment = new HashMap<>();
        for (final ProceduralMacro builtin : config.builtins()) {
            this.proportionalOperation();
            this.environment.put(builtin.name(), builtin);
        }
        for (final MacroDefinition macro : predefined.macros()) {
            this.proportionalOperation();
            this.environment.put(macro.name(), macro);
        }
        this.changed = !config.builtins().isEmpty();
    }

    /**
     * Activates callback-scoped operations at one public call site.
     *
     * @param anchor callback fallback anchor
     * @throws NullPointerException if {@code anchor} is {@code null}
     * @throws IllegalStateException if another callback already owns the view
     */
    public void activate(@NotNull final Span anchor) {
        Objects.requireNonNull(anchor, "anchor");
        if (this.active) {
            throw new IllegalStateException("macro scope is already active");
        }
        this.active = true;
        this.callbackAnchor = anchor;
    }

    /**
     * Invalidates callback-scoped operations.
     */
    public void invalidate() {
        this.active = false;
        this.callbackAnchor = null;
    }

    /**
     * Creates an independently scoped callback view over this environment.
     *
     * <p>Nested procedural callbacks receive distinct views, so invalidating an inner callback cannot invalidate its
     * caller's scope. The guard propagates sticky session stop and overflow state before every operation.
     *
     * @param anchor callback fallback anchor
     * @param guard callback-state guard
     * @param sourceLimitHandler run-owned source-limit conversion
     * @return a new active scope view
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    CallbackView openView(@NotNull final Span anchor,
            @NotNull final Runnable guard,
            @NotNull final Consumer<SourceLimitException> sourceLimitHandler) {
        return new CallbackView(
                Objects.requireNonNull(anchor, "anchor"), Objects.requireNonNull(guard, "guard"),
                Objects.requireNonNull(sourceLimitHandler, "sourceLimitHandler"));
    }

    /**
     * Defines or replaces a macro during an active callback.
     *
     * @param macro immutable definition to install
     * @return replaced definition, or {@code null} when absent or when validation rejects {@code macro}
     * @throws NullPointerException if {@code macro} is {@code null}
     * @throws IllegalArgumentException if its name is empty
     * @throws IllegalStateException if the callback has ended
     */
    @Nullable
    @Override
    public MacroDefinition define(@NotNull final MacroDefinition macro) {
        this.ensureActive();
        return this.defineAt(macro, Objects.requireNonNull(this.callbackAnchor, "callbackAnchor"));
    }

    /**
     * Removes a macro during an active callback.
     *
     * @param name macro name
     * @return {@code true} when a definition was removed
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalStateException if the callback has ended
     */
    @Override
    public boolean undefine(@NotNull final String name) {
        this.ensureActive();
        return this.remove(name);
    }

    /**
     * Finds a visible macro during an active callback.
     *
     * @param name macro name
     * @return visible definition, or {@code null}
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalStateException if the callback has ended
     */
    @Nullable
    @Override
    public MacroDefinition find(@NotNull final String name) {
        this.ensureActive();
        return this.lookup(name);
    }

    /**
     * Finds a visible definition for the engine scanner without callback lifecycle checks.
     *
     * @param name macro name
     * @return visible definition, or {@code null}
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    public MacroDefinition lookup(@NotNull final String name) {
        return this.environment.get(Objects.requireNonNull(name, "name"));
    }

    /**
     * Compiles one declarative definition once by identity.
     *
     * @param definition declarative definition
     * @param fallback public invocation or callback anchor
     * @return compiled form, or {@code null} after its first rejected compilation
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    public CompiledMacro compiled(@NotNull final MacroDefinition definition,
            @NotNull final Span fallback) {
        Objects.requireNonNull(definition, "definition");
        Objects.requireNonNull(fallback, "fallback");
        if (definition instanceof ProceduralMacro) {
            return null;
        }
        final Object existing = this.compiled.get(definition);
        if (existing == REJECTED) {
            return null;
        }
        if (existing instanceof final CompiledMacro macro) {
            return macro;
        }
        final MacroDefinition initial = this.predefined.find(definition.name());
        final CompiledMacro result = initial == definition
                ? MacroCompiler.compileAtInvocation(
                        definition, this.config, this.sources, this.diagnostics, fallback,
                        this.sequenceIds, this.cancellation)
                : MacroCompiler.compile(
                        definition, this.config, this.sources, this.diagnostics, fallback,
                        this.sequenceIds, this.cancellation);
        this.compiled.put(definition, result == null ? REJECTED : result);
        return result;
    }

    /**
     * Returns a stable identifier for one successfully looked-up macro name.
     *
     * @param name macro name
     * @return session-local non-negative identifier
     * @throws NullPointerException if {@code name} is {@code null}
     */
    public int nameId(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        return this.nameIds.computeIfAbsent(name, ignored -> this.nameIds.size());
    }

    /**
     * Returns the first proof produced by a scope diagnostic promoted to error severity.
     *
     * @return promoted-warning proof, or {@code null}
     */
    @Nullable
    public ErrorReported errorProof() {
        return this.errorProof;
    }

    /**
     * Snapshots the final environment without leaking map iteration order.
     *
     * @return the original predefined table when unchanged and builtin-free, otherwise a sorted snapshot
     */
    @NotNull
    public MacroTable snapshot() {
        return this.changed ? MacroTable.of(this.environment.values()) : this.predefined;
    }

    /**
     * Replaces the visible environment with builtins and predefined macros for a structural include.
     *
     * <p>The returned state restores both definitions and root-change tracking. Compiled definition caches and stable
     * name identifiers remain session-wide because they carry no environment visibility.
     *
     * @return state required to restore the enclosing environment
     */
    @NotNull
    EnvironmentState enterIsolated() {
        final EnvironmentState saved = new EnvironmentState(Map.copyOf(this.environment), this.changed);
        this.environment.clear();
        for (final ProceduralMacro builtin : this.config.builtins()) {
            this.proportionalOperation();
            this.environment.put(builtin.name(), builtin);
        }
        for (final MacroDefinition macro : this.predefined.macros()) {
            this.proportionalOperation();
            this.environment.put(macro.name(), macro);
        }
        this.changed = !this.config.builtins().isEmpty();
        return saved;
    }

    /**
     * Restores the environment enclosing one structural include.
     *
     * @param state saved enclosing environment
     * @throws NullPointerException if {@code state} is {@code null}
     */
    void restoreIsolated(@NotNull final EnvironmentState state) {
        Objects.requireNonNull(state, "state");
        this.environment.clear();
        this.environment.putAll(state.environment());
        this.changed = state.changed();
    }

    /**
     * Captures an enclosing token-macro environment around a structural include.
     *
     * @param environment immutable saved definitions
     * @param changed saved root-change state
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record EnvironmentState(@NotNull Map<String, MacroDefinition> environment,
            boolean changed) {

        /**
         * Rejects a null saved environment.
         *
         * @throws NullPointerException if {@code environment} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        EnvironmentState {
            Objects.requireNonNull(environment, "environment");
        }
    }

    /**
     * Defines one value using an explicit callback anchor.
     *
     * @param macro definition to install
     * @param anchor callback fallback anchor
     * @return replaced definition, or {@code null}
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the macro name is empty
     */
    @Nullable
    private MacroDefinition defineAt(@NotNull final MacroDefinition macro,
            @NotNull final Span anchor) {
        Objects.requireNonNull(macro, "macro");
        if (macro.name().isEmpty()) {
            throw new IllegalArgumentException("macro name must not be empty");
        }
        if (!(macro instanceof ProceduralMacro) && this.compiled(macro, anchor) == null) {
            return null;
        }
        final MacroDefinition previous = this.environment.get(macro.name());
        if (previous != null && !equivalent(previous, macro)) {
            final Span primary = usableSpan(macro.definition(), this.sources);
            final Message message = PreprocessCodes.MACRO_REDEFINED.template().bind(
                    Arg.code("name", macro.name()));
            final DiagnosticBuilder builder = this.diagnostics.build(
                    PreprocessCodes.MACRO_REDEFINED, primary == null ? anchor : primary, message);
            final Span oldDefinition = usableSpan(previous.definition(), this.sources);
            final ErrorReported proof = oldDefinition == null
                    ? builder.emit()
                    : builder.secondary(oldDefinition, "previous definition").emit();
            if (this.errorProof == null) {
                this.errorProof = proof;
            }
        }
        this.environment.put(macro.name(), macro);
        this.changed = true;
        return previous;
    }

    /**
     * Removes one visible definition without applying callback lifecycle checks.
     *
     * @param name macro name
     * @return whether a definition was removed
     * @throws NullPointerException if {@code name} is {@code null}
     */
    private boolean remove(@NotNull final String name) {
        final MacroDefinition removed = this.environment.remove(Objects.requireNonNull(name, "name"));
        if (removed == null) {
            return false;
        }
        this.changed = true;
        return true;
    }

    /**
     * Reports whether two definitions are replacement-equivalent.
     *
     * @param first first definition
     * @param second second definition
     * @return {@code true} when replacement does not warrant a redefinition warning
     */
    private boolean equivalent(@NotNull final MacroDefinition first,
            @NotNull final MacroDefinition second) {
        if (first == second) {
            return true;
        }
        if (first.getClass() != second.getClass() || first.hygiene() != second.hygiene()) {
            return false;
        }
        if (first instanceof ProceduralMacro) {
            return false;
        }
        if (first instanceof final FunctionMacro left && second instanceof final FunctionMacro right) {
            return left.variadic() == right.variadic()
                    && left.parameters().equals(right.parameters())
                    && equivalentBodies(left.body(), right.body());
        }
        return equivalentBodies(((ObjectMacro) first).body(), ((ObjectMacro) second).body());
    }

    /**
     * Compares significant body kinds, spellings, and separation patterns.
     *
     * @param first first replacement-list slice
     * @param second second replacement-list slice
     * @return {@code true} when replacement tokens are equivalent
     */
    private boolean equivalentBodies(@NotNull final TokenSlice first,
            @NotNull final TokenSlice second) {
        int left = first.from();
        int right = second.from();
        int previousLeft = -1;
        int previousRight = -1;
        while (true) {
            boolean leftTrivia = false;
            while (left < first.to() && first.tokens().kind(left).isTrivia()) {
                leftTrivia = true;
                left++;
                this.proportionalOperation();
            }
            boolean rightTrivia = false;
            while (right < second.to() && second.tokens().kind(right).isTrivia()) {
                rightTrivia = true;
                right++;
                this.proportionalOperation();
            }
            if (left == first.to() || right == second.to()) {
                return left == first.to() && right == second.to();
            }
            final boolean leftSeparated = previousLeft >= 0 && (leftTrivia
                    || (first.tokens().flags(previousLeft)
                    & de.splatgames.aether.nodes.lex.TokenFlags.JOINT_WITH_NEXT) == 0);
            final boolean rightSeparated = previousRight >= 0 && (rightTrivia
                    || (second.tokens().flags(previousRight)
                    & de.splatgames.aether.nodes.lex.TokenFlags.JOINT_WITH_NEXT) == 0);
            if (first.tokens().kind(left) != second.tokens().kind(right)
                    || !first.tokens().textEquals(left, second.tokens().text(right))
                    || leftSeparated != rightSeparated) {
                return false;
            }
            previousLeft = left++;
            previousRight = right++;
            this.proportionalOperation();
            this.proportionalOperation();
        }
    }

    /**
     * Counts one proportional operation and polls each crossed threshold.
     */
    private void proportionalOperation() {
        if (this.proportionalOperations < Long.MAX_VALUE) {
            this.proportionalOperations++;
        }
        while (this.proportionalOperations >= this.nextProportionalPoll) {
            this.cancellation.checkCancelled();
            if (this.nextProportionalPoll > Long.MAX_VALUE - 1_024L) {
                this.nextProportionalPoll = Long.MAX_VALUE;
                return;
            }
            this.nextProportionalPoll += 1_024L;
        }
    }

    /**
     * Returns a supplied definition span only when it is live and in bounds.
     *
     * @param span candidate span
     * @param sources active source map
     * @return usable span, or {@code null}
     */
    @Nullable
    private static Span usableSpan(@Nullable final Span span, @NotNull final SourceMap sources) {
        if (span == null) {
            return null;
        }
        final SourceUnit unit = sources.findUnit(span.unit());
        return unit != null && span.start() >= 0 && span.end() <= unit.length() ? span : null;
    }

    /**
     * Rejects callback-scope use after invalidation.
     *
     * @throws IllegalStateException if the callback scope is inactive
     */
    private void ensureActive() {
        if (!this.active) {
            throw new IllegalStateException("macro scope is no longer active");
        }
    }

    /**
     * Provides one independently invalidated callback view over the shared session environment.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    final class CallbackView implements MacroScope {

        /**
         * Callback fallback anchor.
         */
        @NotNull private final Span anchor;
        /**
         * Sticky session-state guard.
         */
        @NotNull private final Runnable guard;
        /**
         * Converts source-map exhaustion into the run's sticky stop state.
         */
        @NotNull private final Consumer<SourceLimitException> sourceLimitHandler;
        /**
         * Whether the owning callback remains active.
         */
        private boolean valid = true;

        /**
         * Creates one active view.
         *
         * @param anchor callback fallback anchor
         * @param guard session-state guard
         * @param sourceLimitHandler run-owned source-limit conversion
         */
        private CallbackView(@NotNull final Span anchor,
                @NotNull final Runnable guard,
                @NotNull final Consumer<SourceLimitException> sourceLimitHandler) {
            this.anchor = anchor;
            this.guard = guard;
            this.sourceLimitHandler = sourceLimitHandler;
        }

        /**
         * Invalidates the view after its callback returns.
         */
        void invalidate() {
            this.valid = false;
        }

        /**
         * Defines or replaces one macro.
         *
         * @param macro definition to install
         * @return replaced definition, or {@code null}
         */
        @Nullable
        @Override
        public MacroDefinition define(@NotNull final MacroDefinition macro) {
            this.requireValid();
            try {
                return SessionScope.this.defineAt(macro, this.anchor);
            } catch (final SourceLimitException failure) {
                this.sourceLimitHandler.accept(failure);
                throw failure;
            }
        }

        /**
         * Removes one visible macro.
         *
         * @param name macro name
         * @return whether a definition was removed
         */
        @Override
        public boolean undefine(@NotNull final String name) {
            this.requireValid();
            return SessionScope.this.remove(name);
        }

        /**
         * Finds one visible macro.
         *
         * @param name macro name
         * @return visible definition, or {@code null}
         */
        @Nullable
        @Override
        public MacroDefinition find(@NotNull final String name) {
            this.requireValid();
            return SessionScope.this.lookup(name);
        }

        /**
         * Rejects use after the callback or a sticky session failure.
         *
         * @throws IllegalStateException if the callback has ended
         */
        private void requireValid() {
            if (!this.valid) {
                throw new IllegalStateException("macro scope is no longer active");
            }
            this.guard.run();
        }
    }
}
