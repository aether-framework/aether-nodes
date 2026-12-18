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

package de.splatgames.aether.nodes.process.toolchain.diagnostic;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonLimits;
import de.splatgames.aether.nodes.json.JsonParseResult;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes balanced embedded-JSON scanning against the complete JSON reader.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EmbeddedJsonFuzzTest {

    @Test
    @DisplayName("indexes outermost production parser starts through nesting, malformed strings and physical lines")
    void indexesBalancedEnds() {
        final String nested = "[x\n[1]\n]\n";
        final int[] nestedEnds = EmbeddedJson.balancedEnds(nested);
        final String mismatched = "[}\n[1]\n";
        final int[] mismatchedEnds = EmbeddedJson.balancedEnds(mismatched);
        final String rawLineBreak = "[\"text\n[1]\n";
        final int[] rawLineBreakEnds = EmbeddedJson.balancedEnds(rawLineBreak);
        final String midLine = "prefix [1]\n[2]";
        final int[] midLineEnds = EmbeddedJson.balancedEnds(midLine);

        assertThat(nestedEnds[0]).isEqualTo(8);
        assertThat(nestedEnds[3]).isZero();
        assertThat(mismatchedEnds[0]).isZero();
        assertThat(mismatchedEnds[3]).isEqualTo(6);
        assertThat(rawLineBreakEnds[0]).isZero();
        assertThat(rawLineBreakEnds[7]).isEqualTo(10);
        assertThat(midLineEnds[11]).isEqualTo(14);
    }

    @FuzzTest
    void balancedEndIsConsistent(@NotNull final byte @NotNull [] input) {
        final String text = new String(input, StandardCharsets.UTF_8);
        if (text.isEmpty() || text.charAt(0) != '{' && text.charAt(0) != '[') {
            return;
        }

        final int end = EmbeddedJson.balancedEnd(text, 0);
        assertThat(end == -1 || end > 0 && end <= text.length()).isTrue();
        final JsonParseResult parsed = Json.read(text, JsonLimits.defaults().withMaxDepth(64));
        if (parsed.value() != null) {
            assertThat(end).isEqualTo(trimmedEnd(text));
        }
    }

    /**
     * Removes JSON whitespace from the end without applying Unicode whitespace rules.
     *
     * @param text complete input
     * @return exclusive end before trailing JSON whitespace
     */
    private static int trimmedEnd(@NotNull final String text) {
        int end = text.length();
        while (end > 0) {
            final char character = text.charAt(end - 1);
            if (character != ' ' && character != '\t' && character != '\n' && character != '\r') {
                break;
            }
            end--;
        }
        return end;
    }
}
