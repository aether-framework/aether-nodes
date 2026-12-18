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

package de.splatgames.aether.nodes.kit.config.value;

import de.splatgames.aether.nodes.source.Span;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies list copying, provenance-sensitive equality, order, factories, and bounded text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ListValueTest {

    @Test
    @DisplayName("constructor copies entries and exposes an unmodifiable list")
    void copiesEntries() {
        final List<ListValue.Element> source = new ArrayList<>();
        source.add(new ListValue.Element(IntegerValue.of(1), null));
        final ListValue value = new ListValue(source);

        source.add(new ListValue.Element(IntegerValue.of(2), null));

        assertAll(
                () -> assertThat(value.elements()).hasSize(1),
                () -> assertThatThrownBy(() -> value.elements().add(
                        new ListValue.Element(IntegerValue.of(3), null)))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("constructor validates a sequential list without indexed reads")
    void validatesSequentialListsInLinearTime() {
        final IterationOnlyList<ListValue.Element> source = new IterationOnlyList<>(List.of(
                new ListValue.Element(IntegerValue.of(1), null),
                new ListValue.Element(IntegerValue.of(2), null)));

        final ListValue value = new ListValue(source);

        assertAll(
                () -> assertThat(value.elements()).hasSize(2),
                () -> assertThat(source.indexedReads()).isZero());
    }

    @Test
    @DisplayName("constructor and element reject null")
    void rejectsNulls() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ListValue(null))
                        .withMessage("elements"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ListValue(Arrays.asList(
                                new ListValue.Element(IntegerValue.of(1), null), null)))
                        .withMessage("elements[1]"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ListValue.Element(null, null))
                        .withMessage("value"));
    }

    @Test
    @DisplayName("factory copies its array and assigns null sites")
    void createsFromValues() {
        final ConfigValue[] source = {IntegerValue.of(1), StringValue.of("two")};
        final ListValue value = ListValue.of(source);
        source[0] = IntegerValue.of(9);

        assertAll(
                () -> assertThat(value.elements()).containsExactly(
                        new ListValue.Element(IntegerValue.of(1), null),
                        new ListValue.Element(StringValue.of("two"), null)),
                () -> assertThat(ListValue.of().elements()).isEmpty(),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ListValue.of((ConfigValue[]) null))
                        .withMessage("values"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ListValue.of(IntegerValue.of(1), null))
                        .withMessage("values[1]"));
    }

    @Test
    @DisplayName("equality includes sites while sameness ignores them")
    void comparesSitesSeparatelyFromMeaning() {
        final ListValue first = new ListValue(List.of(
                new ListValue.Element(IntegerValue.of(1), Span.of(0, 1, 2))));
        final ListValue second = new ListValue(List.of(
                new ListValue.Element(IntegerValue.of(1), Span.of(1, 3, 4))));

        assertAll(
                () -> assertThat(first).isNotEqualTo(second),
                () -> assertThat(first.sameAs(second)).isTrue());
    }

    @Test
    @DisplayName("element hashing substitutes a stable hash for configuration null")
    void hashesNullElementsDeterministically() {
        final ListValue.Element element = new ListValue.Element(NullValue.INSTANCE, null);

        assertThat(element.hashCode()).isEqualTo(1_614_291_220);
    }

    @Test
    @DisplayName("element order participates in equality, sameness, and hashing")
    void comparesElementOrder() {
        final ListValue first = ListValue.of(IntegerValue.of(1), IntegerValue.of(2));
        final ListValue reversed = ListValue.of(IntegerValue.of(2), IntegerValue.of(1));

        assertAll(
                () -> assertThat(first).isNotEqualTo(reversed),
                () -> assertThat(first.sameAs(reversed)).isFalse(),
                () -> assertThat(first.hashCode()).isNotEqualTo(reversed.hashCode()),
                () -> assertThat(first).hasToString("ListValue[size=2]"));
    }
}
