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

package de.splatgames.aether.nodes.kit.lines;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

/**
 * Exposes one physical source line to a continuation strategy without allocating a value per line.
 *
 * <h2>Lifetime</h2>
 * A line is a repositioned flyweight valid only during the strategy callback that received it. A strategy must not
 * retain the object or any assumption about its accessor values after that callback returns. {@link #text()} is the
 * immutable text of the complete source unit and returns the same {@link String} instance on every call.
 *
 * <h2>Line model</h2>
 * Numbers are zero-based line-map indices. {@link #contentEnd()} excludes an LF, CRLF or lone CR terminator, while
 * {@link #end()} includes it. U+0085, U+2028 and U+2029 are ordinary content. Indentation consists only of U+0020 SPACE
 * and U+0009 CHARACTER TABULATION; each occupies one UTF-16 unit and a tab therefore contributes one to
 * {@link #indentWidth()}.
 *
 * <h2>Thread safety</h2>
 * Flyweights are confined to the reading thread and strategy callback.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Continuation
 */
@ApiStatus.NonExtendable
public interface PhysicalLine {

    /**
     * Returns the complete source-unit text retained by the reader.
     *
     * @return the same immutable string instance throughout reading
     */
    @Contract(pure = true)
    @NotNull
    String text();

    /**
     * Returns the zero-based physical line number.
     *
     * @return the source line-map index
     */
    @Contract(pure = true)
    @Range(from = 0, to = Integer.MAX_VALUE)
    int number();

    /**
     * Returns the inclusive physical-line start.
     *
     * @return a UTF-16 source offset
     */
    @Contract(pure = true)
    @Range(from = 0, to = Integer.MAX_VALUE)
    int start();

    /**
     * Returns the first content offset after spaces and tabs at the line start.
     *
     * @return an offset in {@code [start(), contentEnd()]}
     */
    @Contract(pure = true)
    @Range(from = 0, to = Integer.MAX_VALUE)
    int indentEnd();

    /**
     * Returns the indentation width in UTF-16 units.
     *
     * @return {@code indentEnd() - start()}; a tab counts one
     */
    @Contract(pure = true)
    @Range(from = 0, to = Integer.MAX_VALUE)
    int indentWidth();

    /**
     * Returns the exclusive content end before any physical terminator.
     *
     * @return a UTF-16 source offset at or after {@link #start()}
     */
    @Contract(pure = true)
    @Range(from = 0, to = Integer.MAX_VALUE)
    int contentEnd();

    /**
     * Returns the exclusive consumed end including an LF, CRLF or lone CR terminator.
     *
     * @return the following line start or source-text length
     */
    @Contract(pure = true)
    @Range(from = 0, to = Integer.MAX_VALUE)
    int end();

    /**
     * Reports whether indentation occupies the complete line content.
     *
     * @return {@code true} when {@code indentEnd() == contentEnd()}
     */
    @Contract(pure = true)
    boolean isBlank();

    /**
     * Reports whether no later non-virtual physical line exists.
     *
     * @return {@code true} for the final physical line visited by the reader
     */
    @Contract(pure = true)
    boolean isLast();
}
