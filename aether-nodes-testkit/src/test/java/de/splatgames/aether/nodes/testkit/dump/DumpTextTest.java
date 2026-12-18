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

package de.splatgames.aether.nodes.testkit.dump;

import de.splatgames.aether.nodes.syntax.SyntaxDump;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.lang.reflect.Constructor;
import java.lang.reflect.Modifier;
import java.nio.CharBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the complete dump escape vocabulary and its agreement with syntax dumps.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DumpTextTest {

    @ParameterizedTest(name = "{0}")
    @MethodSource("escapeCases")
    @DisplayName("escape applies the exact dump vocabulary")
    void escapesVocabulary(@NotNull final String description, @NotNull final String input,
                           @NotNull final String expected) {
        assertThat(DumpText.escape(input)).isEqualTo(expected);
    }

    @Test
    @DisplayName("empty and ordinary text remain equal")
    void ordinaryTextRemainsEqual() {
        final String empty = DumpText.escape("");

        assertAll(
                () -> assertThat(empty).isEmpty(),
                () -> assertThat(empty).isNotSameAs(""),
                () -> assertThat(DumpText.escape("abc")).isEqualTo("abc"));
    }

    @Test
    @DisplayName("escaping is not idempotent because backslashes are escaped again")
    void escapingIsNotIdempotent() {
        final String once = DumpText.escape("a\\b");
        final String twice = DumpText.escape(once);

        assertAll(
                () -> assertThat(once).isEqualTo("a\\\\b"),
                () -> assertThat(twice).isEqualTo("a\\\\\\\\b"));
    }

    @Test
    @DisplayName("escape accepts a non-String character sequence")
    void acceptsNonStringSequence() {
        assertThat(DumpText.escape(CharBuffer.wrap("a\nb"))).isEqualTo("a\\nb");
    }

    @Test
    @DisplayName("escape rejects null by parameter name")
    void rejectsNull() {
        assertThatNullPointerException()
                .isThrownBy(() -> DumpText.escape(null))
                .withMessage("text");
    }

    @Test
    @DisplayName("escaped output contains no raw unsafe control code unit")
    void containsNoRawUnsafeControl() {
        final StringBuilder input = new StringBuilder();
        for (int unit = 0; unit <= 0x009F; unit++) {
            input.append((char) unit);
        }

        final String escaped = DumpText.escape(input);

        for (int index = 0; index < escaped.length(); index++) {
            final char unit = escaped.charAt(index);
            assertThat(isUnsafeControl(unit)).as("unit at %s", index).isFalse();
        }
    }

    @Test
    @DisplayName("escape agrees with the syntax dump escaper across BMP boundaries")
    void agreesWithSyntaxDump() {
        final List<String> inputs = new ArrayList<>();
        for (int unit = 0; unit < 256; unit++) {
            inputs.add(unit(unit));
        }
        for (final int unit : List.of(
                0x00AD, 0x061C, 0x1680, 0x2000, 0x200A, 0x200B, 0x200F,
                0x2028, 0x2029, 0x202A, 0x202E, 0x202F, 0x205F, 0x2060,
                0x2064, 0x2065, 0x2066, 0x2069, 0x3000, 0xFEFF,
                0xD7FF, 0xD800, 0xDBFF, 0xDC00, 0xDFFF, 0xE000, 0xFFFF)) {
            inputs.add(unit(unit));
        }
        inputs.add(new String(Character.toChars(0x10437)));
        inputs.add(new String(new char[]{0xDC00, 0xD800}));

        for (final String input : inputs) {
            assertThat(DumpText.escape(input)).as("input units %s", codeUnits(input))
                    .isEqualTo(coreEscaped(input));
        }
    }

    @Test
    @DisplayName("utility class is final with one private constructor")
    void utilityShapeIsClosed() {
        final Constructor<?>[] constructors = DumpText.class.getDeclaredConstructors();

        assertAll(
                () -> assertThat(Modifier.isFinal(DumpText.class.getModifiers())).isTrue(),
                () -> assertThat(constructors).hasSize(1),
                () -> assertThat(Modifier.isPrivate(constructors[0].getModifiers())).isTrue());
    }

    /**
     * Supplies the literal escape table as independently named cases.
     *
     * @return complete boundary and special-character cases
     */
    @NotNull
    private static Stream<Arguments> escapeCases() {
        return Stream.of(
                Arguments.of("backslash", "\\", "\\\\"),
                Arguments.of("double quote", "\"", "\\\""),
                Arguments.of("line feed", "\n", "\\n"),
                Arguments.of("carriage return", "\r", "\\r"),
                Arguments.of("tab", "\t", "\\t"),
                Arguments.of("NUL", unit(0x0000), "\\u{0000}"),
                Arguments.of("unit separator", unit(0x001F), "\\u{001F}"),
                Arguments.of("delete", unit(0x007F), "\\u{007F}"),
                Arguments.of("C1 control", unit(0x009F), "\\u{009F}"),
                Arguments.of("no-break space", unit(0x00A0), unit(0x00A0)),
                Arguments.of("soft hyphen", unit(0x00AD), "\\u{00AD}"),
                Arguments.of("Arabic letter mark", unit(0x061C), "\\u{061C}"),
                Arguments.of("Ogham space", unit(0x1680), unit(0x1680)),
                Arguments.of("en quad", unit(0x2000), unit(0x2000)),
                Arguments.of("hair space", unit(0x200A), unit(0x200A)),
                Arguments.of("zero-width space", unit(0x200B), "\\u{200B}"),
                Arguments.of("right-to-left mark", unit(0x200F), "\\u{200F}"),
                Arguments.of("line separator", unit(0x2028), "\\u{2028}"),
                Arguments.of("paragraph separator", unit(0x2029), "\\u{2029}"),
                Arguments.of("left-to-right embedding", unit(0x202A), "\\u{202A}"),
                Arguments.of("right-to-left override", unit(0x202E), "\\u{202E}"),
                Arguments.of("narrow no-break space", unit(0x202F), unit(0x202F)),
                Arguments.of("medium mathematical space", unit(0x205F), unit(0x205F)),
                Arguments.of("word joiner", unit(0x2060), "\\u{2060}"),
                Arguments.of("invisible plus", unit(0x2064), "\\u{2064}"),
                Arguments.of("left-to-right isolate", unit(0x2066), "\\u{2066}"),
                Arguments.of("pop directional isolate", unit(0x2069), "\\u{2069}"),
                Arguments.of("ideographic space", unit(0x3000), unit(0x3000)),
                Arguments.of("byte order mark", unit(0xFEFF), "\\u{FEFF}"),
                Arguments.of("unpaired high surrogate", "a" + unit(0xD800) + "b", "a\\u{D800}b"),
                Arguments.of("unpaired low surrogate", "a" + unit(0xDC00) + "b", "a\\u{DC00}b"),
                Arguments.of("valid surrogate pair", new String(Character.toChars(0x10437)),
                        new String(Character.toChars(0x10437))),
                Arguments.of("reversed surrogates", unit(0xDC00) + unit(0xD800),
                        "\\u{DC00}\\u{D800}"));
    }

    /**
     * Creates a one-code-unit string without Java Unicode-escape translation.
     *
     * @param value the UTF-16 code-unit value
     * @return a one-code-unit string
     */
    @NotNull
    private static String unit(final int value) {
        return String.valueOf((char) value);
    }

    /**
     * Extracts the core syntax-dump escape result for one token text.
     *
     * @param text the exact token text
     * @return text between the token line's opening and closing quotes
     */
    @NotNull
    private static String coreEscaped(@NotNull final String text) {
        final GreenToken token = GreenToken.of(TinyLanguage.kind(TinyLanguage.TinyKind.IDENT), text);
        final GreenNode root = GreenNode.of(TinyLanguage.kind(TinyLanguage.TinyKind.ROOT), List.of(token));
        final String dump = SyntaxDump.indented(SyntaxTree.detached(root).root());
        final int opening = dump.indexOf('"');
        final int closing = dump.lastIndexOf('"');
        return dump.substring(opening + 1, closing);
    }

    /**
     * Renders code units as upper-case hexadecimal for assertion descriptions.
     *
     * @param text the text to describe
     * @return one four-digit field per code unit
     */
    @NotNull
    private static String codeUnits(@NotNull final String text) {
        final StringBuilder result = new StringBuilder();
        for (int index = 0; index < text.length(); index++) {
            if (!result.isEmpty()) {
                result.append(' ');
            }
            result.append(String.format("%04X", (int) text.charAt(index)));
        }
        return result.toString();
    }

    /**
     * Identifies raw control units forbidden in escaped output.
     *
     * @param unit the candidate code unit
     * @return {@code true} for unsafe C0 or C1 controls
     */
    private static boolean isUnsafeControl(final char unit) {
        return unit <= 0x0008
                || unit == 0x000B
                || unit == 0x000C
                || (unit >= 0x000E && unit <= 0x001F)
                || (unit >= 0x007F && unit <= 0x009F);
    }
}
