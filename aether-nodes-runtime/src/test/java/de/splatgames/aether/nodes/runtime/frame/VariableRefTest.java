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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies variable-reference variants, ranges and deterministic hashes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class VariableRefTest {

    @Test
    @DisplayName("variable references remain a frozen three-variant sum")
    void pinsPermittedVariants() {
        assertThat(VariableRef.class.getPermittedSubclasses()).containsExactlyInAnyOrder(
                VariableRef.Local.class, VariableRef.Captured.class, VariableRef.Unresolved.class);
    }

    @Test
    @DisplayName("local validates its kind and complete slot range")
    void validatesLocalComponents() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new VariableRef.Local(null, 0))
                        .withMessage("kind"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new VariableRef.Local(SlotKind.OBJECT, -1))
                        .withMessage("slot must be in 0..65535: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new VariableRef.Local(SlotKind.OBJECT, 65_536))
                        .withMessage("slot must be in 0..65535: 65536"),
                () -> assertThat(new VariableRef.Local(SlotKind.OBJECT, 65_535).slot()).isEqualTo(65_535));
    }

    @Test
    @DisplayName("captured validates depth, kind and slot ranges")
    void validatesCapturedComponents() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new VariableRef.Captured(0, SlotKind.OBJECT, 0))
                        .withMessage("depth must be in 1..65535: 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new VariableRef.Captured(65_536, SlotKind.OBJECT, 0))
                        .withMessage("depth must be in 1..65535: 65536"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new VariableRef.Captured(1, null, 0))
                        .withMessage("kind"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new VariableRef.Captured(1, SlotKind.PRIMITIVE, -1))
                        .withMessage("slot must be in 0..65535: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new VariableRef.Captured(1, SlotKind.PRIMITIVE, 65_536))
                        .withMessage("slot must be in 0..65535: 65536"));
    }

    @Test
    @DisplayName("local and captured compare every component")
    void comparesComponents() {
        final VariableRef.Local local = new VariableRef.Local(SlotKind.PRIMITIVE, 3);
        final VariableRef.Captured captured = new VariableRef.Captured(2, SlotKind.PRIMITIVE, 3);

        assertAll(
                () -> assertThat(local).isEqualTo(new VariableRef.Local(SlotKind.PRIMITIVE, 3)),
                () -> assertThat(local).isNotEqualTo(new VariableRef.Local(SlotKind.OBJECT, 3)),
                () -> assertThat(local).isNotEqualTo(new VariableRef.Local(SlotKind.PRIMITIVE, 4)),
                () -> assertThat(captured).isEqualTo(new VariableRef.Captured(2, SlotKind.PRIMITIVE, 3)),
                () -> assertThat(captured).isNotEqualTo(new VariableRef.Captured(1, SlotKind.PRIMITIVE, 3)),
                () -> assertThat(captured).isNotEqualTo(new VariableRef.Captured(2, SlotKind.OBJECT, 3)),
                () -> assertThat(captured).isNotEqualTo(new VariableRef.Captured(2, SlotKind.PRIMITIVE, 4)));
    }

    @Test
    @DisplayName("local and captured hashes are literal and distinguish practical capture depths")
    void hashesDeterministicallyAndApart() {
        final Set<Integer> hashes = new HashSet<>();
        for (int depth = 1; depth <= 1_000; depth++) {
            hashes.add(new VariableRef.Captured(depth, SlotKind.PRIMITIVE, 3).hashCode());
        }

        assertAll(
                () -> assertThat(new VariableRef.Local(SlotKind.PRIMITIVE, 3).hashCode()).isEqualTo(7),
                () -> assertThat(new VariableRef.Captured(2, SlotKind.PRIMITIVE, 3).hashCode())
                        .isEqualTo(262_151),
                () -> assertThat(hashes).hasSize(1_000));
    }

    @Test
    @DisplayName("unresolved rejects a null name and retains a valid name")
    void validatesUnresolvedName() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new VariableRef.Unresolved(null))
                        .withMessage("name"),
                () -> assertThat(new VariableRef.Unresolved("missing").name()).isEqualTo("missing"));
    }
}
