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
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies provenance structure, deterministic hashing, and location prose.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConfigProvenanceTest {

    @Test
    @DisplayName("single provenance describes a mapped code-point location and attribution")
    void describesSingleMappedDefinition() {
        final SourceMap sources = SourceMap.create();
        final var unit = sources.addRoot(SourceText.of("user.conf", "x\nport=1"));
        final Definition winner = definition(1, 3, Span.of(unit.id(), 2, 6), "command line");
        final ConfigProvenance provenance = new ConfigProvenance(
                ConfigProvenance.Kind.SINGLE, winner, List.of(winner), List.of(), null);

        assertThat(provenance.describe(sources)).containsExactly(
                "set at user.conf:2:1 (layer user, priority NORMAL(0)): command line");
    }

    @Test
    @DisplayName("all multi-definition kinds list contributors then overridden definitions and clear")
    void describesMultiDefinitionKinds() {
        final SourceMap sources = SourceMap.create();
        final Definition first = definition(1, 0, null, null);
        final Definition second = definition(2, 1, null, null);
        final Definition overridden = definition(3, 2, null, null);
        final Definition clear = Definition.builder(ConfigPath.of("x"),
                        de.splatgames.aether.nodes.kit.config.value.NullValue.INSTANCE)
                .operation(Operation.CLEAR)
                .layer(Layer.of("user", 10))
                .build()
                .sequenced(ConfigPath.of("x"), 3);

        final ConfigProvenance accumulated = new ConfigProvenance(
                ConfigProvenance.Kind.ACCUMULATED,
                second,
                List.of(first, second),
                List.of(overridden),
                clear);
        final ConfigProvenance unified = new ConfigProvenance(
                ConfigProvenance.Kind.UNIFIED, second, List.of(first, second), List.of(), null);
        final ConfigProvenance conflict = new ConfigProvenance(
                ConfigProvenance.Kind.CONFLICT, second, List.of(first, second), List.of(), null);

        assertAll(
                () -> assertThat(accumulated.describe(sources)).containsExactly(
                        "accumulated from 2 definitions",
                        "  set (layer user, priority NORMAL(0))",
                        "  set (layer user, priority NORMAL(0))",
                        "overrides (layer user, priority NORMAL(0))",
                        "after clear (layer user, priority NORMAL(0))"),
                () -> assertThat(unified.describe(sources).getFirst()).isEqualTo("unified from 2 definitions"),
                () -> assertThat(conflict.describe(sources).getFirst()).isEqualTo("conflicting definitions"));
    }

    @Test
    @DisplayName("an unavailable source unit uses the explicit unit and range fallback")
    void describesUnknownUnit() {
        final Definition winner = definition(1, 0, Span.of(7, 3, 5), null);
        final ConfigProvenance provenance = new ConfigProvenance(
                ConfigProvenance.Kind.SINGLE, winner, List.of(winner), List.of(), null);

        assertThat(provenance.describe(SourceMap.create())).containsExactly(
                "set at (7 3..5) (layer user, priority NORMAL(0))");
    }

    @Test
    @DisplayName("equality and hashing include every ordered component")
    void comparesStructurally() {
        final Definition winner = definition(1, 0, null, null);
        final Definition other = definition(2, 1, null, null);
        final ConfigProvenance first = new ConfigProvenance(
                ConfigProvenance.Kind.OVERRIDDEN, winner, List.of(winner), List.of(other), null);
        final ConfigProvenance equal = new ConfigProvenance(
                ConfigProvenance.Kind.OVERRIDDEN, winner, List.of(winner), List.of(other), null);
        final ConfigProvenance different = new ConfigProvenance(
                ConfigProvenance.Kind.OVERRIDDEN, winner, List.of(winner, other), List.of(), null);

        assertAll(
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(first).isNotEqualTo(different),
                () -> assertThat(first.toString()).isEqualTo(
                        "ConfigProvenance[OVERRIDDEN, winner sequence 0, 1 contributor, 1 overridden]"));
    }

    @Test
    @DisplayName("provenances differing only in contributors hash apart")
    void distributesContributorHashes() {
        final Definition winner = definition(0, 0, null, null);
        final Set<Integer> hashes = new HashSet<>();
        final List<ConfigProvenance> values = new ArrayList<>();
        for (int index = 1; index <= 100; index++) {
            final Definition contributor = definition(index, index, null, null);
            values.add(new ConfigProvenance(
                    ConfigProvenance.Kind.UNIFIED,
                    winner,
                    List.of(winner, contributor),
                    List.of(),
                    null));
        }
        for (final ConfigProvenance value : values) {
            hashes.add(value.hashCode());
        }

        assertThat(hashes).hasSize(100);
    }

    /**
     * Builds one sequenced user-layer set definition.
     *
     * @param value the integer payload
     * @param sequence the sequence
     * @param site the optional complete source site
     * @param description the optional attribution description
     * @return a new definition
     */
    @NotNull
    private static Definition definition(final long value,
            final long sequence,
            @Nullable final Span site,
            @Nullable final String description
    ) {
        return Definition.builder(ConfigPath.of("x"), IntegerValue.of(value))
                .layer(Layer.of("user", 10))
                .site(site)
                .description(description)
                .build()
                .sequenced(ConfigPath.of("x"), sequence);
    }
}
