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

package de.splatgames.aether.nodes.emit.c;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies side-effect-free C atom validation and value semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CAtomTest {

    @Test
    @DisplayName("valid portable non-reserved identifiers become variable atoms")
    void createsVariables() {
        final CAtom mangled = CAtom.variable("an_main");
        final CAtom ordinary = CAtom.variable("v0");

        assertAll(
                () -> assertThat(mangled.text()).isEqualTo("an_main"),
                () -> assertThat(mangled.toString()).isEqualTo("an_main"),
                () -> assertThat(mangled.isVariable()).isTrue(),
                () -> assertThat(ordinary.text()).isEqualTo("v0"));
    }

    @Test
    @DisplayName("invalid and reserved identifiers are rejected with printable text")
    void rejectsInvalidVariables() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> CAtom.variable("if"))
                        .withMessage("if is not a valid, non-reserved C identifier"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> CAtom.variable("")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> CAtom.variable("1x")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> CAtom.variable("a b")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> CAtom.variable("an_div_i32")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> CAtom.variable("é"))
                        .withMessage("\\u00E9 is not a valid, non-reserved C identifier"));
    }

    @Test
    @DisplayName("literal atoms use the selected integer literal form")
    void createsLiterals() {
        final CAtom literal = CAtom.literal(CIntType.INT64, -5);

        assertAll(
                () -> assertThat(literal.text()).isEqualTo("(-INT64_C(5))"),
                () -> assertThat(literal.toString()).isEqualTo("(-INT64_C(5))"),
                () -> assertThat(literal.isVariable()).isFalse());
    }

    @Test
    @DisplayName("atoms compare by kind and exact text")
    void comparesByKindAndText() {
        final CAtom first = CAtom.variable("a");
        final CAtom same = CAtom.variable("a");
        final CAtom other = CAtom.variable("b");

        assertAll(
                () -> assertThat(first).isEqualTo(same),
                () -> assertThat(first.hashCode()).isEqualTo(same.hashCode()),
                () -> assertThat(first).isNotEqualTo(other),
                () -> assertThat(first).isNotEqualTo(null),
                () -> assertThat(first).isNotEqualTo("a"));
    }

    @Test
    @DisplayName("distinct variable names retain well-distributed hashes")
    void distributesVariableHashes() {
        final Set<Integer> hashes = new HashSet<>();
        for (int index = 0; index < 1_000; index++) {
            hashes.add(CAtom.variable("v" + index).hashCode());
        }

        assertThat(hashes).hasSizeGreaterThanOrEqualTo(990);
    }

    @Test
    @DisplayName("null arguments are rejected by name")
    void rejectsNulls() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> CAtom.variable(null))
                        .withMessage("identifier"),
                () -> assertThatNullPointerException().isThrownBy(() -> CAtom.literal(null, 0))
                        .withMessage("type"));
    }
}
