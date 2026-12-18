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

package de.splatgames.aether.nodes.preprocess.token.internal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies canonical Prosser hide-set interning and set operations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HideSetsTest {

    @Test
    @DisplayName("zero is the canonical empty hide set")
    void emptySetHasCanonicalIdentity() {
        final HideSets sets = new HideSets();

        assertAll(
                () -> assertThat(sets.empty()).isZero(),
                () -> assertThat(sets.size(sets.empty())).isZero(),
                () -> assertThat(sets.toArray(sets.empty())).isEmpty(),
                () -> assertThat(sets.union(0, 0)).isZero(),
                () -> assertThat(sets.intersect(0, 0)).isZero());
    }

    @Test
    @DisplayName("addition is sorted, idempotent, and content-interned")
    void additionInternsCanonicalContents() {
        final HideSets sets = new HideSets();
        final int five = sets.add(0, 5);
        final int twoFive = sets.add(five, 2);
        final int same = sets.add(sets.add(0, 2), 5);

        assertAll(
                () -> assertThat(sets.add(twoFive, 2)).isEqualTo(twoFive),
                () -> assertThat(same).isEqualTo(twoFive),
                () -> assertThat(sets.toArray(twoFive)).containsExactly(2, 5),
                () -> assertThat(sets.contains(twoFive, 2)).isTrue(),
                () -> assertThat(sets.contains(twoFive, 3)).isFalse());
    }

    @Test
    @DisplayName("union and intersection are commutative and memoized")
    void setOperationsAreCanonical() {
        final HideSets sets = new HideSets();
        int evens = 0;
        int thirds = 0;
        for (int value = 0; value < 1_000; value++) {
            if ((value & 1) == 0) {
                evens = sets.add(evens, value);
            }
            if (value % 3 == 0) {
                thirds = sets.add(thirds, value);
            }
        }
        final int evenSet = evens;
        final int thirdSet = thirds;
        final int union = sets.union(evenSet, thirdSet);
        final int intersection = sets.intersect(evenSet, thirdSet);

        assertAll(
                () -> assertThat(sets.union(thirdSet, evenSet)).isEqualTo(union),
                () -> assertThat(sets.union(evenSet, thirdSet)).isEqualTo(union),
                () -> assertThat(sets.intersect(thirdSet, evenSet)).isEqualTo(intersection),
                () -> assertThat(sets.intersect(evenSet, thirdSet)).isEqualTo(intersection),
                () -> assertThat(sets.size(union)).isEqualTo(667),
                () -> assertThat(sets.size(intersection)).isEqualTo(167),
                () -> assertThat(sets.union(0, evenSet)).isEqualTo(evenSet),
                () -> assertThat(sets.intersect(0, evenSet)).isZero());
    }

    @Test
    @DisplayName("repeated additions over a small name set reuse identifiers")
    void repeatedAdditionsReuseIdentifiers() {
        final HideSets sets = new HideSets();
        final int[] identifiers = new int[8];
        for (int repetition = 0; repetition < 100_000; repetition++) {
            final int name = repetition & 7;
            final int identifier = sets.add(0, name);
            if (identifiers[name] == 0) {
                identifiers[name] = identifier;
            }
            assertThat(identifier).isEqualTo(identifiers[name]);
        }

        assertThat(identifiers).doesNotContain(0);
    }

    @Test
    @DisplayName("invalid identifiers fail before probing interned storage")
    void rejectsInvalidIdentifiers() {
        final HideSets sets = new HideSets();

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> sets.add(0, -1)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> sets.contains(0, -1)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> sets.size(1)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> sets.union(0, 1)));
    }
}
