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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies parsed diagnostic value semantics, bounds and symbol extraction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ToolDiagnosticTest {

    @Test
    @DisplayName("rejects absent required components")
    void rejectsAbsentComponents() {
        assertThatNullPointerException()
                .isThrownBy(() -> new ToolDiagnostic(null, "x", null, null, List.of()));
        assertThatNullPointerException()
                .isThrownBy(() -> new ToolDiagnostic(ToolSeverity.ERROR, null, null, null, List.of()));
        assertThatNullPointerException()
                .isThrownBy(() -> new ToolDiagnostic(ToolSeverity.ERROR, "x", null, null, null));
        assertThatNullPointerException()
                .isThrownBy(() -> new ToolDiagnostic(
                        ToolSeverity.ERROR, "x", null, null, java.util.Arrays.asList((ToolDiagnostic) null)));
    }

    @Test
    @DisplayName("copies children and exposes an unmodifiable list")
    void copiesChildren() {
        final List<ToolDiagnostic> children = new ArrayList<>();
        children.add(ToolDiagnostic.of(ToolSeverity.NOTE, "first"));
        final ToolDiagnostic diagnostic = new ToolDiagnostic(ToolSeverity.ERROR, "root", null, null, children);
        children.clear();

        assertThat(diagnostic.children()).extracting(ToolDiagnostic::message).containsExactly("first");
        assertThatThrownBy(() -> diagnostic.children().add(ToolDiagnostic.of(ToolSeverity.NOTE, "second")))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("accepts depth 32 and rejects depth 33")
    void enforcesMaximumDepth() {
        final ToolDiagnostic depth32 = nested(32);

        assertThat(depth32).isNotNull();
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new ToolDiagnostic(
                        ToolSeverity.NOTE, "level", null, null, List.of(depth32)))
                .withMessageContaining("32");
    }

    @Test
    @DisplayName("uses deterministic structural equality and hashes")
    void usesStructuralValueSemantics() {
        final ToolDiagnostic first = ToolDiagnostic.of(ToolSeverity.ERROR, "boom");
        final ToolDiagnostic second = ToolDiagnostic.of(ToolSeverity.ERROR, "boom");

        assertThat(first).isEqualTo(second);
        assertThat(first.hashCode()).isEqualTo(65_564_855);
    }

    @Test
    @DisplayName("renders a bounded summary without children")
    void rendersBoundedSummary() {
        final ToolDiagnostic ordinary = new ToolDiagnostic(
                ToolSeverity.ERROR,
                "boom",
                null,
                ToolLocation.of("k1", 13, 10, ToolLocation.ColumnKind.BYTE),
                List.of(ToolDiagnostic.of(ToolSeverity.NOTE, "detail")));
        final String longMessage = "a".repeat(116) + "😀" + "b".repeat(10_000);
        final ToolDiagnostic bounded = ToolDiagnostic.of(ToolSeverity.ERROR, longMessage);
        final ToolDiagnostic longLocation = new ToolDiagnostic(
                ToolSeverity.ERROR,
                "boom",
                null,
                ToolLocation.of("a".repeat(100_000), 1, 1, ToolLocation.ColumnKind.BYTE),
                List.of());

        assertThat(ordinary).hasToString("ToolDiagnostic[ERROR k1:13:10 \"boom\" children=1]");
        assertThat(bounded.toString())
                .isEqualTo("ToolDiagnostic[ERROR \"" + "a".repeat(116) + "...\" children=0]")
                .doesNotContain("\uD83D", "\uDE00");
        assertThat(longLocation.toString()).hasSizeLessThanOrEqualTo(200).endsWith("children=0]");
    }

    @Test
    @DisplayName("extracts common undefined-symbol spellings")
    void extractsUndefinedSymbols() {
        assertThat(ToolDiagnostic.of(
                ToolSeverity.ERROR, "undefined reference to `missing_symbol'").undefinedSymbol())
                .isEqualTo("missing_symbol");
        assertThat(ToolDiagnostic.of(
                ToolSeverity.ERROR, "undefined reference to `operator new(unsigned long)'").undefinedSymbol())
                .isEqualTo("operator new(unsigned long)");
        assertThat(ToolDiagnostic.of(
                ToolSeverity.ERROR, "undefined reference to ‘curly_name’").undefinedSymbol())
                .isEqualTo("curly_name");
        assertThat(ToolDiagnostic.of(
                ToolSeverity.ERROR, "l.wasm.o: undefined symbol: wasm_name  ").undefinedSymbol())
                .isEqualTo("wasm_name");
        assertThat(ToolDiagnostic.of(
                ToolSeverity.ERROR, "undefined reference to `missing").undefinedSymbol())
                .isNull();
        assertThat(ToolDiagnostic.of(ToolSeverity.ERROR, "ordinary error").undefinedSymbol()).isNull();
    }

    /**
     * Builds a unary tree whose root counts as the requested level one.
     *
     * @param depth desired depth
     * @return nested parsed diagnostic
     */
    @NotNull
    private static ToolDiagnostic nested(final int depth) {
        ToolDiagnostic value = ToolDiagnostic.of(ToolSeverity.NOTE, "leaf");
        for (int level = 1; level < depth; level++) {
            value = new ToolDiagnostic(ToolSeverity.NOTE, "level", null, null, List.of(value));
        }
        return value;
    }
}
