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

package de.splatgames.aether.nodes.ide.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Tells which offsets of a text an editor can name.
 *
 * <p>An editor has no position between the two characters of a CR LF line break and none inside a surrogate pair. An
 * edit or a caret at such an offset would silently move to another place, and two different offsets could become one.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class TextPlaces {

    /**
     * Prevents construction of the static rule.
     */
    private TextPlaces() {
        throw new AssertionError("no instances");
    }

    /**
     * Reports whether an offset separates two characters that belong together.
     *
     * @param text the text
     * @param offset an offset in {@code 0..text.length()}
     * @return whether the offset lies inside a surrogate pair or a CR LF line break
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IndexOutOfBoundsException if {@code offset} lies outside the text
     */
    public static boolean splitsPair(@NotNull final String text, final int offset) {
        Objects.requireNonNull(text, "text");
        Objects.checkIndex(offset, text.length() + 1);
        if (offset == 0 || offset == text.length()) {
            return false;
        }
        final char first = text.charAt(offset - 1);
        final char second = text.charAt(offset);
        return Character.isSurrogatePair(first, second) || first == '\r' && second == '\n';
    }
}
