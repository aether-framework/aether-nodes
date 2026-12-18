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

package de.splatgames.aether.nodes.preprocess.text.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.preprocess.PreprocessLimits;
import de.splatgames.aether.nodes.preprocess.directive.ConditionalState;
import de.splatgames.aether.nodes.preprocess.directive.DirectiveLine;
import de.splatgames.aether.nodes.preprocess.directive.IncludeService;
import de.splatgames.aether.nodes.preprocess.text.ExpandedText;
import de.splatgames.aether.nodes.preprocess.text.TextDirectiveContext;
import de.splatgames.aether.nodes.preprocess.text.TextMacroScope;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;
import java.util.Set;

/**
 * Implements the callback-scoped text context and validity-checking conditional-state view.
 *
 * <p>The context records whether it belongs to a directive handler, condition evaluator, or macro callback. The session
 * uses that kind to reject include and remap operations outside handlers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class CallbackContext implements TextDirectiveContext {

    /**
     * Stores the owning session.
     */
    @NotNull
    private final TextSession session;

    /**
     * Stores the callback capability kind.
     */
    @NotNull
    private final Kind kind;

    /**
     * Stores the unit visible during the callback.
     */
    @NotNull
    private final SourceUnit currentUnit;

    /**
     * Stores the current directive line, or {@code null} for macro callbacks.
     */
    @Nullable
    private final DirectiveLine line;

    /**
     * Stores the name used for directive expansion provenance and limit diagnostics.
     */
    @NotNull
    private final String name;

    /**
     * Stores the callback-scoped macro view.
     */
    @NotNull
    private final MacroEnvironment macros;

    /**
     * Stores the callback-scoped include service.
     */
    @NotNull
    private final TextIncludeService includes;

    /**
     * Stores the validity-checking conditional state.
     */
    @NotNull
    private final ConditionalState conditionals;

    /**
     * Records whether the callback remains active.
     */
    private boolean valid = true;

    /**
     * Creates one active callback context.
     *
     * @param session the owning session
     * @param kind the callback capability kind
     * @param currentUnit the visible source unit
     * @param line the current directive line, or {@code null} for macros
     * @param name the current directive or macro name
     * @throws NullPointerException if a required argument is {@code null}
     */
    public CallbackContext(@NotNull final TextSession session,
            @NotNull final Kind kind,
            @NotNull final SourceUnit currentUnit,
            @Nullable final DirectiveLine line,
            @NotNull final String name) {
        this.session = Objects.requireNonNull(session, "session");
        this.kind = Objects.requireNonNull(kind, "kind");
        this.currentUnit = Objects.requireNonNull(currentUnit, "currentUnit");
        this.line = line;
        this.name = Objects.requireNonNull(name, "name");
        this.macros = new MacroEnvironment(session.currentMacros(), this::isValid, session::markEnvironmentChanged);
        this.includes = new TextIncludeService(session, this);
        this.conditionals = new StateView();
    }

    /**
     * Invalidates every view owned by the completed callback.
     */
    public void invalidate() {
        this.valid = false;
    }

    /**
     * Reports whether this context belongs to a directive handler.
     *
     * @return {@code true} only for handler callbacks
     */
    public boolean isDirectiveHandler() {
        this.requireValid();
        return this.kind == Kind.DIRECTIVE;
    }

    /**
     * Returns the directive line for handler or evaluator callbacks.
     *
     * @return the current line, or {@code null} for a macro callback
     * @throws IllegalStateException if the callback has ended
     */
    @Nullable
    public DirectiveLine line() {
        this.requireValid();
        return this.line;
    }

    /**
     * Returns the current directive or macro name.
     *
     * @return the callback name used for diagnostics and expansion provenance
     * @throws IllegalStateException if the callback has ended
     */
    @NotNull
    public String callbackName() {
        this.requireValid();
        return this.name;
    }

    /**
     * Verifies callback lifecycle and sticky session state.
     *
     * @throws IllegalStateException if the callback has ended
     */
    public void requireValid() {
        if (!this.valid) {
            throw new IllegalStateException("text directive context is no longer valid");
        }
        this.session.ensureRunning();
    }

    /**
     * Returns the run source map.
     *
     * @return the session source map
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
     * @return the open session collector
     */
    @NotNull
    @Override
    public Diagnostics diagnostics() {
        this.requireValid();
        return this.session.diagnostics();
    }

    /**
     * Returns the unit visible at the callback position.
     *
     * @return the exact current unit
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
     * @return the immutable configured limits
     */
    @NotNull
    @Override
    public PreprocessLimits limits() {
        this.requireValid();
        return this.session.limits();
    }

    /**
     * Returns effective run cancellation.
     *
     * @return the combined cancellation signal
     */
    @NotNull
    @Override
    public Cancellation cancellation() {
        this.requireValid();
        return this.session.cancellation();
    }

    /**
     * Tests one macro name in the current environment.
     *
     * <p>A spelling outside the text-macro grammar cannot name a definition and returns {@code false}.
     *
     * @param name the non-null name to query
     * @return {@code true} when a definition exists
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Override
    public boolean isDefined(@NotNull final String name) {
        this.requireValid();
        final String checkedName = Objects.requireNonNull(name, "name");
        return TextNames.isMacroName(checkedName) && this.session.currentMacros().containsKey(checkedName);
    }

    /**
     * Returns the validity-checking conditional-state view.
     *
     * @return the live callback-scoped view
     */
    @NotNull
    @Override
    public ConditionalState conditionals() {
        this.requireValid();
        return this.conditionals;
    }

    /**
     * Returns callback-scoped include access.
     *
     * @return the include service
     */
    @NotNull
    @Override
    public IncludeService includes() {
        this.requireValid();
        return this.includes;
    }

    /**
     * Records one handler-only line remap.
     *
     * @param line the handled line
     * @param nextLine the next presented line
     * @param presentedName the optional presented name
     */
    @Override
    public void remapLines(@NotNull final DirectiveLine line,
            @Range(from = 1, to = Integer.MAX_VALUE) final int nextLine,
            @Nullable final String presentedName) {
        this.requireValid();
        this.session.remap(this, line, nextLine, presentedName);
    }

    /**
     * Computes the presented line using pending and registered remaps.
     *
     * @param line the directive line to locate
     * @return the positive presented line
     */
    @Override
    public int presumedLine(@NotNull final DirectiveLine line) {
        this.requireValid();
        return this.session.presumedLine(this, line);
    }

    /**
     * Returns the current macro environment view.
     *
     * @return the callback-scoped mutable scope
     */
    @NotNull
    @Override
    public TextMacroScope macros() {
        this.requireValid();
        return this.macros;
    }

    /**
     * Expands substitutions over one live range.
     *
     * @param range the live source range
     * @param protectedNames names retained verbatim
     * @return expanded text and provenance
     */
    @NotNull
    @Override
    public ExpandedText expand(@NotNull final Span range, @NotNull final Set<String> protectedNames) {
        this.requireValid();
        return this.session.expandFromContext(this, range, protectedNames);
    }

    /**
     * Reports callback lifetime for owned subviews and propagates a sticky stop signal while it remains active.
     *
     * @return {@code true} while the callback remains active
     */
    private boolean isValid() {
        if (!this.valid) {
            return false;
        }
        this.session.ensureRunning();
        return true;
    }

    /**
     * Distinguishes callback capabilities.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Kind {

        /**
         * A registered directive handler may include and remap.
         */
        DIRECTIVE,

        /**
         * A condition evaluator can inspect and expand but cannot include or remap.
         */
        CONDITION,

        /**
         * A procedural macro can inspect and expand but cannot include or remap.
         */
        MACRO
    }

    /**
     * Checks callback validity before each conditional-state read.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class StateView implements ConditionalState {

        /**
         * Creates one state view bound to the enclosing context.
         */
        private StateView() {
        }

        /**
         * Returns current conditional depth.
         *
         * @return the session depth
         */
        @Override
        public int depth() {
            CallbackContext.this.requireValid();
            return CallbackContext.this.session.conditionalDepth();
        }

        /**
         * Reports current callback-visible activity.
         *
         * @return the session activity
         */
        @Override
        public boolean isActive() {
            CallbackContext.this.requireValid();
            return CallbackContext.this.session.conditionalActive();
        }

        /**
         * Returns the innermost tracked opener.
         *
         * @return the opener, or {@code null}
         */
        @Nullable
        @Override
        public Span innermostOpener() {
            CallbackContext.this.requireValid();
            return CallbackContext.this.session.conditionalOpener();
        }
    }
}
