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

package de.splatgames.aether.nodes.runtime.frame;

import de.splatgames.aether.nodes.source.Span;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies declaration result validation, equality and deterministic hashing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DeclarationTest {

    @Test
    @DisplayName("declaration remains a frozen two-variant sum")
    void pinsPermittedVariants() {
        assertThat(Declaration.class.getPermittedSubclasses())
                .containsExactlyInAnyOrder(Declaration.Declared.class, Declaration.Duplicate.class);
    }

    @Test
    @DisplayName("declared validates its kind and complete slot range")
    void validatesDeclaredComponents() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Declaration.Declared(null, 0))
                        .withMessage("kind"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Declaration.Declared(SlotKind.OBJECT, -1))
                        .withMessage("slot must be in 0..65535: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Declaration.Declared(SlotKind.OBJECT, 65_536))
                        .withMessage("slot must be in 0..65535: 65536"),
                () -> assertThat(new Declaration.Declared(SlotKind.OBJECT, 65_535).slot()).isEqualTo(65_535));
    }

    @Test
    @DisplayName("declared compares both components and renders the record shape")
    void comparesAndRendersDeclared() {
        final Declaration.Declared declared = new Declaration.Declared(SlotKind.PRIMITIVE, 0);

        assertAll(
                () -> assertThat(declared).isEqualTo(new Declaration.Declared(SlotKind.PRIMITIVE, 0)),
                () -> assertThat(declared).isNotEqualTo(new Declaration.Declared(SlotKind.OBJECT, 0)),
                () -> assertThat(declared).isNotEqualTo(new Declaration.Declared(SlotKind.PRIMITIVE, 1)),
                () -> assertThat(declared).isNotEqualTo(null),
                () -> assertThat(declared.toString()).isEqualTo("Declared[kind=PRIMITIVE, slot=0]"));
    }

    @Test
    @DisplayName("declared hashes are literal and collision-free across both slot spaces")
    void hashesDeclaredDeterministicallyAndApart() {
        final Set<Integer> hashes = new HashSet<>();
        for (int slot = 0; slot < 65_536; slot++) {
            hashes.add(new Declaration.Declared(SlotKind.OBJECT, slot).hashCode());
            hashes.add(new Declaration.Declared(SlotKind.PRIMITIVE, slot).hashCode());
        }

        assertAll(
                () -> assertThat(new Declaration.Declared(SlotKind.OBJECT, 3).hashCode()).isEqualTo(6),
                () -> assertThat(new Declaration.Declared(SlotKind.PRIMITIVE, 3).hashCode()).isEqualTo(7),
                () -> assertThat(hashes).hasSize(131_072));
    }

    @Test
    @DisplayName("duplicate rejects a null name and permits an absent previous span")
    void validatesDuplicateComponents() {
        final Declaration.Duplicate withoutSpan = new Declaration.Duplicate("x", null);
        final Span span = Span.of(2, 3, 5);
        final Declaration.Duplicate withSpan = new Declaration.Duplicate("x", span);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Declaration.Duplicate(null, null))
                        .withMessage("name"),
                () -> assertThat(withoutSpan.previous()).isNull(),
                () -> assertThat(withSpan.previous()).isSameAs(span));
    }
}
