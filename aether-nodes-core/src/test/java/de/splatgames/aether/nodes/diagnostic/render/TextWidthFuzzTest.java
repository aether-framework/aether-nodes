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

package de.splatgames.aether.nodes.diagnostic.render;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.diagnostic.render.internal.LineCells;
import de.splatgames.aether.nodes.diagnostic.render.internal.TextSanitizer;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Fuzzes display-width and prepared-line totality for arbitrary UTF-16 input.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TextWidthFuzzTest {

    @FuzzTest
    @DisplayName("display widths and prepared cells agree for arbitrary UTF-16 under both glyph sets")
    void displayWidthIsTotal(@NotNull final FuzzedDataProvider data) {
        final int tabWidth = data.consumeInt(1, 16);
        final String text = data.consumeRemainingAsString();
        final int[] starts = TextSanitizer.clusterStarts(text, 0, text.length());
        for (final GlyphSet glyphs : GlyphSet.values()) {
            final int width = TextWidth.displayWidth(text, 0, text.length(), tabWidth, glyphs);
            int sum = 0;
            for (int index = 0; index + 1 < starts.length; index++) {
                sum = saturatedAdd(sum, TextWidth.clusterWidth(
                        text, starts[index], starts[index + 1], sum, tabWidth, glyphs));
            }
            final LineCells cells = LineCells.prepare(text, 0, text.length(), tabWidth, glyphs);
            if (width < 0 || width != sum || cells.width() != width) {
                throw new AssertionError("width calculations disagree");
            }
            assertPreparedTextSafe(cells.text());
        }
    }

    @Test
    @DisplayName("prepared emoji tag sequences remain safe for both glyph sets")
    void acceptsPreparedEmojiTagSequences() {
        final String scotland = "🏴" + Character.toString(0xE0067) + Character.toString(0xE0062)
                + Character.toString(0xE0073) + Character.toString(0xE0063) + Character.toString(0xE0074)
                + Character.toString(0xE007F);

        for (final GlyphSet glyphs : GlyphSet.values()) {
            assertPreparedTextSafe(LineCells.prepare(scotland, 0, scotland.length(), 4, glyphs).text());
        }
    }

    private static void assertPreparedTextSafe(@NotNull final String text) {
        for (int index = 0; index < text.length();) {
            final int codePoint = text.codePointAt(index);
            if (codePoint < 0x20 || (TextWidth.requiresEscape(codePoint)
                    && !isEmojiFormattingCharacter(codePoint))) {
                throw new AssertionError("prepared text retained an unsafe code point: U+"
                        + Integer.toHexString(codePoint));
            }
            index += Character.charCount(codePoint);
        }
    }

    private static boolean isEmojiFormattingCharacter(final int codePoint) {
        return codePoint == 0x200D || (codePoint >= 0xE0020 && codePoint <= 0xE007F);
    }

    private static int saturatedAdd(final int left, final int right) {
        final long sum = (long) left + right;
        return sum >= Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) sum;
    }
}
