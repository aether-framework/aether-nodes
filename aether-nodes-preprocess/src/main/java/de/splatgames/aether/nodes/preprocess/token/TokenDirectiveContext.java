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

package de.splatgames.aether.nodes.preprocess.token;

import de.splatgames.aether.nodes.kind.BracketPair;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.kind.Vocabulary;
import de.splatgames.aether.nodes.preprocess.directive.DirectiveContext;
import de.splatgames.aether.nodes.preprocess.directive.DirectiveLine;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Extends a directive callback with token-macro access and isolated expansion.
 *
 * <p>{@link #expand(TokenSlice, boolean)} expands only the supplied slice and cannot consume following input.
 * Protecting the configured defined operator retains that identifier and a valid bare or parenthesized operand without
 * expansion. Re-entrant expansion is limited to 64 calls and reports {@code AN0483} beyond the limit. Expansion from a
 * macro callback contributes its isolated scan and callback re-entry level to nested expansion-depth checks; directive
 * and evaluator expansion is owned by that directive. Result slices remain readable after the callback, while every
 * context method remains callback-scoped.
 *
 * <p>{@link #argumentTokens(DirectiveLine)} accepts only the directive currently handled. A context obtained by a macro
 * callback has no current directive and therefore rejects every line. Include entry and line remapping are likewise
 * available only from directive handlers. Condition evaluators receive the same token syntax and expansion services but
 * cannot mutate include or line-remap state.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=tokenDirectiveHandler :
 * final Directive<TokenDirectiveContext> emitExpanded = (context, line) -> {
 *     final TokenSlice raw = context.argumentTokens(line);
 *     final TokenSlice expanded = context.expand(raw, false);
 *     return new DirectiveOutcome.EmitText(expanded.text(), line.argument());
 * };
 * return emitExpanded;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Lifecycle and thread safety</h2>
 * The view is valid only during its callback and confined to the run's caller thread. Later use throws
 * {@link IllegalStateException}; a recorded session stop is propagated by every inherited or declared service.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MacroInvocation#context()
 */
@ApiStatus.NonExtendable
public interface TokenDirectiveContext extends DirectiveContext {

    /**
     * Returns the mutable current macro environment.
     *
     * @return the callback-scoped scope
     * @throws IllegalStateException if the callback has ended
     */
    @NotNull
    MacroScope macros();

    /**
     * Returns the vocabulary governing token kinds in this run.
     *
     * @return the engine vocabulary
     * @throws IllegalStateException if the callback has ended
     */
    @NotNull
    Vocabulary vocabulary();

    /**
     * Returns the token kinds that may name macros in this run.
     *
     * @return the immutable identifier-kind set configured on the builder
     * @throws IllegalStateException if the callback has ended
     */
    @NotNull
    KindSet identifiers();

    /**
     * Returns the delimiters used for function-like invocations in this run.
     *
     * @return the configured invocation bracket pair
     * @throws IllegalStateException if the callback has ended
     */
    @NotNull
    BracketPair parentheses();

    /**
     * Returns the token kind separating invocation arguments in this run.
     *
     * @return the configured separator kind
     * @throws IllegalStateException if the callback has ended
     */
    @NotNull
    SyntaxKind comma();

    /**
     * Returns the spelling protected as the defined operator during condition expansion.
     *
     * @return the configured operator spelling, or {@code null} when protection is disabled
     * @throws IllegalStateException if the callback has ended
     */
    @Nullable
    String definedOperator();

    /**
     * Returns significant argument tokens of the directive currently being handled.
     *
     * @param line the current directive line
     * @return an immutable slice over its argument tokens
     * @throws NullPointerException if {@code line} is {@code null}
     * @throws IllegalArgumentException if {@code line} is not the directive currently handled
     * @throws IllegalStateException if the callback has ended
     */
    @NotNull
    TokenSlice argumentTokens(@NotNull final DirectiveLine line);

    /**
     * Expands one compatible slice in isolation.
     *
     * @param tokens the current-run row slice or live token-buffer slice to expand
     * @param protectDefined whether to retain the configured defined operator and its operand
     * @return an immutable slice over stable result rows
     * @throws NullPointerException if {@code tokens} is {@code null}
     * @throws IllegalArgumentException if the slice is foreign to the run
     * @throws IllegalStateException if the callback has ended
     */
    @NotNull
    TokenSlice expand(@NotNull final TokenSlice tokens, final boolean protectDefined);
}
