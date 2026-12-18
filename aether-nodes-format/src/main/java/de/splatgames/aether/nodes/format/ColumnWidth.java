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

package de.splatgames.aether.nodes.format;

import de.splatgames.aether.nodes.format.internal.StandardColumnWidth;
import de.splatgames.aether.nodes.format.internal.TerminalColumnWidth;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

/**
 * Measures one text document in the columns used for layout decisions.
 *
 * <h2>Implementer contract</h2>
 * Implementations are pure, deterministic, thread-safe, and return a non-negative value. Each text is measured as if it
 * starts at display column zero; the printer does not pass the current output column. A custom measure that returns a
 * negative value violates the contract and makes printing fail with {@link IllegalStateException}. An exception thrown
 * by a measure propagates unchanged.
 *
 * <h2>Built-in measures</h2>
 * {@link #codePoints()} is the printer default and counts Unicode code points. {@link #utf16Units()} counts Java string
 * units. {@link #terminal(int)} delegates terminal display rules to
 * {@link de.splatgames.aether.nodes.diagnostic.render.TextWidth}, including grapheme clusters, East Asian wide
 * characters, tab stops, and visible escape spellings for unsafe code points.
 *
 * <h2>Example</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=columnWidths :
 * final String text = "日本";
 * final int codePoints = ColumnWidth.codePoints().width(text);
 * final int utf16Units = ColumnWidth.utf16Units().width(text);
 * final int terminalColumns = ColumnWidth.terminal(4).width(text);
 * return codePoints + " " + utf16Units + " " + terminalColumns;
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PrintOptions#withColumnWidth(ColumnWidth)
 */
@FunctionalInterface
public interface ColumnWidth {

    /**
     * Measures a complete text sequence from display column zero.
     *
     * @param text the text to measure
     * @return a deterministic non-negative column width
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @Contract(pure = true)
    @Range(from = 0, to = Integer.MAX_VALUE)
    int width(@NotNull final CharSequence text);

    /**
     * Returns the shared Unicode code-point measure.
     *
     * <p>An unpaired surrogate counts as one code point.
     *
     * @return the shared code-point measure
     */
    @NotNull
    @Contract(pure = true)
    static ColumnWidth codePoints() {
        return StandardColumnWidth.CODE_POINTS;
    }

    /**
     * Returns the shared UTF-16 code-unit measure.
     *
     * @return the shared UTF-16 measure
     */
    @NotNull
    @Contract(pure = true)
    static ColumnWidth utf16Units() {
        return StandardColumnWidth.UTF16_UNITS;
    }

    /**
     * Creates a terminal display-width measure with fixed tab stops.
     *
     * <p>Measures with the same tab width compare equal and have equal hashes.
     *
     * @param tabWidth the tab stop width in {@code [1, 16]}
     * @return a new terminal display-width measure
     * @throws IllegalArgumentException if {@code tabWidth} is outside {@code [1, 16]}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static ColumnWidth terminal(@Range(from = 1, to = 16) final int tabWidth) {
        return new TerminalColumnWidth(tabWidth);
    }
}
