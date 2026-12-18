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

package de.splatgames.aether.nodes.json.codec;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies RFC 6901 pointer construction, parsing, escaping, and immutability.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsonPointerTest {

    @Test
    @DisplayName("parses and renders RFC pointer escapes in their required order")
    void parsesAndRendersPointers() {
        assertAll(
                () -> assertThat(JsonPointer.parse("/a~1b/m~0n").segments()).containsExactly("a/b", "m~n"),
                () -> assertThat(JsonPointer.parse("/~01").segments()).containsExactly("~1"),
                () -> assertThat(JsonPointer.parse("")).isSameAs(JsonPointer.root()),
                () -> assertThat(JsonPointer.parse("/").segments()).containsExactly(""),
                () -> assertThat(JsonPointer.of("a/b", "m~n").toString()).isEqualTo("/a~1b/m~0n"));
    }

    @Test
    @DisplayName("rejects malformed pointers and invalid escapes")
    void rejectsMalformedPointers() {
        assertThatIllegalArgumentException().isThrownBy(() -> JsonPointer.parse("a"));
        assertThatIllegalArgumentException().isThrownBy(() -> JsonPointer.parse("/~2"));
        assertThatIllegalArgumentException().isThrownBy(() -> JsonPointer.parse("/~"));
    }

    @Test
    @DisplayName("construction, parsing, and child extension reject every null reference")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullArguments() {
        assertThatNullPointerException().isThrownBy(() -> new JsonPointer(null));
        assertThatNullPointerException().isThrownBy(() -> new JsonPointer(Arrays.asList("a", null)));
        assertThatNullPointerException().isThrownBy(() -> JsonPointer.of((String[]) null));
        assertThatNullPointerException().isThrownBy(() -> JsonPointer.of("a", null));
        assertThatNullPointerException().isThrownBy(() -> JsonPointer.parse(null));
        assertThatNullPointerException().isThrownBy(() -> JsonPointer.root().child(null));
    }

    @Test
    @DisplayName("copies segments and appends children without mutating the parent")
    void copiesAndAppendsSegments() {
        final List<String> mutable = new ArrayList<>(List.of("a"));
        final JsonPointer pointer = new JsonPointer(mutable);
        mutable.add("b");
        final JsonPointer child = pointer.child("c");
        assertAll(
                () -> assertThat(pointer.segments()).containsExactly("a"),
                () -> assertThat(child.segments()).containsExactly("a", "c"),
                () -> assertThatThrownBy(() -> pointer.segments().add("x"))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThat(JsonPointer.of("a").hashCode()).isEqualTo(128),
                () -> assertThat(List.of(JsonPointer.of(), JsonPointer.of(""), JsonPointer.of("", "")))
                        .doesNotHaveDuplicates());
    }
}
