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

import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Exposes one procedural text-macro invocation during its callback.
 *
 * <p>The call site covers the complete opening delimiter through closing delimiter. Arguments are trimmed of spaces and
 * tabs and are empty when no argument list occurs. With full provenance, and for top-level invocations in every detail
 * mode, spans are exact. Nested invocations inside flattened or no-provenance pending expansion text expose the outer
 * top-level call site for every span. Consequently, calling {@link TextDirectiveContext#expand(Span, java.util.Set)}
 * with an entry from {@link #arguments()} expands that outer call site, not the nested argument. Use
 * {@link #argumentText(int)} when exact argument spelling is needed and {@link TextEmitter#argument(int)} to copy it
 * with correct provenance.
 *
 * <h2>Lifecycle and thread safety</h2>
 * A view is valid only during the procedural callback that receives it. Every accessor throws
 * {@link IllegalStateException} after that callback. Views are confined to one run's caller thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProceduralTextMacro#expand(TextInvocation, TextEmitter)
 */
@ApiStatus.NonExtendable
public interface TextInvocation {

    /**
     * Returns the invoked macro name.
     *
     * @return the exact case-sensitive name
     * @throws IllegalStateException if the callback has ended
     */
    @NotNull
    String name();

    /**
     * Returns the complete invocation span.
     *
     * @return the exact or documented top-level call site
     * @throws IllegalStateException if the callback has ended
     */
    @NotNull
    Span callSite();

    /**
     * Returns trimmed argument spans in positional order.
     *
     * @return an immutable empty list without an argument list, otherwise one entry per parsed argument
     * @throws IllegalStateException if the callback has ended
     */
    @NotNull
    @Unmodifiable
    List<Span> arguments();

    /**
     * Returns the exact trimmed argument text.
     *
     * @param index the zero-based argument index
     * @return the exact argument spelling, possibly empty
     * @throws IndexOutOfBoundsException if {@code index} is outside the argument list
     * @throws IllegalStateException if the callback has ended
     */
    @NotNull
    String argumentText(@Range(from = 0, to = Integer.MAX_VALUE) final int index);

    /**
     * Returns the callback-scoped run context at the invocation position.
     *
     * @return the active text directive context
     * @throws IllegalStateException if the callback has ended
     */
    @NotNull
    TextDirectiveContext context();
}
