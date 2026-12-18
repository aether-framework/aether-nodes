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

import java.util.LinkedHashMap;
import java.util.List;
import java.util.SequencedMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies ordered immutable producers-section values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ProducersTest {

    @Test
    @DisplayName("copies ordered fields and entry lists defensively")
    void copiesFieldsAndEntries() {
        final SequencedMap<String, List<Producers.Entry>> fields = new LinkedHashMap<>();
        final List<Producers.Entry> language = new java.util.ArrayList<>();
        language.add(new Producers.Entry("Tiny", "1"));
        fields.put("language", language);
        fields.put("future", List.of());

        final Producers producers = new Producers(fields);
        language.add(new Producers.Entry("Other", "2"));
        fields.put("sdk", List.of(new Producers.Entry("SDK", "3")));

        assertAll(
                () -> assertThat(producers.fields().keySet()).containsExactly("language", "future"),
                () -> assertThat(producers.entries("language"))
                        .containsExactly(new Producers.Entry("Tiny", "1")),
                () -> assertThat(producers.entries("missing")).isEmpty(),
                () -> assertThatThrownBy(() -> producers.fields().put("x", List.of()))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> producers.entries("language").add(
                        new Producers.Entry("x", "y")))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("rejects null maps, keys, lists, entries and entry components")
    void rejectsNulls() {
        final SequencedMap<String, List<Producers.Entry>> nullKey = new LinkedHashMap<>();
        nullKey.put(null, List.of());
        final SequencedMap<String, List<Producers.Entry>> nullList = new LinkedHashMap<>();
        nullList.put("language", null);
        final SequencedMap<String, List<Producers.Entry>> nullEntry = new LinkedHashMap<>();
        final java.util.ArrayList<Producers.Entry> entries = new java.util.ArrayList<>();
        entries.add(null);
        nullEntry.put("language", entries);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> new Producers(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> new Producers(nullKey)),
                () -> assertThatNullPointerException().isThrownBy(() -> new Producers(nullList)),
                () -> assertThatNullPointerException().isThrownBy(() -> new Producers(nullEntry)),
                () -> assertThatNullPointerException().isThrownBy(() -> new Producers.Entry(null, "1")),
                () -> assertThatNullPointerException().isThrownBy(() -> new Producers.Entry("x", null)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Producers(new LinkedHashMap<>()).entries(null)));
    }

    @Test
    @DisplayName("equality ignores field order while hashing retains changed versions")
    void comparesAsAMap() {
        final SequencedMap<String, List<Producers.Entry>> firstFields = new LinkedHashMap<>();
        firstFields.put("language", List.of(new Producers.Entry("Tiny", "1")));
        firstFields.put("sdk", List.of(new Producers.Entry("SDK", "2")));
        final SequencedMap<String, List<Producers.Entry>> reorderedFields = new LinkedHashMap<>();
        reorderedFields.put("sdk", List.of(new Producers.Entry("SDK", "2")));
        reorderedFields.put("language", List.of(new Producers.Entry("Tiny", "1")));
        final SequencedMap<String, List<Producers.Entry>> changedFields = new LinkedHashMap<>();
        changedFields.put("language", List.of(new Producers.Entry("Tiny", "3")));
        changedFields.put("sdk", List.of(new Producers.Entry("SDK", "2")));
        final Producers first = new Producers(firstFields);
        final Producers reordered = new Producers(reorderedFields);
        final Producers changed = new Producers(changedFields);

        assertAll(
                () -> assertThat(first).isEqualTo(reordered),
                () -> assertThat(first).hasSameHashCodeAs(reordered),
                () -> assertThat(first).isNotEqualTo(changed),
                () -> assertThat(first.hashCode()).isNotEqualTo(changed.hashCode()),
                () -> assertThat(first).hasToString("Producers[fields=2, entries=2]"));
    }
}
