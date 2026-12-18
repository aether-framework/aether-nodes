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

package de.splatgames.aether.nodes.jvm.line;

import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable JVM-to-source line maps.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JvmLineMapTest {

    @Test
    @DisplayName("empty returns the shared map without source metadata")
    void returnsSharedEmptyMap() {
        final JvmLineMap map = JvmLineMap.empty();

        assertAll(
                () -> assertThat(map).isSameAs(JvmLineMap.empty()),
                () -> assertThat(JvmLineMap.of(null, Map.of())).isSameAs(map),
                () -> assertThat(map.isEmpty()).isTrue(),
                () -> assertThat(map.size()).isZero(),
                () -> assertThat(map.sourceFileName()).isNull(),
                () -> assertThat(map.spanOf(-1)).isNull(),
                () -> assertThat(map.spanOf(-2)).isNull(),
                () -> assertThat(map).hasToString("JvmLineMap[none, 0 lines]"));
    }

    @Test
    @DisplayName("of copies, sorts and exposes entries without mutation")
    void copiesAndSortsEntries() {
        final SourceUnit unit = sourceUnit("abcdef");
        final Span first = unit.span(0, 1);
        final Span second = unit.span(1, 2);
        final Map<Integer, Span> input = new HashMap<>();
        input.put(20, second);
        input.put(10, first);

        final JvmLineMap map = JvmLineMap.of("main.jvm", input);
        input.clear();

        assertAll(
                () -> assertThat(map.entries()).containsExactly(
                        Map.entry(10, first), Map.entry(20, second)),
                () -> assertThat(map.spanOf(10)).isEqualTo(first),
                () -> assertThat(map.spanOf(11)).isNull(),
                () -> assertThat(map.sourceFileName()).isEqualTo("main.jvm"),
                () -> assertThat(map.isEmpty()).isFalse(),
                () -> assertThat(map.size()).isEqualTo(2),
                () -> assertThat(map).hasToString("JvmLineMap[main.jvm, 2 lines]"),
                () -> assertThatThrownBy(() -> map.entries().put(30, first))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("of rejects invalid lines, names and null map contents")
    void rejectsInvalidInput() {
        final Span span = sourceUnit("x").span(0, 1);
        final Map<Integer, Span> nullKey = new HashMap<>();
        nullKey.put(null, span);
        final Map<Integer, Span> nullValue = new HashMap<>();
        nullValue.put(1, null);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> JvmLineMap.of(null, null))
                        .withMessage("entries"),
                () -> assertThatNullPointerException().isThrownBy(() -> JvmLineMap.of(null, nullKey)),
                () -> assertThatNullPointerException().isThrownBy(() -> JvmLineMap.of(null, nullValue))
                        .withMessage("entries value"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> JvmLineMap.of(null, Map.of(0, span)))
                        .withMessage("JVM line must be in [1, 65535]: 0"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> JvmLineMap.of(null, Map.of(65_536, span)))
                        .withMessage("JVM line must be in [1, 65535]: 65536"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> JvmLineMap.of("", Map.of()))
                        .withMessage("sourceFileName must not be empty"),
                () -> assertThat(JvmLineMap.of("漢".repeat(21_845), Map.of()).sourceFileName())
                        .hasSize(21_845),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> JvmLineMap.of("漢".repeat(21_846), Map.of()))
                        .withMessageContaining("longer than 65535 modified UTF-8 bytes"));
    }

    @Test
    @DisplayName("map summaries bound unusually long source names")
    void boundsLongSourceNames() {
        final JvmLineMap map = JvmLineMap.of("s".repeat(1_000), Map.of());

        assertThat(map.toString())
                .hasSizeLessThanOrEqualTo(190)
                .contains("...")
                .endsWith(", 0 lines]");
    }

    @Test
    @DisplayName("equality and hashes include source names and differing spans")
    void comparesAndHashesStructurally() {
        final SourceUnit unit = sourceUnit("abc");
        final JvmLineMap first = JvmLineMap.of("main.jvm", Map.of(1, unit.span(0, 1)));
        final JvmLineMap equal = JvmLineMap.of("main.jvm", new TreeMap<>(Map.of(1, unit.span(0, 1))));
        final JvmLineMap differentSpan = JvmLineMap.of("main.jvm", Map.of(1, unit.span(1, 2)));
        final JvmLineMap differentName = JvmLineMap.of("other.jvm", Map.of(1, unit.span(0, 1)));

        assertAll(
                () -> assertThat(first).isEqualTo(equal).hasSameHashCodeAs(equal),
                () -> assertThat(first).isNotEqualTo(differentSpan),
                () -> assertThat(first.hashCode()).isNotEqualTo(differentSpan.hashCode()),
                () -> assertThat(first).isNotEqualTo(differentName),
                () -> assertThat(first).isNotEqualTo(null),
                () -> assertThat(first).isNotEqualTo("main.jvm"));
    }

    /**
     * Creates one root source unit for compact span fixtures.
     *
     * @param text the source content
     * @return the newly registered source unit
     */
    @NotNull
    private static SourceUnit sourceUnit(@NotNull final String text) {
        final SourceMap sources = SourceMap.create();
        return sources.addRoot(SourceText.of("main.jvm", text));
    }
}
