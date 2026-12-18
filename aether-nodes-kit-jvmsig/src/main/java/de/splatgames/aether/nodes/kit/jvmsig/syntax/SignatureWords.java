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

package de.splatgames.aether.nodes.kit.jvmsig.syntax;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Classifies many Java word spellings into the two non-fixed token kinds used by the signature lexer.
 *
 * <p>The lookup compares source regions directly and allocates no substring. Fixed keyword kinds remain the
 * vocabulary's responsibility.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SignatureWords {

    /**
     * Prevents construction of the stateless lookup container.
     */
    private SignatureWords() {
        throw new AssertionError("no instances");
    }

    /**
     * Classifies a complete lexer-owned source region.
     *
     * @param text the complete source text
     * @param start the inclusive region start
     * @param end the exclusive region end
     * @return {@link SignatureKind#MODIFIER}, {@link SignatureKind#RESERVED}, or {@code null} for an identifier
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IndexOutOfBoundsException if the region is outside {@code text}
     */
    @Nullable
    @Contract(pure = true)
    static SignatureKind classify(@NotNull final String text, final int start, final int end) {
        if (isModifier(text, start, end)) {
            return SignatureKind.MODIFIER;
        }
        return isReserved(text, start, end) ? SignatureKind.RESERVED : null;
    }

    /**
     * Tests whether a source region is one of the modifiers sharing {@link SignatureKind#MODIFIER}.
     *
     * @param text the complete source text
     * @param start the inclusive region start
     * @param end the exclusive region end
     * @return {@code true} for exactly the supported modifier spellings
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IndexOutOfBoundsException if the region is outside {@code text}
     */
    @Contract(pure = true)
    static boolean isModifier(@NotNull final String text, final int start, final int end) {
        checkRegion(text, start, end);
        return switch (end - start) {
            case 6 -> matches(text, start, end, "public")
                    || matches(text, start, end, "static")
                    || matches(text, start, end, "native");
            case 7 -> matches(text, start, end, "private")
                    || matches(text, start, end, "default");
            case 8 -> matches(text, start, end, "abstract")
                    || matches(text, start, end, "volatile")
                    || matches(text, start, end, "strictfp");
            case 9 -> matches(text, start, end, "protected")
                    || matches(text, start, end, "transient");
            case 12 -> matches(text, start, end, "synchronized");
            default -> false;
        };
    }

    /**
     * Tests keywords and literal spellings excluded from identifiers that do not own a fixed vocabulary kind.
     *
     * @param text the validated complete source text
     * @param start the validated inclusive region start
     * @param end the validated exclusive region end
     * @return {@code true} for a remaining keyword or literal spelling excluded from identifiers
     */
    @Contract(pure = true)
    private static boolean isReserved(@NotNull final String text, final int start, final int end) {
        checkRegion(text, start, end);
        return switch (end - start) {
            case 1 -> matches(text, start, end, "_");
            case 2 -> matches(text, start, end, "do") || matches(text, start, end, "if");
            case 3 -> matches(text, start, end, "for")
                    || matches(text, start, end, "new")
                    || matches(text, start, end, "try");
            case 4 -> matches(text, start, end, "case")
                    || matches(text, start, end, "else")
                    || matches(text, start, end, "enum")
                    || matches(text, start, end, "goto")
                    || matches(text, start, end, "null")
                    || matches(text, start, end, "true");
            case 5 -> matches(text, start, end, "break")
                    || matches(text, start, end, "catch")
                    || matches(text, start, end, "const")
                    || matches(text, start, end, "false")
                    || matches(text, start, end, "throw")
                    || matches(text, start, end, "while");
            case 6 -> matches(text, start, end, "assert")
                    || matches(text, start, end, "import")
                    || matches(text, start, end, "return")
                    || matches(text, start, end, "switch");
            case 7 -> matches(text, start, end, "finally")
                    || matches(text, start, end, "package");
            case 8 -> matches(text, start, end, "continue");
            case 10 -> matches(text, start, end, "instanceof");
            default -> false;
        };
    }

    /**
     * Validates one source region before the length switch.
     *
     * @param text the source text
     * @param start the inclusive start
     * @param end the exclusive end
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IndexOutOfBoundsException if the region is outside {@code text}
     */
    private static void checkRegion(@NotNull final String text, final int start, final int end) {
        Objects.requireNonNull(text, "text");
        if (start < 0 || end < start || end > text.length()) {
            throw new IndexOutOfBoundsException("word region [" + start + ", " + end + ") outside text length "
                    + text.length());
        }
    }

    /**
     * Compares a validated region with one candidate of the same expected length.
     *
     * @param text the source text
     * @param start the inclusive region start
     * @param end the exclusive region end
     * @param candidate the complete candidate
     * @return {@code true} when the region equals the candidate
     */
    @Contract(pure = true)
    private static boolean matches(@NotNull final String text, final int start, final int end,
                                   @NotNull final String candidate) {
        return end - start == candidate.length() && text.regionMatches(start, candidate, 0, candidate.length());
    }
}
