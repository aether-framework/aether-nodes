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

package de.splatgames.aether.nodes.format.internal;

import de.splatgames.aether.nodes.diagnostic.render.TextWidth;
import de.splatgames.aether.nodes.format.ColumnWidth;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Measures renderer display columns with a fixed tab stop width.
 *
 * @param tabWidth the tab stop width in {@code [1, 16]}
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public record TerminalColumnWidth(@Range(from = 1, to = 16) int tabWidth) implements ColumnWidth {

    /**
     * Validates the tab stop width eagerly at factory time.
     *
     * @throws IllegalArgumentException if {@code tabWidth} is outside {@code [1, 16]}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public TerminalColumnWidth {
        if (tabWidth < 1 || tabWidth > 16) {
            throw new IllegalArgumentException("tabWidth must be in [1, 16]: " + tabWidth);
        }
    }

    /**
     * Measures grapheme clusters, tabs, wide characters, and escaped unsafe code points.
     *
     * @param text the text to measure from display column zero
     * @return the terminal display width
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @Override
    @Contract(pure = true)
    public int width(@NotNull final CharSequence text) {
        Objects.requireNonNull(text, "text");
        return TextWidth.displayWidth(text, 0, text.length(), this.tabWidth);
    }

    /**
     * Returns the corresponding public factory expression.
     *
     * @return a bounded strategy description
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "ColumnWidth.terminal(" + this.tabWidth + ")";
    }
}
