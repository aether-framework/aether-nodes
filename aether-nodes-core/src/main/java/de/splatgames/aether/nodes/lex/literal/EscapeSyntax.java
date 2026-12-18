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

package de.splatgames.aether.nodes.lex.literal;

import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.Objects;

/**
 * Defines an immutable set of simple and numeric escape forms for literal decoding.
 *
 * <p>{@link #none()} starts with backslash as the escape character and no accepted sequence. {@link #javaLike()} adds
 * the Java single-character escapes, Java octal escapes and exactly four hexadecimal digits after {@code u}; it does
 * not include line continuation. Persistent {@code with*} methods return new syntax values without changing their
 * receiver.
 * A simple key cannot overlap an enabled numeric form, making every sequence unambiguous.
 *
 * <h2>Custom syntax</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=customEscapes :
 * final EscapeSyntax gitConfig = EscapeSyntax.none()
 *         .withSimple('"', '"')
 *         .withSimple('\\', '\\')
 *         .withSimple('n', '\n')
 *         .withSimple('t', '\t')
 *         .withSimple('b', '\b');
 * final String source = "path = \"C:\\\\tools\\x\"";
 * final List<String> problems = new ArrayList<>();
 * final String decoded = Escapes.decode(source, 8, 19, gitConfig,
 *         (start, end, problem) -> problems.add(problem + " at " + start + ".." + end));
 * if (!problems.equals(List.of("UNKNOWN_ESCAPE at 17..19"))) {
 *     throw new IllegalStateException("unexpected escape reports: " + problems);
 * }
 * // decoded is "C:\tools\x"; the unknown escape remains verbatim.
 * return decoded;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Internal mapping arrays are never exposed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Escapes#decode(String, int, int, EscapeSyntax, EscapeProblemSink)
 */
public final class EscapeSyntax {

    /**
     * Bit selecting exactly four hexadecimal digits after {@code u}.
     */
    private static final int UNICODE4 = 1;

    /**
     * Bit selecting one through six braced hexadecimal digits after {@code u}.
     */
    private static final int UNICODE_BRACED = 1 << 1;

    /**
     * Bit selecting exactly two hexadecimal digits after {@code x}.
     */
    private static final int HEX2 = 1 << 2;

    /**
     * Bit selecting Java-style octal escapes.
     */
    private static final int OCTAL = 1 << 3;

    /**
     * Bit selecting LF, CRLF and CR line continuation.
     */
    private static final int LINE_CONTINUATION = 1 << 4;

    /**
     * Upper-case digits used for locale-independent code-unit rendering.
     */
    @NotNull
    private static final char[] HEX = "0123456789ABCDEF".toCharArray();

    /**
     * Shared syntax with no accepted escape sequence.
     */
    @NotNull
    private static final EscapeSyntax NONE = new EscapeSyntax('\\', new char[0], new char[0], 0);

    /**
     * Shared Java-like syntax.
     */
    @NotNull
    private static final EscapeSyntax JAVA_LIKE = createJavaLike();

    /**
     * Character introducing every configured escape sequence.
     */
    private final char escape;

    /**
     * Sorted, distinct characters accepted as simple escape keys.
     */
    @NotNull
    private final char[] keys;

    /**
     * Replacement code units parallel to {@link #keys}.
     */
    @NotNull
    private final char[] replacements;

    /**
     * Bit set of enabled structured escape forms.
     */
    private final int forms;

    /**
     * Creates an immutable syntax from already sorted parallel mappings.
     *
     * @param escape the sequence-introducing character
     * @param keys the sorted simple escape keys
     * @param replacements the replacements parallel to {@code keys}
     * @param forms the enabled-form bit set
     * @throws NullPointerException if {@code keys} or {@code replacements} is {@code null}
     */
    private EscapeSyntax(final char escape, @NotNull final char[] keys,
                         @NotNull final char[] replacements, final int forms) {
        this.escape = escape;
        this.keys = Objects.requireNonNull(keys, "keys").clone();
        this.replacements = Objects.requireNonNull(replacements, "replacements").clone();
        this.forms = forms;
    }

    /**
     * Returns the shared syntax with backslash as escape character and no accepted sequence.
     *
     * <p>A decoder using this syntax reports an unknown escape for backslash followed by another code point and a
     * dangling escape for a final backslash. Raw strings bypass decoding rather than using this value.
     *
     * @return the shared empty syntax
     */
    @NotNull
    @Contract(pure = true)
    public static EscapeSyntax none() {
        return NONE;
    }

