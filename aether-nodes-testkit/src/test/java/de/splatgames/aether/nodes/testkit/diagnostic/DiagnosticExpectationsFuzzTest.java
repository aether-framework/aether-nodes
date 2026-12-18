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

package de.splatgames.aether.nodes.testkit.diagnostic;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Exercises annotated diagnostic parsing against arbitrary Unicode text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DiagnosticExpectationsFuzzTest {

    /**
     * Prefix corpus includes empty text and regex metacharacters.
     */
    private static final String[] PREFIXES = {"", "//", "//- ", "# ", "*/"};

    @FuzzTest
    @DisplayName("annotation stripping is bounded and idempotent")
    void parseIsIdempotent(@NotNull final FuzzedDataProvider data) {
        final String prefix = PREFIXES[data.consumeInt(0, PREFIXES.length - 1)];
        final String text = data.consumeRemainingAsString();
        try {
            final DiagnosticExpectations first = DiagnosticExpectations.parse(text, prefix);
            final DiagnosticExpectations second = DiagnosticExpectations.parse(first.strippedText(), prefix);

            assertThat(first.strippedText().length()).isLessThanOrEqualTo(text.length());
            assertThat(second.expectations()).isEmpty();
            assertThat(second.strippedText()).isEqualTo(first.strippedText());
            assertThat(expectationCount(first)).isLessThanOrEqualTo(physicalLines(text));
        } catch (final IllegalArgumentException | IllegalStateException expected) {
            assertThat(expected).isNotNull();
        }
    }

    /**
     * Counts top-level and child expectations iteratively.
     *
     * @param parsed successful parse result
     * @return total expectation count
     */
    private static int expectationCount(@NotNull final DiagnosticExpectations parsed) {
        int count = parsed.expectations().size();
        for (final DiagnosticExpectation expectation : parsed.expectations()) {
            count += expectation.children().size();
        }
        return count;
    }

    /**
     * Counts physical lines under CRLF, CR and LF terminators.
     *
     * @param text arbitrary text
     * @return number of scanned non-phantom physical lines
     */
    private static int physicalLines(@NotNull final String text) {
        int count = 0;
        int offset = 0;
        while (offset < text.length()) {
            count++;
            while (offset < text.length() && text.charAt(offset) != '\r' && text.charAt(offset) != '\n') {
                offset++;
            }
            if (offset < text.length() && text.charAt(offset) == '\r'
                    && offset + 1 < text.length() && text.charAt(offset + 1) == '\n') {
                offset += 2;
            } else if (offset < text.length()) {
                offset++;
            }
        }
        return count;
    }
}
