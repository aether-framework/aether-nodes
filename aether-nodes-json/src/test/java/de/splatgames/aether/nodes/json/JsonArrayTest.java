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

package de.splatgames.aether.nodes.json;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable list and compact primitive JSON arrays.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsonArrayTest {

    @Test
    @DisplayName("primitive storage copies input and compares equal to boxed number storage")
    void primitiveStorageEqualsBoxedStorage() {
        final int[] source = {1, 2};
        final JsonArray compact = JsonArray.ofInts(source);
        source[0] = 9;
        final JsonArray boxed = JsonArray.of(List.of(JsonNumber.of(1), JsonNumber.of(2)));
        assertAll(
                () -> assertThat(compact).isEqualTo(boxed),
                () -> assertThat(compact.hashCode()).isEqualTo(boxed.hashCode()),
                () -> assertThat(compact.toJson()).isEqualTo("[1,2]"),
                () -> assertThat(compact.get(0)).isEqualTo(JsonNumber.of(1)),
                () -> assertThat(compact.elements().get(0)).isNotSameAs(compact.elements().get(0)));
    }

    @Test
    @DisplayName("list construction copies its source and exposes an unmodifiable view")
    void copiesAndProtectsListStorage() {
        final List<JsonValue> source = new ArrayList<>(List.of(JsonNull.INSTANCE));
        final JsonArray array = JsonArray.of(source);
        source.clear();
        assertThat(array.elements()).containsExactly(JsonNull.INSTANCE);
        assertThatThrownBy(() -> array.elements().add(JsonBoolean.TRUE))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("a million-element array renders only a bounded prefix")
    void boundsHugeArrayToString() {
        final JsonArray array = JsonArray.ofInts(new int[1_000_000]);
        assertThat(array.toString()).hasSizeLessThanOrEqualTo(259).endsWith("...");
    }

    @Test
    @DisplayName("empty is shared and invalid indexes or null elements are rejected")
    void handlesEmptyAndRejectsInvalidInput() {
        assertThat(JsonArray.empty()).isSameAs(JsonArray.empty()).matches(JsonArray::isEmpty);
        assertThatIndexOutOfBoundsException().isThrownBy(() -> JsonArray.empty().get(0));
        assertThatIndexOutOfBoundsException().isThrownBy(() -> JsonArray.ofInts(new int[] {1}).get(-1));
        assertThatNullPointerException().isThrownBy(() -> JsonArray.of(null));
        final List<JsonValue> withNull = new ArrayList<>();
        withNull.add(null);
        assertThatNullPointerException().isThrownBy(() -> JsonArray.of(withNull));
        assertThatNullPointerException().isThrownBy(() -> JsonArray.ofInts(null));
    }
}
