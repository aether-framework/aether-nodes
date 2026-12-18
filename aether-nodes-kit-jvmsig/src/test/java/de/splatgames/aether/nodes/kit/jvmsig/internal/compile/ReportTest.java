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

package de.splatgames.aether.nodes.kit.jvmsig.internal.compile;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bounded diagnostic type-text rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ReportTest {

    @Test
    @DisplayName("type text truncation preserves complete surrogate pairs")
    void preservesSurrogatePairsWhenTruncating() {
        final String source = "a".repeat(126) + "𝒜" + "bbb";
        final Report report = reportFor(source);

        assertThat(report.typeText(0, source.length())).isEqualTo("a".repeat(126) + "…");
    }

    @Test
    @DisplayName("type text does not mark collapsed whitespace as truncation")
    void doesNotMarkCollapsedWhitespaceAsTruncation() {
        final String source = "a".repeat(63) + "          " + "b".repeat(64);
        final Report report = reportFor(source);

        assertAll(
                () -> assertThat(report.typeText(0, source.length())).isEqualTo("a".repeat(63) + " "
                        + "b".repeat(64)),
                () -> assertThat(report.typeText(0, source.length())).doesNotEndWith("…"));
    }

    /**
     * Creates a reporter over one root source unit.
     *
     * @param text source text available to the reporter
     * @return reporter bound to the source unit
     */
    @NotNull
    private static Report reportFor(@NotNull final String text) {
        final SourceMap map = SourceMap.create();
        final SourceUnit unit = map.addRoot(SourceText.of("<signature>", text));
        return new Report(Diagnostics.create(), unit);
    }
}
