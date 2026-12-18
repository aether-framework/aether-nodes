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
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.BracketPair;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.kind.Vocabulary;
import de.splatgames.aether.nodes.preprocess.PreprocessLimits;
import de.splatgames.aether.nodes.preprocess.directive.ConditionalState;
import de.splatgames.aether.nodes.preprocess.directive.DirectiveLine;
import de.splatgames.aether.nodes.preprocess.directive.IncludeService;
import de.splatgames.aether.nodes.preprocess.directive.TextualInclude;
import de.splatgames.aether.nodes.preprocess.include.IncludeOptions;
import de.splatgames.aether.nodes.preprocess.token.MacroScope;
import de.splatgames.aether.nodes.preprocess.token.TokenDirectiveContext;
import de.splatgames.aether.nodes.preprocess.token.TokenSlice;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.ColumnUnit;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Implements run services exposed to one token macro, directive handler, or condition evaluator callback.
 *
 * <p>Every callback sees the configured token syntax, macro scope, current unit, and live conditional state. Directive
 * handlers additionally own one exact directive line and may mutate include and line-remap state; evaluators and macro
 * callbacks receive rejecting include views. Every returned subview checks the same callback lifetime and propagates
 * sticky session stop or overflow state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class CallbackContext implements TokenDirectiveContext {

    /**
     * Owning token session.
     */
    @NotNull private final TokenSession session;
    /**
     * Active callback state.
     */
    @NotNull private final TokenSession.CallbackState state;
    /**
     * Unit containing the public macro-name location.
     */
    @NotNull private final SourceUnit currentUnit;
    /**
     * Independently invalidated macro scope.
     */
    @NotNull private final SessionScope.CallbackView macros;
    /**
     * Validity-checking conditional-state view.
     */
    @NotNull private final ConditionalState conditionals;
    /**
     * Handler-rejecting include service.
     */
    @NotNull private final IncludeService includes;
    /**
     * Whether the procedural callback remains active.
     */
    private boolean valid = true;

    /**
     * Creates one active callback context.
     *
     * @param session owning token session
     * @param state active callback state
     * @throws NullPointerException if an argument is {@code null}
     */
    CallbackContext(@NotNull final TokenSession session,
            @NotNull final TokenSession.CallbackState state) {
        this.session = Objects.requireNonNull(session, "session");
        this.state = Objects.requireNonNull(state, "state");
        this.currentUnit = session.callbackCurrentUnit(state);
        this.macros = session.openCallbackScope(state);
        this.conditionals = new StateView();
        this.includes = new IncludeView();
    }

    /**
     * Invalidates the context and every owned subview.
     */
    void invalidate() {
        this.valid = false;
        this.macros.invalidate();
    }

    /**
     * Verifies callback lifecycle and sticky session state.
     *
     * @throws IllegalStateException if the callback has ended
     */
    void requireValid() {
        if (!this.valid) {
            throw new IllegalStateException("token directive context is no longer valid");
        }
        this.session.requireCallback(this.state);
    }

    /**
     * Reports whether this callback may mutate include and remap state.
     *
     * @return whether the callback handles a registered directive
     */
    boolean isDirectiveHandler() {
        this.requireValid();
        return this.session.callbackIsDirectiveHandler(this.state);
    }

    /**
     * Returns the active source-map lineage.
     *
     * @return run source map
     */
    @NotNull
    @Override
    public SourceMap sources() {
        this.requireValid();
        return this.session.sources();
    }

    /**
     * Returns the run diagnostics collector.
     *
     * @return open diagnostics collector
     */
    @NotNull
    @Override
    public Diagnostics diagnostics() {
        this.requireValid();
        return this.session.diagnostics();
    }

    /**
     * Returns the unit containing the macro name.
     *
     * @return exact current unit
     */
    @NotNull
    @Override
    public SourceUnit currentUnit() {
        this.requireValid();
        return this.currentUnit;
    }

    /**
     * Returns finite run limits.
     *
     * @return immutable limits
     */
    @NotNull
    @Override
    public PreprocessLimits limits() {
        this.requireValid();
        return this.session.config().limits();
    }

    /**
     * Returns effective run cancellation.
     *
     * @return combined cancellation signal
     */
    @NotNull
    @Override
    public Cancellation cancellation() {
        this.requireValid();
        return this.session.cancellation();
    }

    /**
     * Tests one exact macro name in the current environment.
     *
     * @param name exact name
     * @return whether a definition is visible
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Override
    public boolean isDefined(@NotNull final String name) {
        this.requireValid();
        return this.macros.find(Objects.requireNonNull(name, "name")) != null;
    }

    /**
     * Returns the callback-scoped conditional-state view.
     *
     * @return live configured state or an always-active empty state
     */
    @NotNull
    @Override
    public ConditionalState conditionals() {
        this.requireValid();
        return this.conditionals;
    }

    /**
     * Returns handler-only include services.
     *
     * @return callback-scoped include view
     */
    @NotNull
    @Override
    public IncludeService includes() {
        this.requireValid();
        return this.includes;
    }

    /**
     * Rejects line remapping from a macro callback.
     *
     * @param line rejected directive line
     * @param nextLine rejected next line number
     * @param presentedName rejected presented name
     * @throws NullPointerException if {@code line} is {@code null}
     * @throws IllegalStateException always, after callback validation
     */
    @Override
    public void remapLines(@NotNull final DirectiveLine line,
            final int nextLine,
            @Nullable final String presentedName) {
        this.requireValid();
        this.session.callbackRemap(
                this.state, Objects.requireNonNull(line, "line"), nextLine, presentedName);
    }

    /**
     * Computes the presumed line of a directive line in the current unit.
     *
     * @param line directive line to locate
     * @return positive presumed line
     * @throws NullPointerException if {@code line} is {@code null}
     * @throws IllegalArgumentException if {@code line} is not in the callback's current unit
     */
    @Override
    public int presumedLine(@NotNull final DirectiveLine line) {
        this.requireValid();
        Objects.requireNonNull(line, "line");
        if (line.unit() != this.currentUnit) {
            throw new IllegalArgumentException("line is not in the current unit");
        }
        return this.session.presumedPosition(
                this.currentUnit.id(), line.line().start(), ColumnUnit.UTF16).line();
    }

    /**
     * Returns the mutable callback-scoped macro environment.
     *
     * @return active macro scope
     */
    @NotNull
    @Override
    public MacroScope macros() {
        this.requireValid();
        return this.macros;
    }

    /**
     * Returns the engine vocabulary.
     *
     * @return governing vocabulary
     */
    @NotNull
    @Override
    public Vocabulary vocabulary() {
        this.requireValid();
        return this.session.config().vocabulary();
    }

    /**
     * Returns configured macro-name token kinds.
     *
     * @return identifier-kind set
     */
    @NotNull
    @Override
    public KindSet identifiers() {
        this.requireValid();
        return this.session.config().identifiers();
    }

    /**
     * Returns configured invocation parentheses.
     *
     * @return invocation delimiters
     */
    @NotNull
    @Override
    public BracketPair parentheses() {
        this.requireValid();
        return this.session.config().parentheses();
    }

    /**
     * Returns configured invocation argument separator.
     *
     * @return comma kind
     */
    @NotNull
    @Override
    public SyntaxKind comma() {
        this.requireValid();
        return this.session.config().commaKind();
    }

    /**
     * Returns configured defined-operator spelling.
     *
     * @return operator spelling, or {@code null}
     */
    @Nullable
    @Override
    public String definedOperator() {
        this.requireValid();
        return this.session.config().definedName();
    }

    /**
     * Rejects directive argument access because no directive is being handled.
     *
     * @param line rejected directive line
     * @return never returns
     * @throws NullPointerException if {@code line} is {@code null}
     * @throws IllegalArgumentException always, after callback validation
     */
    @NotNull
    @Override
    public TokenSlice argumentTokens(@NotNull final DirectiveLine line) {
        this.requireValid();
        return this.session.callbackArgumentTokens(this.state, Objects.requireNonNull(line, "line"));
    }

    /**
     * Expands one compatible token slice in isolation.
     *
     * @param tokens compatible input slice
     * @param protectDefined whether to preserve a configured defined expression
     * @return stable expanded slice
     * @throws NullPointerException if {@code tokens} is {@code null}
     */
    @NotNull
    @Override
    public TokenSlice expand(@NotNull final TokenSlice tokens, final boolean protectDefined) {
        this.requireValid();
        return this.session.expandCallback(
                this.state, Objects.requireNonNull(tokens, "tokens"), protectDefined);
    }

    /**
     * Exposes live conditional state, or empty always-active state when conditionals are disabled.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class StateView implements ConditionalState {

        /**
         * Creates the callback-owned state view.
         */
        private StateView() {
        }

        /**
         * Returns the live conditional depth.
         *
         * @return current depth, or zero when conditionals are disabled
         */
        @Override
        public int depth() {
            CallbackContext.this.requireValid();
            final ConditionalState state = CallbackContext.this.session.callbackConditionals(
                    CallbackContext.this.state);
            return state == null ? 0 : state.depth();
        }

        /**
         * Reports whether the live conditional state is active.
         *
         * @return live activity, or {@code true} when conditionals are disabled
         */
        @Override
        public boolean isActive() {
            CallbackContext.this.requireValid();
            final ConditionalState state = CallbackContext.this.session.callbackConditionals(
                    CallbackContext.this.state);
            return state == null || state.isActive();
        }

        /**
         * Returns the innermost live conditional opener.
         *
         * @return current opener, or {@code null} when none exists
         */
        @Nullable
        @Override
        public Span innermostOpener() {
            CallbackContext.this.requireValid();
            final ConditionalState state = CallbackContext.this.session.callbackConditionals(
                    CallbackContext.this.state);
            return state == null ? null : state.innermostOpener();
        }
    }

    /**
     * Rejects include mutation from macro callbacks while exposing textual defaults.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class IncludeView implements IncludeService {

        /**
         * Creates the callback-owned include view.
         */
        private IncludeView() {
        }

        /**
         * Rejects an include request outside a directive handler.
         *
         * @param line rejected directive line
         * @param request rejected request spelling
         * @param searchBase rejected search base
         * @return never returns
         * @throws NullPointerException if {@code line} or {@code request} is {@code null}
         */
        @NotNull
        @Override
        public TextualInclude include(@NotNull final DirectiveLine line,
                @NotNull final String request,
                @Nullable final ResourceId searchBase) {
            this.requireHandler();
            return CallbackContext.this.session.callbackInclude(
                    CallbackContext.this.state,
                    Objects.requireNonNull(line, "line"),
                    Objects.requireNonNull(request, "request"), searchBase, true);
        }

        /**
         * Rejects a base-free include request outside a directive handler.
         *
         * @param line rejected directive line
         * @param request rejected request spelling
         * @return never returns
         * @throws NullPointerException if {@code line} or {@code request} is {@code null}
         */
        @NotNull
        @Override
        public TextualInclude includeWithoutBase(@NotNull final DirectiveLine line,
                @NotNull final String request) {
            this.requireHandler();
            return CallbackContext.this.session.callbackInclude(
                    CallbackContext.this.state,
                    Objects.requireNonNull(line, "line"),
                    Objects.requireNonNull(request, "request"), null, false);
        }

        /**
         * Marks the current handler unit for one-time textual inclusion.
         */
        @Override
        public void markOnce() {
            this.requireHandler();
            CallbackContext.this.session.callbackMarkOnce(CallbackContext.this.state);
        }

        /**
         * Returns the run's configured include options.
         *
         * @return immutable include options
         */
        @NotNull
        @Override
        public IncludeOptions options() {
            CallbackContext.this.requireValid();
            return CallbackContext.this.session.config().includeOptions();
        }

        /**
         * Rejects include mutation after checking callback validity.
         *
         * @throws IllegalStateException always, after callback validation
         */
        private void requireHandler() {
            CallbackContext.this.requireValid();
            if (!CallbackContext.this.session.callbackIsDirectiveHandler(CallbackContext.this.state)) {
                throw new IllegalStateException(
                        "include services are available only from directive handlers");
            }
        }
    }
}