    /**
     * Returns the shared Java-like string and character literal syntax.
     *
     * <p>The simple keys are {@code b}, {@code s}, {@code t}, {@code n}, {@code f}, {@code r}, double quote, single
     * quote and backslash. Java octal escapes and exactly-four-digit Unicode escapes are enabled. Line continuation is
     * not enabled.
     *
     * @return the shared Java-like syntax
     */
    @NotNull
    @Contract(pure = true)
    public static EscapeSyntax javaLike() {
        return JAVA_LIKE;
    }

    /**
     * Returns a syntax mapping one character after the escape character to one replacement code unit.
     *
     * <p>An existing mapping for {@code escape} is replaced. A simple key cannot be {@code u}, {@code x}, an octal
     * digit or a line terminator when the corresponding structured form is enabled. The configured escape character may
     * itself be a simple key.
     *
     * @param escape the character after the sequence-introducing character
     * @param replacement the replacement UTF-16 code unit
     * @return a new syntax containing the mapping
     * @throws IllegalArgumentException if either argument is a surrogate or the key conflicts with an enabled form
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_, _ -> new", pure = true)
    public EscapeSyntax withSimple(final char escape, final char replacement) {
        checkNotSurrogate(escape, "escape");
        checkNotSurrogate(replacement, "replacement");
        if (this.claimedByForm(escape)) {
            throw new IllegalArgumentException("simple escape " + codeUnit(escape)
                    + " conflicts with an enabled escape form");
        }

        final int found = Arrays.binarySearch(this.keys, escape);
        if (found >= 0) {
            final char[] changed = this.replacements.clone();
            changed[found] = replacement;
            return new EscapeSyntax(this.escape, this.keys, changed, this.forms);
        }

        final int insertion = -found - 1;
        final char[] newKeys = new char[this.keys.length + 1];
        final char[] newReplacements = new char[this.replacements.length + 1];
        System.arraycopy(this.keys, 0, newKeys, 0, insertion);
        System.arraycopy(this.replacements, 0, newReplacements, 0, insertion);
        newKeys[insertion] = escape;
        newReplacements[insertion] = replacement;
        System.arraycopy(this.keys, insertion, newKeys, insertion + 1, this.keys.length - insertion);
        System.arraycopy(this.replacements, insertion, newReplacements, insertion + 1,
                this.replacements.length - insertion);
        return new EscapeSyntax(this.escape, newKeys, newReplacements, this.forms);
    }

    /**
     * Returns a syntax accepting exactly four hexadecimal digits after {@code u}.
     *
     * <p>A high-surrogate escape pairs only with an immediately following escape of the same four-digit form that
     * represents a low surrogate. Other surrogate values are reported as malformed during decoding.
     *
     * @return a new syntax with the four-digit Unicode form enabled
     * @throws IllegalArgumentException if {@code u} is already a simple key
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "-> new", pure = true)
    public EscapeSyntax withUnicode4() {
        this.checkFormConflict('u');
        return new EscapeSyntax(this.escape, this.keys, this.replacements, this.forms | UNICODE4);
    }

    /**
     * Returns a syntax accepting one through six hexadecimal digits in braces after {@code u}.
     *
     * <p>The decoded integer must be a Unicode scalar value: at most {@link Character#MAX_CODE_POINT} and not a
     * surrogate. When both Unicode forms are enabled, an opening brace selects this form and every other character
     * selects the four-digit form.
     *
     * @return a new syntax with the braced Unicode form enabled
     * @throws IllegalArgumentException if {@code u} is already a simple key
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "-> new", pure = true)
    public EscapeSyntax withUnicodeBraced() {
        this.checkFormConflict('u');
        return new EscapeSyntax(this.escape, this.keys, this.replacements, this.forms | UNICODE_BRACED);
    }

    /**
     * Returns a syntax accepting exactly two hexadecimal digits after {@code x}.
     *
     * @return a new syntax with the two-digit hexadecimal form enabled
     * @throws IllegalArgumentException if {@code x} is already a simple key
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "-> new", pure = true)
    public EscapeSyntax withHex2() {
        this.checkFormConflict('x');
        return new EscapeSyntax(this.escape, this.keys, this.replacements, this.forms | HEX2);
    }

    /**
     * Returns a syntax accepting Java-style greedy octal escapes.
     *
     * <p>One or two octal digits are consumed. A third is consumed only when the first digit is {@code 0} through
     * {@code 3}, keeping every result within one byte.
     *
     * @return a new syntax with the octal form enabled
     * @throws IllegalArgumentException if an octal digit is already a simple key
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "-> new", pure = true)
    public EscapeSyntax withOctal() {
        for (char key = '0'; key <= '7'; key++) {
            this.checkFormConflict(key);
        }
        return new EscapeSyntax(this.escape, this.keys, this.replacements, this.forms | OCTAL);
    }

    /**
     * Returns a syntax that removes the escape character followed by LF, CRLF or CR.
     *
     * <p>Whitespace after the line terminator remains ordinary input.
     *
     * @return a new syntax with line continuation enabled
     * @throws IllegalArgumentException if LF or CR is already a simple key
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "-> new", pure = true)
    public EscapeSyntax withLineContinuation() {
        this.checkFormConflict('\n');
        this.checkFormConflict('\r');
        return new EscapeSyntax(this.escape, this.keys, this.replacements, this.forms | LINE_CONTINUATION);
    }

    /**
     * Returns a syntax using another sequence-introducing character.
     *
     * <p>Simple keys and structured forms are retained unchanged because they describe characters after the introducer.
     * In particular, changing the Java-like introducer does not create a self-escape for the new character.
     *
     * @param escape the new sequence-introducing UTF-16 code unit
     * @return a new syntax with the requested escape character
     * @throws IllegalArgumentException if {@code escape} is a surrogate
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public EscapeSyntax withEscapeCharacter(final char escape) {
        checkNotSurrogate(escape, "escape");
        return new EscapeSyntax(escape, this.keys, this.replacements, this.forms);
    }

    /**
     * Returns the character introducing every sequence.
     *
     * @return the configured escape character
     */
    @Contract(pure = true)
    char escapeCharacter() {
        return this.escape;
    }

