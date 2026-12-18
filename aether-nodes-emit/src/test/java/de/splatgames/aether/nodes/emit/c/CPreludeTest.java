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

package de.splatgames.aether.nodes.emit.c;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies exact prelude text, configuration value semantics and reserved-name coverage.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CPreludeTest {

    /**
     * Identifier scanner used after comments, quoted text and include paths are removed.
     */
    @NotNull
    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

    /**
     * Helper-local and compiler syntax names not owned by the package namespace.
     */
    @NotNull
    private static final Set<String> LOCAL_OR_COMPILER_NAMES = Set.of(
            "a", "b", "r", "s", "v", "bits", "define", "defined", "endif", "unused", "__attribute__",
            "__GNUC__");

    @Test
    @DisplayName("the standard prelude exactly matches the compiler-verified golden source")
    void matchesStandardGolden() throws IOException {
        final String expected = golden();
        final String actual = CPrelude.standard().text();

        assertAll(
                () -> assertThat(actual).isEqualTo(expected),
                () -> assertThat(actual).hasSize(9_315),
                () -> assertThat(actual.lines()).hasSize(74),
                () -> assertThat(actual).endsWith("\n"),
                () -> assertThat(actual.chars()).allMatch(character -> character <= 0x7F));
    }

    @Test
    @DisplayName("custom configuration inserts only its declarations and replaces all typed traps")
    void rendersCustomConfiguration() throws IOException {
        final String standard = golden();
        final String floatAssertion =
                "_Static_assert(DBL_MANT_DIG == 53, \"an prelude: double must be IEEE 754 binary64\");\n";
        final String inserted = floatAssertion
                + "_Static_assert(sizeof(void *) * CHAR_BIT == 64, "
                + "\"an prelude: pointers must have 64 bits\");\n"
                + "void my_trap(void);\n";
        final String expected = standard.replace(floatAssertion, inserted)
                .replace("abort();", "my_trap();");
        final CPrelude custom = CPrelude.standard().withPointerWidth(64).withTrapFunction("my_trap");

        assertAll(
                () -> assertThat(custom.text()).isEqualTo(expected),
                () -> assertThat(occurrences(standard, "abort();")).isEqualTo(48),
                () -> assertThat(occurrences(custom.text(), "my_trap();")).isEqualTo(48),
                () -> assertThat(custom.trapFunction()).isEqualTo("my_trap"),
                () -> assertThat(custom.pointerWidth()).isEqualTo(64));
    }

    @Test
    @DisplayName("configuration copies compare by trap and pointer width independent of call order")
    void hasConfigurationValueSemantics() {
        final CPrelude first = CPrelude.standard().withPointerWidth(64).withTrapFunction("t");
        final CPrelude second = CPrelude.standard().withTrapFunction("t").withPointerWidth(64);

        assertAll(
                () -> assertThat(CPrelude.standard()).isSameAs(CPrelude.standard()),
                () -> assertThat(CPrelude.standard().trapFunction()).isNull(),
                () -> assertThat(CPrelude.standard().pointerWidth()).isZero(),
                () -> assertThat(CPrelude.standard().withPointerWidth(32).text())
                        .contains("sizeof(void *) * CHAR_BIT == 32"),
                () -> assertThat(CPrelude.standard().toString())
                        .isEqualTo("CPrelude[trap=abort, pointerWidth=none]"),
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(first).isNotEqualTo(CPrelude.standard()),
                () -> assertThat(first.hashCode()).isEqualTo(second.hashCode()),
                () -> assertThat(first.toString()).isEqualTo("CPrelude[trap=t, pointerWidth=64]"));
    }

    @Test
    @DisplayName("invalid trap names and unsupported pointer widths are rejected")
    void rejectsInvalidConfiguration() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CPrelude.standard().withTrapFunction("abort")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CPrelude.standard().withTrapFunction("an_div_i32")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CPrelude.standard().withTrapFunction("a")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CPrelude.standard().withTrapFunction("b")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CPrelude.standard().withTrapFunction("r")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CPrelude.standard().withTrapFunction("s")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CPrelude.standard().withTrapFunction("v")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CPrelude.standard().withTrapFunction("bits")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CPrelude.standard().withTrapFunction("1trap")),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CPrelude.standard().withTrapFunction(null))
                        .withMessage("functionName"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CPrelude.standard().withPointerWidth(48))
                        .withMessage("pointer width must be 32 or 64, got 48"));
    }

    @Test
    @DisplayName("every package-owned identifier emitted by the standard prelude is reserved")
    void reservesEveryOwnedIdentifier() {
        final String source = CPrelude.standard().text()
                .replaceAll("(?s)/\\*.*?\\*/", " ")
                .replaceAll("(?m)^#include <[^>]+>$", " ")
                .replaceAll("\"(?:\\\\.|[^\"\\\\])*\"", " ");
        final Matcher matcher = IDENTIFIER.matcher(source);
        while (matcher.find()) {
            final String identifier = matcher.group();
            if (!LOCAL_OR_COMPILER_NAMES.contains(identifier)) {
                assertThat(CNames.isReserved(identifier)).as(identifier).isTrue();
            }
        }
    }

    /**
     * Loads the committed standard-prelude fixture as exact UTF-8 text.
     *
     * @return the golden source including its final LF
     * @throws IOException if the resource cannot be read
     */
    @NotNull
    private static String golden() throws IOException {
        try (final InputStream stream = CPreludeTest.class.getResourceAsStream("CPreludeTest/standard.c")) {
            if (stream == null) {
                throw new IOException("missing CPreludeTest/standard.c");
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /**
     * Counts non-overlapping occurrences of a fixed substring.
     *
     * @param text the text to inspect
     * @param needle the non-empty substring
     * @return the number of occurrences
     */
    private static int occurrences(@NotNull final String text, @NotNull final String needle) {
        int count = 0;
        int offset = 0;
        while ((offset = text.indexOf(needle, offset)) >= 0) {
            count++;
            offset += needle.length();
        }
        return count;
    }
}
