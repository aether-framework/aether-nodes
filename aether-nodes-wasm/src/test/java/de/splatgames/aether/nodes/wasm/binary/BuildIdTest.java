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

package de.splatgames.aether.nodes.wasm.binary;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies content-derived and explicit build-id value semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BuildIdTest {

    @Test
    @DisplayName("explicit ids copy bytes on construction and access")
    void copiesExplicitBytes() {
        final byte[] source = {1, 2};
        final BuildId.Explicit id = new BuildId.Explicit(source);
        source[0] = 9;
        final byte[] first = id.bytes();
        first[1] = 9;

        assertThat(id.bytes()).containsExactly((byte) 1, (byte) 2);
    }

    @Test
    @DisplayName("explicit ids require at least one byte")
    void rejectsEmptyAndNullExplicitIds() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new BuildId.Explicit(new byte[0]))
                        .withMessage("an explicit build id needs at least one byte"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new BuildId.Explicit(null))
                        .withMessage("bytes"));
    }

    @Test
    @DisplayName("explicit ids compare and hash by byte content")
    void comparesExplicitContent() {
        final BuildId.Explicit first = new BuildId.Explicit(new byte[]{1, 2});
        final BuildId.Explicit second = new BuildId.Explicit(new byte[]{1, 2});
        final BuildId.Explicit different = new BuildId.Explicit(new byte[]{2, 1});
        final Set<Integer> hashes = new HashSet<>();
        for (int value = 0; value < 256; value++) {
            hashes.add(new BuildId.Explicit(new byte[]{(byte) value}).hashCode());
        }

        assertAll(
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(first).hasSameHashCodeAs(second),
                () -> assertThat(first).isNotEqualTo(different),
                () -> assertThat(hashes).hasSize(256));
    }

    @Test
    @DisplayName("explicit id text is lower-case hex and truncates after thirty-two bytes")
    void rendersBoundedHex() {
        final byte[] longId = new byte[33];

        assertAll(
                () -> assertThat(new BuildId.Explicit(new byte[]{0x0A, 0x1B}))
                        .hasToString("Explicit[0a1b]"),
                () -> assertThat(new BuildId.Explicit(longId))
                        .hasToString("Explicit[" + "00".repeat(32) + "...]") );
    }

    @Test
    @DisplayName("all content-derived ids are equal with hash zero")
    void comparesContentIds() {
        final BuildId.Content first = new BuildId.Content();
        final BuildId.Content second = new BuildId.Content();

        assertAll(
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(first.hashCode()).isZero(),
                () -> assertThat(second.hashCode()).isZero());
    }
}
