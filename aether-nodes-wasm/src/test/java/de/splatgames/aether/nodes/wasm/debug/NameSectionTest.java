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

package de.splatgames.aether.nodes.wasm.debug;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable name-section values and their replace-style builder.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class NameSectionTest {

    @Test
    @DisplayName("an empty builder exposes null module name and empty maps")
    void defaultsToAbsentSubsections() {
        final NameSection section = NameSection.builder().build();

        assertAll(
                () -> assertThat(section.moduleName()).isNull(),
                () -> assertThat(section.functionNames()).isSameAs(NameMap.empty()),
                () -> assertThat(section.localNames()).isSameAs(IndirectNameMap.empty()),
                () -> assertThat(section.labelNames()).isSameAs(IndirectNameMap.empty()),
                () -> assertThat(section.typeNames()).isSameAs(NameMap.empty()),
                () -> assertThat(section.tableNames()).isSameAs(NameMap.empty()),
                () -> assertThat(section.memoryNames()).isSameAs(NameMap.empty()),
                () -> assertThat(section.globalNames()).isSameAs(NameMap.empty()),
                () -> assertThat(section.elementNames()).isSameAs(NameMap.empty()),
                () -> assertThat(section.dataNames()).isSameAs(NameMap.empty()),
                () -> assertThat(section.fieldNames()).isSameAs(IndirectNameMap.empty()),
                () -> assertThat(section.tagNames()).isSameAs(NameMap.empty()));
    }

    @Test
    @DisplayName("every setter replaces its subsection and the last call wins")
    void setsEverySubsection() {
        final NameMap direct = NameMap.builder().add(1, "one").build();
        final NameMap replacement = NameMap.builder().add(2, "two").build();
        final IndirectNameMap indirect = IndirectNameMap.builder().add(3, direct).build();
        final NameSection section = NameSection.builder()
                .moduleName("first")
                .moduleName("module")
                .functionNames(direct)
                .functionNames(replacement)
                .localNames(indirect)
                .labelNames(indirect)
                .typeNames(direct)
                .tableNames(direct)
                .memoryNames(direct)
                .globalNames(direct)
                .elementNames(direct)
                .dataNames(direct)
                .fieldNames(indirect)
                .tagNames(direct)
                .build();

        assertAll(
                () -> assertThat(section.moduleName()).isEqualTo("module"),
                () -> assertThat(section.functionNames()).isSameAs(replacement),
                () -> assertThat(section.localNames()).isSameAs(indirect),
                () -> assertThat(section.labelNames()).isSameAs(indirect),
                () -> assertThat(section.typeNames()).isSameAs(direct),
                () -> assertThat(section.tableNames()).isSameAs(direct),
                () -> assertThat(section.memoryNames()).isSameAs(direct),
                () -> assertThat(section.globalNames()).isSameAs(direct),
                () -> assertThat(section.elementNames()).isSameAs(direct),
                () -> assertThat(section.dataNames()).isSameAs(direct),
                () -> assertThat(section.fieldNames()).isSameAs(indirect),
                () -> assertThat(section.tagNames()).isSameAs(direct));
    }

    @Test
    @DisplayName("builders reject null subsection values and all reuse")
    void rejectsNullsAndReuse() {
        final NameSection.Builder builder = NameSection.builder();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> builder.moduleName(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.functionNames(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.localNames(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.labelNames(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.typeNames(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.tableNames(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.memoryNames(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.globalNames(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.elementNames(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.dataNames(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.fieldNames(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.tagNames(null)));

        builder.build();
        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.moduleName("late")),
                () -> assertThatIllegalStateException().isThrownBy(builder::build));
    }

    @Test
    @DisplayName("equality and hashing include every subsection and summaries remain bounded")
    void equalityHashSpreadAndSummary() {
        final NameMap alpha = NameMap.builder().add(0, "alpha").build();
        final NameMap beta = NameMap.builder().add(0, "beta").build();
        final NameSection first = NameSection.builder().functionNames(alpha).build();
        final NameSection equal = NameSection.builder().functionNames(alpha).build();
        final NameSection different = NameSection.builder().functionNames(beta).build();
        final NameSection longName = NameSection.builder().moduleName("x".repeat(10_000)).build();

        assertAll(
                () -> assertThat(first).isEqualTo(equal).hasSameHashCodeAs(equal),
                () -> assertThat(first).isNotEqualTo(different),
                () -> assertThat(first.hashCode()).isNotEqualTo(different.hashCode()),
                () -> assertThat(longName.toString()).hasSizeLessThanOrEqualTo(256)
                        .contains("functions=0", "tags=0"));
    }
}
