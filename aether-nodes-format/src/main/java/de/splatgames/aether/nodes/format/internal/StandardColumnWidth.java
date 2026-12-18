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

import de.splatgames.aether.nodes.format.ColumnWidth;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Implements the two stateless built-in width measures as shared enum constants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public enum StandardColumnWidth implements ColumnWidth {

    /**
     * Counts Unicode code points, including one count for an unpaired surrogate.
     */
    CODE_POINTS {
        /**
         * Counts code points in the complete sequence.
         *
         * @param text the text to measure from display column zero
         * @return the Unicode code-point count
         * @throws NullPointerException if {@code text} is {@code null}
         */
        @Override
        @Contract(pure = true)
        public int width(@NotNull final CharSequence text) {
            return Character.codePointCount(text, 0, text.length());
        }

        /**
         * Returns the public factory expression for this strategy.
         *
         * @return {@code "ColumnWidth.codePoints()"}
         */
        @NotNull
        @Override
        @Contract(pure = true)
        public String toString() {
            return "ColumnWidth.codePoints()";
        }
    },

    /**
     * Counts raw UTF-16 code units.
     */
    UTF16_UNITS {
        /**
         * Returns the sequence length in UTF-16 units.
         *
         * @param text the text to measure from display column zero
         * @return the UTF-16 length
         * @throws NullPointerException if {@code text} is {@code null}
         */
        @Override
        @Contract(pure = true)
        public int width(@NotNull final CharSequence text) {
            return text.length();
        }

        /**
         * Returns the public factory expression for this strategy.
         *
         * @return {@code "ColumnWidth.utf16Units()"}
         */
        @NotNull
        @Override
        @Contract(pure = true)
        public String toString() {
            return "ColumnWidth.utf16Units()";
        }
    }
}
