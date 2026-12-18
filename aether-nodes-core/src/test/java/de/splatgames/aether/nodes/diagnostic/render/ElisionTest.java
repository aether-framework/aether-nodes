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

package de.splatgames.aether.nodes.diagnostic.render;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies middle-frame elision splits, validation, immutability and structural hashing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ElisionTest {

    @ParameterizedTest
    @MethodSource("workedCases")
    @DisplayName("positive limits retain the documented prefix and tail split")
    void appliesWorkedSplits(final int size, final int limit,
                             @NotNull final List<Integer> head, final int skipped,
                             @NotNull final List<Integer> tail) {
        final Elision<Integer> elision = Elision.of(sequence(size), limit);

        assertAll(
                () -> assertThat(elision.head()).containsExactlyElementsOf(head),
                () -> assertThat(elision.skipped()).isEqualTo(skipped),
                () -> assertThat(elision.tail()).containsExactlyElementsOf(tail),
                () -> assertThat(elision.head().size() + elision.skipped() + elision.tail().size())
                        .isEqualTo(size));
    }

    @Test
    @DisplayName("zero limit and fitting input disable elision")
    void zeroAndFittingLimitsKeepAllValues() {
        assertAll(
                () -> assertThat(Elision.of(List.of(0, 1, 2), 0))
                        .isEqualTo(new Elision<>(List.of(0, 1, 2), 0, List.of())),
                () -> assertThat(Elision.of(List.of(0, 1), 2))
                        .isEqualTo(new Elision<>(List.of(0, 1), 0, List.of())));
    }

    @Test
    @DisplayName("limits skipped counts and null elements are validated")
    void validatesComponentsAndLimits() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Elision.of(List.of(), -1)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Elision.of(List.of(), 1001)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Elision<>(List.of(), -1, List.of())),
                () -> assertThatNullPointerException().isThrownBy(() -> Elision.of(null, 1)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Elision.of(java.util.Arrays.asList("ok", null), 1)));
    }

    @Test
    @DisplayName("record lists are defensive unmodifiable copies")
    void copiesListsAndReturnsUnmodifiableValues() {
        final List<String> source = new ArrayList<>(List.of("a", "b", "c"));
        final Elision<String> elision = Elision.of(source, 2);
        source.set(0, "changed");

        assertAll(
                () -> assertThat(elision.head()).containsExactly("a"),
                () -> assertThatThrownBy(() -> elision.head().add("x"))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> elision.tail().add("x"))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("elisions differing only in tail retain distinct hashes")
    void hashesDistinctTailsApart() {
        final Set<Integer> hashes = new HashSet<>();
        for (int index = 0; index < 512; index++) {
            hashes.add(new Elision<>(List.of("same"), 3, List.of("tail-" + index)).hashCode());
        }

        assertThat(hashes).hasSize(512);
    }

    @NotNull
    private static List<Integer> sequence(final int size) {
        final List<Integer> result = new ArrayList<>(size);
        for (int index = 0; index < size; index++) {
            result.add(index);
        }
        return result;
    }

    @NotNull
    private static Stream<Arguments> workedCases() {
        return Stream.of(
                Arguments.of(10, 6, List.of(0, 1, 2), 4, List.of(7, 8, 9)),
                Arguments.of(5, 1, List.of(), 4, List.of(4)),
                Arguments.of(5, 2, List.of(0), 3, List.of(4)),
                Arguments.of(10, 5, List.of(0, 1), 5, List.of(7, 8, 9)),
                Arguments.of(10, 7, List.of(0, 1, 2), 3, List.of(6, 7, 8, 9)));
    }
}
