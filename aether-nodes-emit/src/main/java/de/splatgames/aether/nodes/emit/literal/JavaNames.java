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

package de.splatgames.aether.nodes.emit.literal;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;
import java.util.Set;

/**
 * Validates and injectively escapes Java identifiers and qualified names.
 *
 * <h2>Escaping</h2>
 * A valid, non-reserved name without a dollar sign is returned unchanged. Other names double literal dollar signs,
 * spell invalid code points as dollar-delimited upper-case hexadecimal values, and append a marker dollar sign to
 * keywords and restricted identifiers. The result is always a valid non-keyword Java identifier, and distinct inputs
 * remain distinct.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=javaIdentifiers :
 * return List.of(
 *         JavaNames.identifier("count"),
 *         JavaNames.identifier("class"),
 *         JavaNames.identifier("2nd value"),
 *         JavaNames.identifier("a$b"));
 * }
 * <!-- @formatter:on -->
 *
 * <p>Identifier validity follows the Unicode tables of the running JDK. Identifier-ignorable code points and lone
 * surrogates are always rejected even where {@link Character#isJavaIdentifierPart(int)} accepts them. Operations are
 * linear in the input's UTF-16 length, deterministic, stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JavaImports
 */
public final class JavaNames {

    /**
     * Reserved Java keywords plus the three literal tokens.
     */
    @NotNull
    private static final Set<String> KEYWORDS = Set.of(
            "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class", "const",
            "continue", "default", "do", "double", "else", "enum", "extends", "false", "final", "finally",
            "float", "for", "goto", "if", "implements", "import", "instanceof", "int", "interface", "long",
            "native", "new", "null", "package", "private", "protected", "public", "return", "short", "static",
            "strictfp", "super", "switch", "synchronized", "this", "throw", "throws", "transient", "true", "try",
            "void", "volatile", "while", "_");

    /**
     * Context-sensitive words forbidden in Java type or unqualified-method positions.
     */
    @NotNull
    private static final Set<String> RESTRICTED_IDENTIFIERS = Set.of("var", "yield", "record", "sealed", "permits");

    /**
     * Prevents construction of the name utility.
     */
    private JavaNames() {
        throw new AssertionError("no instances");
    }

    /**
     * Tests whether a word is a Java reserved keyword or literal token.
     *
     * @param word the exact, case-sensitive word to test
     * @return {@code true} for the 51 reserved keywords or {@code true}, {@code false} and {@code null}
     * @throws NullPointerException if {@code word} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isKeyword(@NotNull final String word) {
        return KEYWORDS.contains(Objects.requireNonNull(word, "word"));
    }

    /**
     * Tests whether a word is restricted in Java type or unqualified-method identifier positions.
     *
     * <p>The restricted set is {@code var}, {@code yield}, {@code record}, {@code sealed} and {@code permits}. Other
     * contextual words, including {@code module}, {@code exports}, {@code non-sealed}, {@code when} and {@code with},
     * remain ordinary identifiers in positions used by generated names.
     *
     * @param word the exact, case-sensitive word to test
     * @return {@code true} when the word needs an escape for unrestricted generated use
     * @throws NullPointerException if {@code word} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isRestrictedIdentifier(@NotNull final String word) {
        return RESTRICTED_IDENTIFIERS.contains(Objects.requireNonNull(word, "word"));
    }

    /**
     * Tests whether a name is one non-keyword Java identifier.
     *
     * <p>Restricted identifiers such as {@code var} are valid because the answer describes lexical identifier validity,
     * not every context-sensitive grammar position. The result depends on the running JDK's Unicode version.
     *
     * @param name the exact name to test
     * @return {@code true} when the non-empty name is a valid Java identifier and not a keyword
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isValidIdentifier(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        if (name.isEmpty() || isKeyword(name)) {
            return false;
        }
        int codePointIndex = 0;
        for (int index = 0; index < name.length();) {
            final char first = name.charAt(index);
            final int codePoint;
            final int units;
            if (Character.isHighSurrogate(first)
                    && index + 1 < name.length()
                    && Character.isLowSurrogate(name.charAt(index + 1))) {
                codePoint = Character.toCodePoint(first, name.charAt(index + 1));
                units = 2;
            } else {
                if (Character.isSurrogate(first)) {
                    return false;
                }
                codePoint = first;
                units = 1;
            }
            if (!(codePointIndex == 0 ? isIdentifierStart(codePoint) : isIdentifierPart(codePoint))) {
                return false;
            }
            index += units;
            codePointIndex++;
        }
        return true;
    }

    /**
     * Encodes any guest name as an injective Java identifier.
     *
     * <p>Examples include {@code class -> class$}, {@code class$ -> class$$}, {@code a b -> a$20$b},
     * {@code 2nd -> $32$nd}, an empty name to {@code $}, and U+1F600 to {@code $1F600$}. The same input always has the
     * same spelling. An unchanged input is returned as the same {@link String} instance.
     *
     * @param name the arbitrary UTF-16 guest name
     * @return a valid non-keyword Java identifier that uniquely represents {@code name}
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if the result would exceed 2,147,483,639 characters
     */
    @NotNull
    @Contract(pure = true)
    public static String identifier(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        return IdentifierEscaper.escape(
                name,
                JavaNames::isIdentifierStart,
                JavaNames::isIdentifierPart,
                word -> isKeyword(word) || isRestrictedIdentifier(word));
    }

    /**
     * Requires a dot-separated sequence of valid Java identifiers.
     *
     * <p>The unnamed package is represented elsewhere by an empty string; it is not a qualified name. Empty segments,
     * keywords and malformed Unicode are rejected. Restricted identifiers are accepted because type-name restrictions
     * are context-dependent and are not checked here.
     *
     * @param name the non-empty dot-separated qualified name to validate
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if any segment is empty or is not a valid Java identifier
     */
    public static void requireQualifiedName(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        int segmentIndex = 0;
        int segmentStart = 0;
        while (true) {
            int segmentEnd = segmentStart;
            while (segmentEnd < name.length() && name.charAt(segmentEnd) != '.') {
                segmentEnd++;
            }
            final String segment = name.substring(segmentStart, segmentEnd);
            if (!isValidIdentifier(segment)) {
                throw new IllegalArgumentException(name + " is not a qualified Java name: segment " + segmentIndex
                        + ' ' + JavaLiterals.string(segment) + " is not a valid identifier");
            }
            if (segmentEnd == name.length()) {
                return;
            }
            segmentStart = segmentEnd + 1;
            segmentIndex++;
        }
    }

    /**
     * Applies the generated-name start rule, excluding identifier-ignorable code points.
     *
     * @param codePoint the Unicode code point to test
     * @return whether the code point is safe at the beginning of a generated Java identifier
     */
    private static boolean isIdentifierStart(final int codePoint) {
        return Character.isJavaIdentifierStart(codePoint) && !Character.isIdentifierIgnorable(codePoint);
    }

    /**
     * Applies the generated-name part rule, excluding identifier-ignorable code points.
     *
     * @param codePoint the Unicode code point to test
     * @return whether the code point is safe after the beginning of a generated Java identifier
     */
    private static boolean isIdentifierPart(final int codePoint) {
        return Character.isJavaIdentifierPart(codePoint) && !Character.isIdentifierIgnorable(codePoint);
    }
}
