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

package de.splatgames.aether.nodes.maven.plugin;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies the strict binary-size grammar used by the fork heap parameter.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ForkHeapTest {

    @Test
    @DisplayName("accepted heap sizes produce their literal byte counts")
    void parsesSizes() {
        final Map<String, Long> cases = new LinkedHashMap<>();
        cases.put("512m", 536_870_912L);
        cases.put("512M", 536_870_912L);
        cases.put("2g", 2_147_483_648L);
        cases.put("16777216", 16_777_216L);
        cases.put("16m", 16_777_216L);
        cases.put("16384k", 16_777_216L);
        cases.put("9223372036854775807", Long.MAX_VALUE);
        cases.put("0512m", 536_870_912L);

        for (final Map.Entry<String, Long> entry : cases.entrySet()) {
            assertThat(ForkHeap.parse(entry.getKey())).as(entry.getKey()).isEqualTo(entry.getValue());
        }
    }

    @Test
    @DisplayName("malformed heap sizes are rejected with the stable grammar message")
    void rejectsMalformedSizes() {
        final List<String> cases = List.of(
                "",
                "m",
                "512mb",
                "512 m",
                "-1",
                "+1m",
                "1.5g",
                "１２m",
                "9223372036854775808",
                "8589934592g");

        for (final String text : cases) {
            assertThatThrownBy(() -> ForkHeap.parse(text))
                    .as(text)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("invalid forkHeap \"" + text + "\": expected a size such as 512m or 2g");
        }
    }

    @Test
    @DisplayName("heap sizes below sixteen mebibytes are rejected")
    void rejectsSizesBelowMinimum() {
        for (final String text : List.of("0", "15m", "16777215")) {
            assertThatThrownBy(() -> ForkHeap.parse(text))
                    .as(text)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("invalid forkHeap \"" + text + "\": the minimum is 16m");
        }
    }

    @Test
    @DisplayName("a null heap size is rejected")
    void rejectsNull() {
        assertThatThrownBy(() -> ForkHeap.parse(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("text");
    }
}
