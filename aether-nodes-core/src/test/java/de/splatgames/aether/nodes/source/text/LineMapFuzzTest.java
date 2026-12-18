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

package de.splatgames.aether.nodes.source.text;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes line and column conversion invariants over arbitrary UTF-16 text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LineMapFuzzTest {

    private static final char[] ALPHABET = {
            'a', ' ', '\t', '\n', '\r', '\u00E9', '\u20AC', '\u0301', '\u200D',
            '\uD83D', '\uDE00', '\uD800', '\uDC00', '\u2028', '\u0085', '\u0600',
            '\u1100', '\u1161', '\u0915', '\u094D', '\uD83C', '\uDDE9'
    };

    @Test
    @DisplayName("regression inputs decode to their named line-map text")
    void regressionInputsDecodeToTheirNamedText() throws IOException {
        assertThat(textFromRegressionInput("crlf")).isEqualTo("a\r\nb");
        assertThat(textFromRegressionInput("surrogate-pair")).isEqualTo("a\uD801\uDC00b");
    }

    @FuzzTest
    @DisplayName("line-map operations preserve bounds and monotone columns for arbitrary UTF-16")
    void lineMapInvariants(@NotNull final FuzzedDataProvider data) {
        final StringBuilder value = new StringBuilder(Math.min(data.remainingBytes(), 4_096));
        while (data.remainingBytes() > 0 && value.length() < 4_096) {
            value.append(data.consumeBoolean() ? data.pickValue(ALPHABET) : data.consumeChar());
        }
        final String text = value.toString();
        final LineMap lines = SourceText.of("fuzz", text).lines();

        for (final ColumnUnit unit : ColumnUnit.values()) {
            int previousLine = -1;
            int previousColumn = -1;
            for (int offset = 0; offset <= text.length(); offset++) {
                final int line = lines.lineOf(offset);
                final int column = lines.column(offset, unit);
                final LineColumn position = lines.lineColumn(offset, unit);
                if (lines.lineStart(line) > offset) {
                    throw new AssertionError("line start exceeds offset");
                }
                if (line + 1 < lines.lineCount() && offset >= lines.lineEnd(line)) {
                    throw new AssertionError("offset reaches following line");
                }
                if (line == previousLine && column < previousColumn) {
                    throw new AssertionError("column decreased within a line");
                }
                if (position.line() != line || position.column() != column) {
                    throw new AssertionError("lineColumn disagrees with individual conversions");
                }
                previousLine = line;
                previousColumn = column;
            }
        }

        final int[] fixedColumns = {0, 1, Integer.MAX_VALUE};
        for (int line = 0; line <= lines.lineCount(); line++) {
            final int width = line < lines.lineCount()
                    ? lines.lineContentEnd(line) - lines.lineStart(line)
                    : 0;
            final int[] columns = {fixedColumns[0], fixedColumns[1], width, fixedColumns[2]};
            for (final ColumnUnit unit : ColumnUnit.values()) {
                for (final int column : columns) {
                    final int offset = lines.offsetOf(line, column, unit);
                    assertOffsetOnLine(lines, text.length(), line, offset);
                }
            }
        }

        final LineMap repeated = SourceText.of("repeat", text).lines();
        if (!lines.equals(repeated) || lines.hashCode() != repeated.hashCode()) {
            throw new AssertionError("equal text produced unequal maps");
        }
    }

    /**
     * Decodes a fixed-width {@code consumeBoolean}/{@code consumeChar} regression input from its trailing bytes.
     *
     * @param inputName the regression input resource name
     * @return the text reconstructed from the structured input
     * @throws IOException if the regression input cannot be read
     */
    @NotNull
    private static String textFromRegressionInput(@NotNull final String inputName) throws IOException {
        final String resourceName = "LineMapFuzzTestInputs/lineMapInvariants/" + inputName;
        final byte[] bytes;
        try (InputStream input = Objects.requireNonNull(LineMapFuzzTest.class.getResourceAsStream(resourceName),
                "input")) {
            bytes = input.readAllBytes();
        }

        final StringBuilder value = new StringBuilder(bytes.length / 3);
        int remaining = bytes.length;
        while (remaining > 0) {
            if ((bytes[--remaining] & 1) != 0 || remaining < 2) {
                throw new AssertionError("regression input does not select a complete character");
            }
            final int high = bytes[--remaining] & 0xFF;
            final int low = bytes[--remaining] & 0xFF;
            value.append((char) (high << Byte.SIZE | low));
        }
        return value.toString();
    }

    private static void assertOffsetOnLine(@NotNull final LineMap lines, final int textLength,
                                           final int line, final int offset) {
        if (line >= lines.lineCount()) {
            if (offset != textLength) {
                throw new AssertionError("line beyond map did not clamp to text end");
            }
            return;
        }
        if (offset < lines.lineStart(line) || offset > lines.lineContentEnd(line)) {
            throw new AssertionError("inverse offset escaped line content");
        }
    }
}
