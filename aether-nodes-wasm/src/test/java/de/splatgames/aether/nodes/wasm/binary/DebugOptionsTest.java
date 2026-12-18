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

package de.splatgames.aether.nodes.wasm.binary;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable debug-option defaults, withers and producer ordering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DebugOptionsTest {

    @Test
    @DisplayName("defaults every optional output to disabled or absent")
    void defaultsToNone() {
        final DebugOptions options = DebugOptions.none();

        assertAll(
                () -> assertThat(options.names()).isFalse(),
                () -> assertThat(options.extendedNames()).isFalse(),
                () -> assertThat(options.moduleName()).isNull(),
                () -> assertThat(options.sourceMappingUrl()).isNull(),
                () -> assertThat(options.producerEntries()).isEmpty(),
                () -> assertThat(options.producers().fields()).isEmpty(),
                () -> assertThat(options.buildId()).isNull(),
                () -> assertThat(options.alwaysDataCount()).isFalse());
    }

    @Test
    @DisplayName("every wither returns a new value and leaves the receiver unchanged")
    void withersReturnNewValues() {
        final DebugOptions original = DebugOptions.none();
        final BuildId id = new BuildId.Content();

        assertAll(
                () -> assertThat(original.withNames(false)).isNotSameAs(original),
                () -> assertThat(original.withNames(true).names()).isTrue(),
                () -> assertThat(original.withExtendedNames(true).extendedNames()).isTrue(),
                () -> assertThat(original.withModuleName("module").moduleName()).isEqualTo("module"),
                () -> assertThat(original.withSourceMappingUrl("map.json").sourceMappingUrl())
                        .isEqualTo("map.json"),
                () -> assertThat(original.withProducer("language", "Java", "25").producerEntries())
                        .containsExactly(new DebugOptions.ProducerEntry("language", "Java", "25")),
                () -> assertThat(original.withBuildId(id).buildId()).isSameAs(id),
                () -> assertThat(original.withAlwaysDataCount(true).alwaysDataCount()).isTrue(),
                () -> assertThat(original).isEqualTo(DebugOptions.none()));
    }

    @Test
    @DisplayName("producer replacement preserves the pair's insertion position")
    void replacesProducerInPlace() {
        final DebugOptions options = DebugOptions.none()
                .withProducer("language", "Java", "24")
                .withProducer("sdk", "Aether", "0.1")
                .withProducer("language", "Java", "25")
                .withProducer("language", "Other", "1");

        assertThat(options.producerEntries()).containsExactly(
                new DebugOptions.ProducerEntry("language", "Java", "25"),
                new DebugOptions.ProducerEntry("sdk", "Aether", "0.1"),
                new DebugOptions.ProducerEntry("language", "Other", "1"));
    }

    @Test
    @DisplayName("groups producers in standard field order while retaining entry order")
    void groupsProducersInStandardOrder() {
        final DebugOptions options = DebugOptions.none()
                .withProducer("sdk", "SDK", "1")
                .withProducer("language", "Tiny", "2")
                .withProducer("processed-by", "Nodes", "3")
                .withProducer("language", "Other", "4");

        assertAll(
                () -> assertThat(options.producers().fields().keySet())
                        .containsExactly("language", "processed-by", "sdk"),
                () -> assertThat(options.producers().entries("language")).containsExactly(
                        new de.splatgames.aether.nodes.wasm.debug.Producers.Entry("Tiny", "2"),
                        new de.splatgames.aether.nodes.wasm.debug.Producers.Entry("Other", "4")));
    }

    @Test
    @DisplayName("retains empty module names and removes a module name with null")
    void acceptsOptionalModuleName() {
        final DebugOptions empty = DebugOptions.none().withModuleName("");

        assertAll(
                () -> assertThat(empty.moduleName()).isEmpty(),
                () -> assertThat(empty.withModuleName(null).moduleName()).isNull(),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> empty.withModuleName("a\uD800")));
    }

    @Test
    @DisplayName("rejects unknown producer fields, nulls and unpaired surrogates")
    void rejectsInvalidProducerText() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> DebugOptions.none().withProducer("compiler", "x", "1"))
                        .withMessage("unknown producer field: compiler"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> DebugOptions.none().withProducer(null, "x", "1"))
                        .withMessage("field"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> DebugOptions.none().withProducer("sdk", null, "1"))
                        .withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> DebugOptions.none().withProducer("sdk", "x", null))
                        .withMessage("version"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> DebugOptions.none().withSourceMappingUrl("a\uD800")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> DebugOptions.none().withProducer("sdk", "a\uD800", "1")));
    }

    @Test
    @DisplayName("compares every field and distributes single-option hashes")
    void comparesAndHashesAllFields() {
        final DebugOptions value = DebugOptions.none()
                .withNames(true)
                .withExtendedNames(true)
                .withModuleName("module")
                .withSourceMappingUrl("map")
                .withProducer("sdk", "Aether", "1")
                .withBuildId(new BuildId.Explicit(new byte[]{1}))
                .withAlwaysDataCount(true);
        final DebugOptions equal = DebugOptions.none()
                .withNames(true)
                .withExtendedNames(true)
                .withModuleName("module")
                .withSourceMappingUrl("map")
                .withProducer("sdk", "Aether", "1")
                .withBuildId(new BuildId.Explicit(new byte[]{1}))
                .withAlwaysDataCount(true);
        final List<DebugOptions> variants = List.of(
                DebugOptions.none(),
                DebugOptions.none().withNames(true),
                DebugOptions.none().withExtendedNames(true),
                DebugOptions.none().withModuleName("module"),
                DebugOptions.none().withSourceMappingUrl("map"),
                DebugOptions.none().withProducer("sdk", "Aether", "1"),
                DebugOptions.none().withBuildId(new BuildId.Content()),
                DebugOptions.none().withAlwaysDataCount(true));
        final Set<Integer> hashes = new HashSet<>();
        for (final DebugOptions variant : variants) {
            hashes.add(variant.hashCode());
        }

        assertAll(
                () -> assertThat(value).isEqualTo(equal),
                () -> assertThat(value).hasSameHashCodeAs(equal),
                () -> assertThat(hashes).hasSize(variants.size()));
    }

    @Test
    @DisplayName("renders bounded text for a long source-mapping URL")
    void boundsToString() {
        final DebugOptions options = DebugOptions.none()
                .withNames(true)
                .withModuleName("m".repeat(63) + "😀")
                .withSourceMappingUrl("x".repeat(1_000))
                .withBuildId(new BuildId.Content());

        assertThat(options).hasToString(
                "DebugOptions[names=true, extendedNames=false, moduleName="
                        + "m".repeat(63)
                        + "..., sourceMappingUrl="
                        + "x".repeat(64)
                        + "..., producers=0, buildId=content, alwaysDataCount=false]");
    }
}
