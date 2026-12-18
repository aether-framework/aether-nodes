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

import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

/**
 * Exposes one collected procedural token-macro invocation during its callback.
 *
 * <p>Raw arguments retain their collected token rows. Expanded arguments are pre-expanded in isolation, memoized by
 * index, and cannot consume tokens after the argument. Argument slices remain readable after the callback so they may
 * be stored in a definition; every method on the invocation view itself is callback-scoped.
 *
 * <h2>Lifecycle and thread safety</h2>
 * Every accessor throws {@link IllegalStateException} after the callback. Views are confined to one run's caller
 * thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProceduralMacro#expand(MacroInvocation, TokenEmitter)
 */
@ApiStatus.NonExtendable
public interface MacroInvocation {

    /**
     * Returns the invoked exact name.
     *
     * @return the case-sensitive macro name
     * @throws IllegalStateException if the callback has ended
     */
    @NotNull
    String name();

    /**
     * Returns the input location of the macro-name token.
     *
     * <p>The result identifies the token that invoked this macro and is therefore independent of the requested output
     * provenance detail. It is the location used by {@link #presumedLine()} and {@link #presumedName()}.
     *
     * @return a live source-map span
     * @throws IllegalStateException if the callback has ended
     */
    @NotNull
    Span nameSpan();

    /**
     * Returns the name through closing delimiter when both locations share one ordered unit.
     *
     * @return the complete live call-site span, or {@link #nameSpan()} when no single-unit cover exists
     * @throws IllegalStateException if the callback has ended
     */
    @NotNull
    Span callSite();

    /**
     * Returns the collected argument count dictated by the invocation shape.
     *
     * @return the non-negative argument count
     * @throws IllegalStateException if the callback has ended
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    int argumentCount();

    /**
     * Returns one raw unexpanded argument.
     *
     * @param index the zero-based argument index
     * @return an immutable slice over stable engine rows
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, argumentCount())}
     * @throws IllegalStateException if the callback has ended
     */
    @NotNull
    TokenSlice argument(@Range(from = 0, to = Integer.MAX_VALUE) final int index);

    /**
     * Returns one memoized argument after isolated macro expansion.
     *
     * <p>The scan contributes one active pre-expansion and one callback re-entry level to nested expansion-depth
     * checks, in addition to the depth carried by the scanned token.
     *
     * @param index the zero-based argument index
     * @return an immutable slice over stable expanded rows
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, argumentCount())}
     * @throws IllegalStateException if the callback has ended
     */
    @NotNull
    TokenSlice expandedArgument(@Range(from = 0, to = Integer.MAX_VALUE) final int index);

    /**
     * Returns the one-based presumed line of the macro-name location.
     *
     * @return the positive remapped source line
     * @throws IllegalStateException if the callback has ended
     */
    @Range(from = 1, to = Integer.MAX_VALUE)
    int presumedLine();

    /**
     * Returns the presumed source name at the macro-name location.
     *
     * @return the remapped or physical source name
     * @throws IllegalStateException if the callback has ended
     */
    @NotNull
    String presumedName();

    /**
     * Returns the callback-scoped token directive context.
     *
     * @return the current run services
     * @throws IllegalStateException if the callback has ended
     */
    @NotNull
    TokenDirectiveContext context();
}
