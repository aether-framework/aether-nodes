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

package de.splatgames.aether.nodes.analysis;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies exact identifier text, ordering, equality and hashing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class NameTest {

    @Test
    @DisplayName("null and empty identifier texts are rejected")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullAndEmptyText() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Name.of(null))
                        .withMessage("text"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> Name.of(""))
                        .withMessage("name text must not be empty"));
    }

    @Test
    @DisplayName("all non-empty UTF-16 texts are preserved exactly")
    void preservesAllNonEmptyText() {
        final String loneSurrogate = "\uD800";
        final Name surrogate = Name.of(loneSurrogate);
        final Name whitespace = Name.of(" ");

        assertAll(
                () -> assertThat(surrogate.text()).isEqualTo(loneSurrogate),
                () -> assertThat(surrogate.toString()).isEqualTo(loneSurrogate),
                () -> assertThat(whitespace.text()).isEqualTo(" "));
    }

    @Test
    @DisplayName("equality is case-sensitive and does not normalise Unicode")
    void comparesTextExactly() {
        final Name composed = Name.of("é");
        final Name decomposed = Name.of("é");

        assertAll(
                () -> assertThat(composed).isNotEqualTo(decomposed),
                () -> assertThat(Name.of("A")).isNotEqualTo(Name.of("a")),
                () -> assertThat(Name.of("x")).isEqualTo(Name.of("x")),
                () -> assertThat(Name.of("x")).isNotEqualTo(null));
    }

    @Test
    @DisplayName("hash collisions do not make distinct texts equal")
    void comparesTextAfterHashCollision() {
        final Name left = Name.of("Aa");
        final Name right = Name.of("BB");

        assertAll(
                () -> assertThat(left.hashCode()).isEqualTo(2112),
                () -> assertThat(right.hashCode()).isEqualTo(2112),
                () -> assertThat(left).isNotEqualTo(right));
    }

    @Test
    @DisplayName("ordering follows String UTF-16 order and rejects null")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void ordersByUtf16CodeUnits() {
        assertAll(
                () -> assertThat(Name.of("Z").compareTo(Name.of("a"))).isNegative(),
                () -> assertThat(Name.of("ﬁ").compareTo(Name.of("😀"))).isPositive(),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Name.of("x").compareTo(null))
                        .withMessage("other"));
    }

    @Test
    @DisplayName("the factory creates equal but non-identical instances")
    void createsFreshInstances() {
        final Name first = Name.of("x");
        final Name second = Name.of("x");

        assertAll(
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(first).isNotSameAs(second));
    }

    @Test
    @DisplayName("similar names retain well-distributed text hashes")
    void distributesHashesForSimilarNames() {
        final Set<Integer> hashes = new HashSet<>();
        for (int index = 0; index < 1_000; index++) {
            hashes.add(Name.of("a" + index).hashCode());
        }

        assertThat(hashes).hasSizeGreaterThanOrEqualTo(990);
    }
}
