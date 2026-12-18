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

package de.splatgames.aether.nodes.kit.config;

import de.splatgames.aether.nodes.kit.config.value.IntegerValue;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies clear ordering, prefix scope, provenance, and replacement behavior.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ClearTest {

    /**
     * Lower-ranked source layer.
     */
    @NotNull
    private static final Layer SYSTEM = Layer.of("system", 0);

    /**
     * Higher-ranked source layer.
     */
    @NotNull
    private static final Layer USER = Layer.of("user", 10);

    @Test
    @DisplayName("a normal-priority clear does not remove a force-priority definition")
    void forceDefinitionSurvivesNormalClear() {
        final Definition forced = Definition.builder(ConfigPath.of("a"), IntegerValue.of(1))
                .layer(SYSTEM)
                .priority(Priority.FORCE)
                .build();
        final ResolvedEntry entry = LayeredConfig.builder()
                .define(forced)
                .clear(USER, ConfigPath.of("a"), null)
                .build()
                .resolve()
                .configOrThrow()
                .find(ConfigPath.of("a"));

        assertAll(
                () -> assertThat(entry.value()).isEqualTo(IntegerValue.of(1)),
                () -> assertThat(entry.provenance().clearedBy()).isNull());
    }

    @Test
    @DisplayName("a prefix clear removes lower descendants while a later descendant survives")
    void clearAppliesToDescendantsByOrder() {
        final LayeredConfig layered = LayeredConfig.builder()
                .set(SYSTEM, ConfigPath.of("a", "b"), IntegerValue.of(1), null)
                .clear(USER, ConfigPath.of("a"), null)
                .set(USER, ConfigPath.of("a", "c"), IntegerValue.of(2), null)
                .build();
        final ResolvedConfig result = layered.resolve().configOrThrow();

        assertAll(
                () -> assertThat(result.value(ConfigPath.of("a", "b"))).isNull(),
                () -> assertThat(result.clearedBy(ConfigPath.of("a", "b")))
                        .isSameAs(layered.definitions().get(1)),
                () -> assertThat(result.integer("a", "c")).isEqualTo(2L),
                () -> assertThat(result.find(ConfigPath.of("a", "c")).provenance().clearedBy()).isNull(),
                () -> assertThat(result.table(ConfigPath.of("a"))).isNotNull());
    }

    @Test
    @DisplayName("a clear older than all candidates is omitted from provenance")
    void clearThatRemovesNothingIsNotRecorded() {
        final LayeredConfig layered = LayeredConfig.builder()
                .clear(SYSTEM, ConfigPath.of("a"), null)
                .set(USER, ConfigPath.of("a"), IntegerValue.of(1), null)
                .build();
        final ResolvedEntry entry = layered.resolve().configOrThrow().find(ConfigPath.of("a"));

        assertAll(
                () -> assertThat(entry.provenance().clearedBy()).isNull(),
                () -> assertThat(layered.resolve().config().clearedBy(ConfigPath.of("a"))).isNull());
    }

    @Test
    @DisplayName("replace removes an earlier value and records the clear on the replacement")
    void replaceRecordsAppliedClear() {
        final LayeredConfig layered = LayeredConfig.builder()
                .set(USER, ConfigPath.of("a"), IntegerValue.of(1), null)
                .replace(USER, ConfigPath.of("a"), IntegerValue.of(2), null)
                .build();
        final ResolvedEntry entry = layered.resolve().configOrThrow().find(ConfigPath.of("a"));

        assertAll(
                () -> assertThat(entry.value()).isEqualTo(IntegerValue.of(2)),
                () -> assertThat(entry.provenance().clearedBy()).isSameAs(layered.definitions().get(1)),
                () -> assertThat(entry.provenance().overridden()).isEmpty());
    }
}
