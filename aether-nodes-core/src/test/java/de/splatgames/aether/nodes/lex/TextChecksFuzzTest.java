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

package de.splatgames.aether.nodes.lex;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes bounded text checks against direct code-point scans.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TextChecksFuzzTest {

    @FuzzTest
    @DisplayName("text checks agree with direct code-point scans for arbitrary UTF-16 regions")
    void findAgreesWithScan(@NotNull final FuzzedDataProvider data) {
        final String text = data.consumeString(256);
        final int first = data.consumeInt(0, text.length());
        final int second = data.consumeInt(0, text.length());
        final int start = Math.min(first, second);
        final int end = Math.max(first, second);
        final int flow = TextChecks.findTextFlowControl(text, start, end);
        final int invisible = TextChecks.findInvisible(text, start, end);

        assertAll(
                () -> assertThat(flow).isEqualTo(scan(text, start, end, false)),
                () -> assertThat(invisible).isEqualTo(scan(text, start, end, true)),
                () -> assertThat(flow == -1 || (flow >= start && flow < end)).isTrue(),
                () -> assertThat(invisible == -1 || (invisible >= start && invisible < end)).isTrue());
    }

    /**
     * Finds the first matching code point through a literal reference loop.
     *
     * @param text the arbitrary UTF-16 input
     * @param start the inclusive valid offset
     * @param end the exclusive valid offset
     * @param invisible whether to test identifier-ignorable membership instead of text-flow controls
     * @return the first matching offset, or {@code -1}
     */
    private static int scan(@NotNull final String text, final int start, final int end, final boolean invisible) {
        int offset = start;
        while (offset < end) {
            final char first = text.charAt(offset);
            final int codePoint;
            if (Character.isHighSurrogate(first) && offset + 1 < end
                    && Character.isLowSurrogate(text.charAt(offset + 1))) {
                codePoint = Character.toCodePoint(first, text.charAt(offset + 1));
            } else {
                codePoint = first;
            }
            final boolean match = invisible
                    ? Character.isIdentifierIgnorable(codePoint) : CharClass.TEXT_FLOW_CONTROL.contains(codePoint);
            if (match) {
                return offset;
            }
            offset += Character.charCount(codePoint);
        }
        return -1;
    }
}
