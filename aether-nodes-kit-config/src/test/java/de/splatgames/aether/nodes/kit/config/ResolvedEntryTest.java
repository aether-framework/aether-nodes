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
import de.splatgames.aether.nodes.kit.config.value.NullValue;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies resolved-entry structural equality and deterministic hash composition.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ResolvedEntryTest {

    @Test
    @DisplayName("configuration null uses the fixed literal structural hash")
    void hashesNullValueDeterministically() {
        final ConfigPath path = ConfigPath.of("a");
        final Definition winner = Definition.builder(path, NullValue.INSTANCE)
                .operation(Operation.CLEAR)
                .build()
                .sequenced(path, 0);
        final ConfigProvenance provenance = new ConfigProvenance(
                ConfigProvenance.Kind.SINGLE, winner, List.of(winner), List.of(), null);
        final ResolvedEntry entry = new ResolvedEntry(path, NullValue.INSTANCE, provenance);

        assertThat(entry.hashCode()).isEqualTo(-1_792_353_486);
    }

    @Test
    @DisplayName("record equality includes path value and provenance")
    void comparesStructurally() {
        final Definition winner = definition(1, 0);
        final ConfigProvenance provenance = new ConfigProvenance(
                ConfigProvenance.Kind.SINGLE, winner, List.of(winner), List.of(), null);
        final ResolvedEntry first = new ResolvedEntry(ConfigPath.of("a"), IntegerValue.of(1), provenance);
        final ResolvedEntry equal = new ResolvedEntry(ConfigPath.of("a"), IntegerValue.of(1), provenance);
        final ResolvedEntry different = new ResolvedEntry(ConfigPath.of("b"), IntegerValue.of(1), provenance);

        assertAll(
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(first).isNotEqualTo(different),
                () -> assertThat(first.toString())
                        .isEqualTo("ResolvedEntry[a = IntegerValue[value=1], SINGLE]"));
    }

    @Test
    @DisplayName("entries differing only in provenance hash apart across one hundred values")
    void distributesProvenanceHashes() {
        final ConfigPath path = ConfigPath.of("a");
        final Definition winner = definition(0, 0);
        final Set<Integer> hashes = new HashSet<>();
        final List<ResolvedEntry> values = new ArrayList<>();
        for (int index = 1; index <= 100; index++) {
            final Definition contributor = definition(index, index);
            final ConfigProvenance provenance = new ConfigProvenance(
                    ConfigProvenance.Kind.UNIFIED,
                    winner,
                    List.of(winner, contributor),
                    List.of(),
                    null);
            values.add(new ResolvedEntry(path, IntegerValue.of(0), provenance));
        }
        for (final ResolvedEntry value : values) {
            hashes.add(value.hashCode());
        }

        assertThat(hashes).hasSize(100);
    }

    /**
     * Creates one sequenced integer definition.
     *
     * @param value payload
     * @param sequence insertion sequence
     * @return a definition at {@code a}
     */
    @NotNull
    private static Definition definition(final long value, final long sequence) {
        final ConfigPath path = ConfigPath.of("a");
        return Definition.builder(path, IntegerValue.of(value)).build().sequenced(path, sequence);
    }
}
