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
package de.splatgames.aether.nodes.lsp.convert;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes UTF-16 position conversion with line endings and malformed surrogate sequences.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PositionConverterFuzzTest {

    /**
     * UTF-16 units selected by fuzz nibbles.
     */
    @NotNull
    private static final char[] ALPHABET = {'a', '\r', '\n', '\uD801', '\uDC00', '́', 'é', 'x'};

    /**
     * Maximum text units decoded from one replay input.
     */
    private static final int MAX_TEXT_LENGTH = 256;

    @FuzzTest
    @DisplayName("non-splitting offsets round-trip and arbitrary positions always clamp")
    void roundTripsNonSplittingOffsets(@NotNull final byte[] data) {
        Objects.requireNonNull(data, "data");
        final int textLength = Math.min(data.length, MAX_TEXT_LENGTH);
        final StringBuilder contents = new StringBuilder(textLength);
        for (int index = 0; index < textLength; index++) {
            contents.append(ALPHABET[Byte.toUnsignedInt(data[index]) & 7]);
        }
        final String text = contents.toString();
        final PositionConverter converter = PositionConverter.of(SourceText.of("fuzz", text));

        for (int offset = 0; offset <= text.length(); offset++) {
            if (!splitsCrLf(text, offset) && !splitsSurrogatePair(text, offset)) {
                assertThat(converter.toOffset(converter.toPosition(offset))).isEqualTo(offset);
            }
        }

        final int first = data.length == 0 ? 0 : Byte.toUnsignedInt(data[data.length - 1]);
        final int second = data.length < 2 ? 0 : Byte.toUnsignedInt(data[data.length - 2]);
        final int third = data.length < 3 ? 0 : Byte.toUnsignedInt(data[data.length - 3]);
        final int fourth = data.length < 4 ? 0 : Byte.toUnsignedInt(data[data.length - 4]);
        final LspPosition start = new LspPosition(first, second);
        final LspPosition end = new LspPosition(third, fourth);
        final int offset = converter.toOffset(start);
        final TextRange range = converter.toTextRange(new LspRange(start, end));

        assertThat(offset).isBetween(0, text.length());
        assertThat(range.start()).isBetween(0, text.length());
        assertThat(range.end()).isBetween(range.start(), text.length());
    }

    /**
     * Reports whether an offset lies between a carriage return and line feed.
     *
     * @param text decoded text
     * @param offset candidate offset
     * @return whether the offset splits a CRLF sequence
     */
    private static boolean splitsCrLf(@NotNull final String text, final int offset) {
        return offset > 0 && offset < text.length()
                && text.charAt(offset - 1) == '\r' && text.charAt(offset) == '\n';
    }

    /**
     * Reports whether an offset lies inside a valid surrogate pair.
     *
     * @param text decoded text
     * @param offset candidate offset
     * @return whether the offset splits a surrogate pair
     */
    private static boolean splitsSurrogatePair(@NotNull final String text, final int offset) {
        return offset > 0 && offset < text.length()
                && Character.isHighSurrogate(text.charAt(offset - 1))
                && Character.isLowSurrogate(text.charAt(offset));
    }
}
