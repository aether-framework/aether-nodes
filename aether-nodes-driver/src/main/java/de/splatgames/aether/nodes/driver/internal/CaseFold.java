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

package de.splatgames.aether.nodes.driver.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.text.Normalizer;
import java.util.Objects;

/**
 * Supplies the conservative simple case fold used by portable collision checks.
 *
 * <p>The fold normalizes to NFC and maps each code point through upper case and then lower case. It is deliberately not
 * Unicode full case folding: {@code ß} and {@code SS} remain different. The operation detects likely collisions across
 * normalization-insensitive and case-insensitive file systems; it does not model any one file system exactly. JVM
 * class-output claims mirror the fold in {@code de.splatgames.aether.nodes.jvm.output.EntryClaims}; the copies remain
 * separate because the driver cannot be a dependency of the JVM backend. The utility is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class CaseFold {

    /**
     * Prevents construction of the stateless folding utility.
     */
    private CaseFold() {
    }

    /**
     * Applies the project's simple case fold to one Unicode code point.
     *
     * @param codePoint Unicode code point to fold
     * @return the lower case of the upper case mapping
     */
    @Contract(pure = true)
    public static int foldCodePoint(final int codePoint) {
        return Character.toLowerCase(Character.toUpperCase(codePoint));
    }

    /**
     * Normalizes and folds a portable path one code point at a time.
     *
     * @param path path text to fold
     * @return newly allocated NFC simple-folded text
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String foldPath(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        final String normalized = Normalizer.normalize(path, Normalizer.Form.NFC);
        final StringBuilder folded = new StringBuilder(normalized.length());
        for (int offset = 0; offset < normalized.length();) {
            final int codePoint = normalized.codePointAt(offset);
            folded.appendCodePoint(foldCodePoint(codePoint));
            offset += Character.charCount(codePoint);
        }
        return folded.toString();
    }
}
