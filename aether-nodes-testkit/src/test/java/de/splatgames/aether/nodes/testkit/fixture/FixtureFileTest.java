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

package de.splatgames.aether.nodes.testkit.fixture;

import de.splatgames.aether.nodes.source.text.TextRange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable file access, deterministic metadata and bounded rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FixtureFileTest {

    @Test
    @DisplayName("metadata sorts by key and all parser collections are defensively frozen")
    void freezesCollectionsInDeterministicOrder() {
        final Map<String, String> metadata = new HashMap<>();
        metadata.put("z", "last");
        metadata.put("a", "first");
        final List<FixtureAnnotation> annotations = new ArrayList<>();
        annotations.add(new FixtureAnnotation("/main", TextRange.of(0, 1), 2, "def", null, "one"));
        annotations.add(new FixtureAnnotation("/main", null, 3, "help", null, "two"));
        final FixtureFile file = new FixtureFile("/main", "x\n", metadata, annotations, List.of(1, 1));
        metadata.clear();
        annotations.clear();

        assertAll(
                () -> assertThat(List.copyOf(file.metadata().keySet())).containsExactly("a", "z"),
                () -> assertThat(file.annotations()).hasSize(2),
                () -> assertThat(file.annotations("def")).extracting(FixtureAnnotation::payload)
                        .containsExactly("one"),
                () -> assertThat(file.cursorOffset()).isEqualTo(1),
                () -> assertThatThrownBy(() -> file.metadata().put("x", "y"))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> file.annotations().add(file.annotations().getFirst()))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("a file without cursors uses minus one and renders bounded counts")
    void rendersWithoutText() {
        final FixtureFile file = new FixtureFile("/main", "secret", Map.of(), List.of(), List.of());

        assertAll(
                () -> assertThat(file.cursorOffset()).isEqualTo(-1),
                () -> assertThat(file.toString())
                        .isEqualTo("FixtureFile[path=/main, length=6, annotations=0, cursor=-1]"),
                () -> assertThat(file.toString()).doesNotContain("secret"),
                () -> assertThat(file).isNotEqualTo(
                        new FixtureFile("/main", "secret", Map.of(), List.of(), List.of())));
    }

    @Test
    @DisplayName("tag filtering rejects null")
    void tagFilteringRejectsNull() {
        final FixtureFile file = new FixtureFile("/main", "", Map.of(), List.of(), List.of());

        assertThatNullPointerException().isThrownBy(() -> file.annotations(null)).withMessage("tag");
    }
}
