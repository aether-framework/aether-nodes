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

package de.splatgames.aether.nodes.preprocess.text;

import de.splatgames.aether.nodes.preprocess.directive.DirectiveContext;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Set;

/**
 * Extends a directive callback with text-macro access and bounded substitution expansion.
 *
 * <p>{@link #expand(Span, Set)} performs substitution only; it never recognizes directives. Protected names remain
 * verbatim. A call that changes no text returns the original range and creates no source unit. Full and flattened
 * provenance create a {@code DIRECTIVE} expansion unit; no-provenance mode returns the supplied range even when its
 * length differs from the expanded text. When a nested {@link TextInvocation} in flattened or no-provenance pending
 * text supplies one of its collapsed argument spans, expansion uses the outer top-level call site represented by that
 * span. Re-entrant expansion is limited to 64 calls and reports {@code AN0483} at the next level.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=textDirectiveExpand :
 * final Directive<TextDirectiveContext> expand = (context, line) -> {
 *     final ExpandedText text = context.expand(line.argument(), Set.of());
 *     if (text.text().isEmpty()) {
 *         final ErrorReported proof = context.diagnostics().error(
 *                 line.nameSpan(), "expand needs text");
 *         return new DirectiveOutcome.Failed(proof);
 *     }
 *     return new DirectiveOutcome.EmitText(text.text(), text.span());
 * };
 * return expand;
 * }
 * <!-- @formatter:on -->
 *
 * <p>All inherited services follow {@link DirectiveContext}'s callback lifecycle. Include entry and line remapping are
 * legal only from directive handlers, not condition evaluators or procedural macros. Presented-line computation uses
 * the same last-remap formula as {@link de.splatgames.aether.nodes.source.SourceMap#presumedPosition}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TextPreprocessor
 */
@ApiStatus.NonExtendable
public interface TextDirectiveContext extends DirectiveContext {

    /**
     * Returns the mutable current macro environment.
     *
     * @return the callback-scoped macro view
     * @throws IllegalStateException if the callback has ended
     */
    @NotNull
    TextMacroScope macros();

    /**
     * Expands substitutions inside one live source range.
     *
     * @param range the live, in-bounds range to expand
     * @param protectedNames names that remain verbatim during this call
     * @return the expanded text and its exact or documented provenance span
     * @throws NullPointerException if an argument or protected name is {@code null}
     * @throws IllegalArgumentException if {@code range} is not live and in bounds
     * @throws IllegalStateException if the callback has ended
     */
    @NotNull
    ExpandedText expand(@NotNull final Span range, @NotNull final Set<String> protectedNames);
}
