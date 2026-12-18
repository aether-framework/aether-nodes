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

package de.splatgames.aether.nodes.tree.internal;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

/**
 * Fuzzes escaping for exact UTF-16 round trips and removal of raw forbidden units.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StringEscapesFuzzTest {

    @FuzzTest
    @DisplayName("escaped strings round trip and contain no raw escaped code unit")
    void escapeRoundTrips(@NotNull final FuzzedDataProvider data) {
        final String input = data.consumeRemainingAsString();
        final String escaped = StringEscapes.escape(input);
        if (!StringEscapesTest.unescape(escaped).equals(input)) {
            throw new AssertionError("escaped string does not round trip");
        }
        if (!StringEscapes.escape(input).equals(escaped)) {
            throw new AssertionError("escaping is not deterministic");
        }
        assertNoRawForbiddenUnit(escaped);

        final StringBuilder quoted = new StringBuilder();
        StringEscapes.appendQuoted(quoted, input);
        if (!quoted.toString().equals('"' + escaped + '"')) {
            throw new AssertionError("quoted escaping differs from escaped content with outer quotes");
        }
    }

    /**
     * Rejects an unescaped unit from the public escape table.
     *
     * @param escaped the emitted content without outer quotes
     */
    private static void assertNoRawForbiddenUnit(@NotNull final String escaped) {
        for (int index = 0; index < escaped.length(); index++) {
            final char unit = escaped.charAt(index);
            if (unit == '\\') {
                final char marker = escaped.charAt(++index);
                if (marker == 'u') {
                    index += 6;
                }
                continue;
            }
            if (Character.isHighSurrogate(unit)
                    && index + 1 < escaped.length()
                    && Character.isLowSurrogate(escaped.charAt(index + 1))) {
                index++;
                continue;
            }
            if (unit == '"' || unit == '\n' || unit == '\r' || unit == '\t' || isTableUnit(unit)
                    || Character.isSurrogate(unit)) {
                throw new AssertionError("escaped output contains a raw forbidden code unit");
            }
        }
    }

    /**
     * Implements the non-surrogate hexadecimal-escape table independently of production branching.
     *
     * @param unit the literal output unit
     * @return whether the unit belongs to an escaped range
     */
    private static boolean isTableUnit(final char unit) {
        return unit <= 0x0008
                || unit == 0x000B
                || unit == 0x000C
                || (unit >= 0x000E && unit <= 0x001F)
                || (unit >= 0x007F && unit <= 0x009F)
                || unit == 0x00AD
                || unit == 0x061C
                || (unit >= 0x200B && unit <= 0x200F)
                || unit == 0x2028
                || unit == 0x2029
                || (unit >= 0x202A && unit <= 0x202E)
                || (unit >= 0x2060 && unit <= 0x2064)
                || (unit >= 0x2066 && unit <= 0x2069)
                || unit == 0xFEFF;
    }
}
