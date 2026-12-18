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

package de.splatgames.aether.nodes.emit.sourcemap;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

/**
 * Fuzzes malformed Base64 VLQ decoding and canonical re-encoding.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class Base64VlqFuzzTest {

    @FuzzTest
    @DisplayName("arbitrary Base64 VLQ text never throws and every decoded value has a canonical form")
    void decodeNeverThrows(@NotNull final FuzzedDataProvider data) {
        final int rawIndex = data.consumeInt();
        final String text = data.consumeRemainingAsString();
        final int index = Math.floorMod(rawIndex, text.length() + 1);
        final long decoded = Base64Vlq.decode(text, index);
        if (decoded == Base64Vlq.MALFORMED) {
            return;
        }
        final int value = Base64Vlq.value(decoded);
        if (Base64Vlq.nextIndex(decoded) != terminalIndex(text, index)) {
            throw new AssertionError("decoded next index did not consume exactly one VLQ spelling");
        }
        final StringBuilder canonical = new StringBuilder();
        Base64Vlq.encode(value, canonical);
        final long roundTrip = Base64Vlq.decode(canonical, 0);
        if (Base64Vlq.value(roundTrip) != value || Base64Vlq.nextIndex(roundTrip) != canonical.length()) {
            throw new AssertionError("decoded value did not re-encode canonically");
        }
    }

    /**
     * Scans an independently classified Base64 VLQ spelling through its terminal digit.
     *
     * @param text arbitrary fuzz input
     * @param start valid first-digit index
     * @return the index directly after the terminal digit
     */
    private static int terminalIndex(@NotNull final String text, final int start) {
        int index = start;
        while (index < text.length()) {
            final int digit = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
                    .indexOf(text.charAt(index));
            if (digit < 0) {
                throw new AssertionError("successful decode passed an invalid Base64 digit");
            }
            index++;
            if ((digit & 32) == 0) {
                return index;
            }
        }
        throw new AssertionError("successful decode had no terminal Base64 VLQ digit");
    }
}