    /**
     * Reports whether the exactly-four-digit Unicode form is enabled.
     *
     * @return {@code true} when the form is enabled
     */
    @Contract(pure = true)
    boolean hasUnicode4() {
        return (this.forms & UNICODE4) != 0;
    }

    /**
     * Reports whether the braced Unicode form is enabled.
     *
     * @return {@code true} when the form is enabled
     */
    @Contract(pure = true)
    boolean hasUnicodeBraced() {
        return (this.forms & UNICODE_BRACED) != 0;
    }

    /**
     * Reports whether the two-digit hexadecimal form is enabled.
     *
     * @return {@code true} when the form is enabled
     */
    @Contract(pure = true)
    boolean hasHex2() {
        return (this.forms & HEX2) != 0;
    }

    /**
     * Reports whether Java-style octal escapes are enabled.
     *
     * @return {@code true} when the form is enabled
     */
    @Contract(pure = true)
    boolean hasOctal() {
        return (this.forms & OCTAL) != 0;
    }

    /**
     * Reports whether line continuation is enabled.
     *
     * @return {@code true} when the form is enabled
     */
    @Contract(pure = true)
    boolean hasLineContinuation() {
        return (this.forms & LINE_CONTINUATION) != 0;
    }

    /**
     * Finds the replacement for one simple key without exposing the mapping arrays.
     *
     * @param key the character following the escape character
     * @return the replacement code unit as a non-negative integer, or {@code -1} when absent
     */
    @Contract(pure = true)
    int replacementOf(final char key) {
        final int index = Arrays.binarySearch(this.keys, key);
        return index >= 0 ? this.replacements[index] : -1;
    }

    /**
     * Compares the escape character, form set and sorted simple mappings structurally.
     *
     * @param other the object to compare
     * @return {@code true} if {@code other} defines the same syntax
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof EscapeSyntax that)) {
            return false;
        }
        return this.escape == that.escape
                && this.forms == that.forms
                && Arrays.equals(this.keys, that.keys)
                && Arrays.equals(this.replacements, that.replacements);
    }

    /**
     * Computes a structural hash from the same state used by {@link #equals(Object)}.
     *
     * @return the deterministic structural hash code
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        int result = Character.hashCode(this.escape);
        result = 31 * result + this.forms;
        result = 31 * result + Arrays.hashCode(this.keys);
        result = 31 * result + Arrays.hashCode(this.replacements);
        return result;
    }

    /**
     * Renders a bounded, locale-independent description of the syntax.
     *
     * <p>Simple mappings are sorted by key and represented as upper-case {@code U+XXXX} code units. At most 64 mappings
     * are rendered, followed by the number omitted. Forms appear in Unicode-four, Unicode-braced, hexadecimal-two,
     * octal and line-continuation order.
     *
     * @return the bounded structural description
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        final StringBuilder result = new StringBuilder(128);
        result.append("EscapeSyntax[escape=");
        appendCodeUnit(result, this.escape);
        result.append(", simple=[");
        final int shown = Math.min(this.keys.length, 64);
        for (int index = 0; index < shown; index++) {
            if (index > 0) {
                result.append(", ");
            }
            appendCodeUnit(result, this.keys[index]);
            result.append("->");
            appendCodeUnit(result, this.replacements[index]);
        }
        if (this.keys.length > shown) {
            if (shown > 0) {
                result.append(", ");
            }
            result.append("... (").append(this.keys.length - shown).append(" more)");
        }
        result.append("], forms=[");
        boolean separatorNeeded = false;
        separatorNeeded = this.appendForm(result, separatorNeeded, UNICODE4, "unicode4");
        separatorNeeded = this.appendForm(result, separatorNeeded, UNICODE_BRACED, "unicodeBraced");
        separatorNeeded = this.appendForm(result, separatorNeeded, HEX2, "hex2");
        separatorNeeded = this.appendForm(result, separatorNeeded, OCTAL, "octal");
        this.appendForm(result, separatorNeeded, LINE_CONTINUATION, "lineContinuation");
        return result.append("]]").toString();
    }

    /**
     * Builds the shared Java-like syntax without exposing partially initialized static state.
     *
     * @return the complete Java-like syntax
     */
    @NotNull
    private static EscapeSyntax createJavaLike() {
        return NONE.withSimple('b', '\b')
                .withSimple('s', ' ')
                .withSimple('t', '\t')
                .withSimple('n', '\n')
                .withSimple('f', '\f')
                .withSimple('r', '\r')
                .withSimple('"', '"')
                .withSimple('\'', '\'')
                .withSimple('\\', '\\')
                .withOctal()
                .withUnicode4();
    }

