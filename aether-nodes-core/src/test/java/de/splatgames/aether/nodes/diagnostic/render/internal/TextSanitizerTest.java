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

package de.splatgames.aether.nodes.diagnostic.render.internal;

import de.splatgames.aether.nodes.diagnostic.render.GlyphSet;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies grapheme segmentation, visible escaping and cluster-safe message elision.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TextSanitizerTest {

    @Test
    @DisplayName("cluster starts match combining emoji regional CRLF and lone-surrogate boundaries")
    void segmentsRequiredCases() {
        assertAll(
                () -> assertThat(TextSanitizer.clusterStarts("éx", 0, 3))
                        .containsExactly(0, 2, 3),
                () -> assertThat(TextSanitizer.clusterStarts("👨‍👩‍👧", 0, 8))
                        .containsExactly(0, 8),
                () -> assertThat(TextSanitizer.clusterStarts("🇩🇪", 0, 4))
                        .containsExactly(0, 4),
                () -> assertThat(TextSanitizer.clusterStarts("❤️", 0, 2))
                        .containsExactly(0, 2),
                () -> assertThat(TextSanitizer.clusterStarts("a\r\nb", 0, 4))
                        .containsExactly(0, 1, 3, 4),
                () -> assertThat(TextSanitizer.clusterStarts("\uD83D", 0, 1))
                        .containsExactly(0, 1),
                () -> assertThat(TextSanitizer.clusterStarts("", 0, 0))
                        .containsExactly(0));
    }

    @Test
    @DisplayName("message sanitizing collapses each terminator cluster and names bidi controls")
    void sanitizesMessages() {
        assertAll(
                () -> assertThat(TextSanitizer.sanitizeMessage("a\r\nb", GlyphSet.UNICODE))
                        .isEqualTo("a b"),
                () -> assertThat(TextSanitizer.sanitizeMessage("a\n\nb", GlyphSet.UNICODE))
                        .isEqualTo("a  b"),
                () -> assertThat(TextSanitizer.sanitizeMessage("a\t\u000B\fb", GlyphSet.UNICODE))
                        .isEqualTo("a   b"),
                () -> assertThat(TextSanitizer.sanitizeMessage(
                                "bad" + Character.toString(0x202E) + "name", GlyphSet.UNICODE))
                        .isEqualTo("bad<U+202E>name"),
                () -> assertThat(TextSanitizer.sanitizeMessage("already clean", GlyphSet.UNICODE))
                        .isEqualTo("already clean"));
    }

    @Test
    @DisplayName("middle elision keeps only complete clusters within both side budgets")
    void elidesAtClusterBoundaries() {
        final String tenWide = "一二三四五六七八九十";

        assertAll(
                () -> assertThat(TextSanitizer.middleElide("short", 5, GlyphSet.ASCII))
                        .isEqualTo("short"),
                () -> assertThat(TextSanitizer.middleElide("abcdef", 5, GlyphSet.ASCII))
                        .isEqualTo("a...f"),
                () -> assertThat(TextSanitizer.middleElide(tenWide, 16, GlyphSet.UNICODE))
                        .isEqualTo("一二三…八九十"),
                () -> assertThat(TextSanitizer.middleElide("éabcdefé", 7, GlyphSet.ASCII))
                        .isEqualTo("éa...fé"),
                () -> assertThat(TextSanitizer.middleElide("abcdefghij", 0, GlyphSet.ASCII)).isEmpty(),
                () -> assertThat(TextSanitizer.middleElide("abcdefghij", 1, GlyphSet.ASCII)).isEqualTo("."),
                () -> assertThat(TextSanitizer.middleElide("abcdefghij", 2, GlyphSet.ASCII)).isEqualTo(".."),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> TextSanitizer.middleElide("x", -1, GlyphSet.ASCII)));
    }

    @Test
    @DisplayName("explicit escapes use upper-case at-least-four-digit hexadecimal")
    void appendsEscapes() {
        assertAll(
                () -> assertThat(escape(0x0007)).isEqualTo("<U+0007>"),
                () -> assertThat(escape(0x202E)).isEqualTo("<U+202E>"),
                () -> assertThat(escape(0x1F600)).isEqualTo("<U+1F600>"),
                () -> assertThat(escape(0x10FFFF)).isEqualTo("<U+10FFFF>"));
    }

    @Test
    @DisplayName("printable ASCII fast and grapheme paths produce identical widths")
    void fastAndSlowWidthsAgree() {
        final String ascii = "printable text";
        final String slow = "printable text́";

        assertAll(
                () -> assertThat(TextSanitizer.displayWidth(ascii, 0, ascii.length(), 4, GlyphSet.UNICODE))
                        .isEqualTo(14),
                () -> assertThat(TextSanitizer.displayWidth(slow, 0, slow.length(), 4, GlyphSet.UNICODE))
                        .isEqualTo(14));
    }

    @NotNull
    private static String escape(final int codePoint) {
        final StringBuilder result = new StringBuilder();
        TextSanitizer.appendEscape(result, codePoint);
        return result.toString();
    }
}
