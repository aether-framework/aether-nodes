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

package de.splatgames.aether.nodes.driver.input;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies portable unit identities and wire forms.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class UnitIdTest {

    @Test
    @DisplayName("a valid unit round-trips through its wire representation")
    void roundTripsWireRepresentation() {
        final UnitId unit = new UnitId("src", "a/b.calc");
        assertAll(
                () -> assertThat(unit.root()).isEqualTo("src"),
                () -> assertThat(unit.path()).isEqualTo("a/b.calc"),
                () -> assertThat(unit.toWire()).isEqualTo("src:a/b.calc"),
                () -> assertThat(unit.toString()).isEqualTo("src:a/b.calc"),
                () -> assertThat(UnitId.parse(unit.toWire())).isEqualTo(unit));
    }

    @Test
    @DisplayName("the first colon separates a root from a path containing colons")
    void preservesColonsInPath() {
        assertThat(UnitId.parse("src:a:b")).isEqualTo(new UnitId("src", "a:b"));
    }

    @Test
    @DisplayName("valid dot-shaped path segments remain ordinary names")
    void acceptsOrdinaryDotNames() {
        assertThat(new UnitId("src", ".hidden").path()).isEqualTo(".hidden");
        assertThat(new UnitId("src", "...").path()).isEqualTo("...");
        assertThat(new UnitId("src", "a..b").path()).isEqualTo("a..b");
        assertThat(new UnitId("A_1.-", "emoji-😀").path()).isEqualTo("emoji-😀");
    }

    @Test
    @DisplayName("invalid relative paths are rejected with their violated rule")
    void rejectsInvalidPaths() {
        final String[] invalid = {
            "", ".", "..", "/a", "a/", "a//b", "a/./b", "a/../b", "a\\b", "a\0b", "a\uD800"
        };
        for (final String path : invalid) {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> new UnitId("src", path))
                    .withMessageContaining("unit path");
        }
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new UnitId("src", "x".repeat(4_097)))
                .withMessageContaining("4096");
    }

    @Test
    @DisplayName("invalid roots and wire forms are rejected")
    void rejectsInvalidRootsAndWireForms() {
        final String[] invalidRoots = {"", "s:c", "s/c", "x".repeat(129)};
        for (final String root : invalidRoots) {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> new UnitId(root, "a"))
                    .withMessageContaining("unit root");
        }
        assertThatIllegalArgumentException()
                .isThrownBy(() -> UnitId.parse("src-a"))
                .withMessageContaining("missing ':'");
    }

    @Test
    @DisplayName("reference inputs are rejected by name")
    void rejectsNullInputs() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> new UnitId(null, "a")).withMessage("root"),
                () -> assertThatNullPointerException().isThrownBy(() -> new UnitId("src", null)).withMessage("path"),
                () -> assertThatNullPointerException().isThrownBy(() -> UnitId.parse(null)).withMessage("wire"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new UnitId("src", "a").compareTo(null))
                        .withMessage("other"));
    }

    @Test
    @DisplayName("comparison orders roots before paths using String order")
    void comparesByRootThenPath() {
        assertAll(
                () -> assertThat(new UnitId("src", "b").compareTo(new UnitId("test", "a"))).isNegative(),
                () -> assertThat(new UnitId("src", "a-b").compareTo(new UnitId("src", "a/b"))).isNegative(),
                () -> assertThat(new UnitId("src", "a").compareTo(new UnitId("src", "a"))).isZero());
    }

    @Test
    @DisplayName("hash codes remain distributed when only paths differ")
    void distributesHashesAcrossPaths() {
        final Set<Integer> hashes = new HashSet<>();
        for (int index = 0; index < 1_000; index++) {
            hashes.add(new UnitId("src", "path" + index).hashCode());
        }
        assertThat(hashes).hasSizeGreaterThanOrEqualTo(990);
    }
}