    /**
     * Reports whether an enabled structured form owns a proposed simple key.
     *
     * @param key the proposed simple key
     * @return {@code true} when an enabled form claims the key
     */
    @Contract(pure = true)
    private boolean claimedByForm(final char key) {
        if (key == 'u' && (this.hasUnicode4() || this.hasUnicodeBraced())) {
            return true;
        }
        if (key == 'x' && this.hasHex2()) {
            return true;
        }
        if (key >= '0' && key <= '7' && this.hasOctal()) {
            return true;
        }
        return (key == '\n' || key == '\r') && this.hasLineContinuation();
    }

    /**
     * Rejects enabling a form whose selector is already a simple key.
     *
     * @param key the character claimed by the form
     * @throws IllegalArgumentException if {@code key} is a configured simple escape
     */
    private void checkFormConflict(final char key) {
        if (Arrays.binarySearch(this.keys, key) >= 0) {
            throw new IllegalArgumentException("escape form conflicts with the simple escape " + codeUnit(key));
        }
    }

    /**
     * Rejects surrogate configuration code units with a stable, locale-independent message.
     *
     * @param character the proposed configuration character
     * @param role the argument name used in the message
     * @throws NullPointerException if {@code role} is {@code null}
     * @throws IllegalArgumentException if {@code character} is a surrogate
     */
    private static void checkNotSurrogate(final char character, @NotNull final String role) {
        Objects.requireNonNull(role, "role");
        if (Character.isSurrogate(character)) {
            throw new IllegalArgumentException(role + " must not be a surrogate: " + codeUnit(character));
        }
    }

    /**
     * Produces the fixed-width upper-case label used in messages and rendering.
     *
     * @param character the UTF-16 code unit to render
     * @return the six-character {@code U+XXXX} label
     */
    @NotNull
    @Contract(pure = true)
    private static String codeUnit(final char character) {
        final StringBuilder result = new StringBuilder(6);
        appendCodeUnit(result, character);
        return result.toString();
    }

    /**
     * Appends one fixed-width upper-case UTF-16 code-unit label.
     *
     * @param result the destination builder
     * @param character the UTF-16 code unit to append
     * @throws NullPointerException if {@code result} is {@code null}
     */
    private static void appendCodeUnit(@NotNull final StringBuilder result, final char character) {
        Objects.requireNonNull(result, "result");
        result.append("U+")
                .append(HEX[character >>> 12])
                .append(HEX[character >>> 8 & 0xF])
                .append(HEX[character >>> 4 & 0xF])
                .append(HEX[character & 0xF]);
    }

    /**
     * Appends one enabled form name with comma separation.
     *
     * @param result the destination builder
     * @param separatorNeeded whether an earlier name was appended
     * @param form the bit identifying the form
     * @param name the stable rendered form name
     * @return {@code true} when a name has been appended before or during this call
     * @throws NullPointerException if {@code result} or {@code name} is {@code null}
     */
    private boolean appendForm(@NotNull final StringBuilder result, final boolean separatorNeeded,
                               final int form, @NotNull final String name) {
        Objects.requireNonNull(result, "result");
        Objects.requireNonNull(name, "name");
        if ((this.forms & form) == 0) {
            return separatorNeeded;
        }
        if (separatorNeeded) {
            result.append(", ");
        }
        result.append(name);
        return true;
    }
}
