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

package de.splatgames.aether.nodes.architecture.support;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies deterministic finding accumulation and rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FindingsTest {

    @Test
    @DisplayName("findings are deduplicated and sorted by path, numeric line and message")
    void sortsAndDeduplicates() {
        final Findings findings = Findings.create();
        findings.add("a", 10, "m");
        findings.add("a", 9, "m");
        findings.add("a", 9, "m");
        findings.add("b", 0, "n");

        assertThat(findings.list()).containsExactly("a:9: m", "a:10: m", "b: n");
    }

    @Test
    @DisplayName("each list call returns a fresh unmodifiable snapshot")
    void returnsFreshSnapshots() {
        final Findings findings = Findings.create();
        findings.add("a", 1, "first");
        final var first = findings.list();
        findings.add("a", 2, "second");

        assertThat(first).containsExactly("a:1: first");
        assertThat(findings.list()).containsExactly("a:1: first", "a:2: second");
        assertThat(first).isUnmodifiable();
    }
}
