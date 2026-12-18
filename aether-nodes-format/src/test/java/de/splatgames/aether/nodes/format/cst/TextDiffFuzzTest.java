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

package de.splatgames.aether.nodes.format.cst;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.SourceId;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes line splitting and edit-script reconstruction over CR, LF and repeated contents.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TextDiffFuzzTest {

    /**
     * Source unit used by all generated edits.
     */
    @NotNull
    private static final SourceId UNIT = SourceId.of(11);

    @FuzzTest
    @DisplayName("minimal edits always reproduce generated text without splitting line boundaries")
    void minimalEditsRoundTrip(@NotNull final byte[] data) {
        final Inputs inputs = decode(data);
        final List<TextEdit> edits = TextDiff.minimalEdits(UNIT, inputs.oldText, inputs.newText);

        assertAll(
                () -> assertThat(TextDiffTest.apply(inputs.oldText, edits)).isEqualTo(inputs.newText),
                () -> TextDiffTest.assertSortedAndNonOverlapping(edits),
                () -> assertLineBoundaries(inputs.oldText, edits),
                () -> {
                    if (inputs.oldText.equals(inputs.newText)) {
                        assertThat(edits).isEmpty();
                    }
                });
    }

    @Test
    @DisplayName("committed seeds cover CRLF conversion, overlapping prefix and suffix, and empty original text")
    void committedSeedsReachTheirShapes() throws IOException {
        final Inputs crlf = decode(seed("crlf-vs-lf"));
        final Inputs overlap = decode(seed("prefix-suffix-overlap"));
        final Inputs empty = decode(seed("empty-old"));

        assertAll(
                () -> assertThat(crlf.oldText).isEqualTo("a\r\n"),
                () -> assertThat(crlf.newText).isEqualTo("a\n"),
                () -> assertThat(overlap.oldText).isEqualTo("a\na\n"),
                () -> assertThat(overlap.newText).isEqualTo("a\n"),
                () -> assertThat(empty.oldText).isEmpty(),
                () -> assertThat(empty.newText).isEqualTo("a"));
    }

    /**
     * Splits fuzz bytes and maps each payload byte to a small line-sensitive alphabet.
     *
     * @param data raw fuzz input
     * @return two deterministic generated strings
     */
    @NotNull
    private static Inputs decode(@NotNull final byte[] data) {
        Objects.requireNonNull(data, "data");
        if (data.length == 0) {
            return new Inputs("", "");
        }
        final int payloadLength = data.length - 1;
        final int split = Byte.toUnsignedInt(data[0]) % (payloadLength + 1);
        final StringBuilder oldText = new StringBuilder(split);
        final StringBuilder newText = new StringBuilder(payloadLength - split);
        for (int index = 0; index < payloadLength; index++) {
            final char unit = switch (data[index + 1] & 3) {
                case 0 -> 'a';
                case 1 -> 'b';
                case 2 -> '\n';
                default -> '\r';
            };
            if (index < split) {
                oldText.append(unit);
            } else {
                newText.append(unit);
            }
        }
        return new Inputs(oldText.toString(), newText.toString());
    }

    /**
     * Verifies every edit endpoint is a physical line boundary and not the middle of CRLF.
     *
     * @param oldText original text defining edit coordinates
     * @param edits edits to inspect
     */
    private static void assertLineBoundaries(@NotNull final String oldText, @NotNull final List<TextEdit> edits) {
        for (final TextEdit edit : edits) {
            assertThat(isLineStart(oldText, edit.span().start())).isTrue();
            assertThat(isLineStart(oldText, edit.span().end())).isTrue();
            assertThat(splitsCrLf(oldText, edit.span().start())).isFalse();
            assertThat(splitsCrLf(oldText, edit.span().end())).isFalse();
        }
    }

    /**
     * Reports whether an offset begins a retained physical line or is the end sentinel.
     *
     * @param text text containing the offset
     * @param offset candidate line boundary
     * @return {@code true} for a valid line start or text end
     */
    private static boolean isLineStart(@NotNull final String text, final int offset) {
        if (offset == 0 || offset == text.length()) {
            return true;
        }
        final char previous = text.charAt(offset - 1);
        return previous == '\n' || previous == '\r' && text.charAt(offset) != '\n';
    }

    /**
     * Reports whether an offset separates CR from the LF of one terminator.
     *
     * @param text text containing the offset
     * @param offset candidate edit boundary
     * @return {@code true} only in the middle of CRLF
     */
    private static boolean splitsCrLf(@NotNull final String text, final int offset) {
        return offset > 0 && offset < text.length()
                && text.charAt(offset - 1) == '\r' && text.charAt(offset) == '\n';
    }

    /**
     * Loads one seed beside the fuzz target without a Jazzer driver implementation.
     *
     * @param name seed resource name
     * @return exact seed bytes
     * @throws IOException if the committed resource cannot be read
     */
    @NotNull
    private static byte[] seed(@NotNull final String name) throws IOException {
        final String path = "TextDiffFuzzTestInputs/minimalEditsRoundTrip/" + name;
        try (final InputStream input = Objects.requireNonNull(TextDiffFuzzTest.class.getResourceAsStream(path), path)) {
            return input.readAllBytes();
        }
    }

    /**
     * Stores the two strings decoded from one fuzz input.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Inputs {

        /**
         * Original generated text.
         */
        @NotNull
        private final String oldText;

        /**
         * Replacement generated text.
         */
        @NotNull
        private final String newText;

        /**
         * Captures generated inputs.
         *
         * @param oldText original text
         * @param newText replacement text
         */
        Inputs(@NotNull final String oldText, @NotNull final String newText) {
            this.oldText = Objects.requireNonNull(oldText, "oldText");
            this.newText = Objects.requireNonNull(newText, "newText");
        }
    }
}
