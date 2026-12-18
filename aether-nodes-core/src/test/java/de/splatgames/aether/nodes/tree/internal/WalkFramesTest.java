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

package de.splatgames.aether.nodes.tree.internal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies parallel frame-stack storage, growth and bounds failures.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WalkFramesTest {

    @Test
    @DisplayName("push pop and cursor operations retain each active level")
    void storesFramesAndCursors() {
        final WalkFrames<String> frames = new WalkFrames<>();
        frames.push("root", List.of("left", "right"));
        frames.advance(0);
        frames.push("left", List.of());
        final List<String> storedChildren = List.copyOf(frames.children(0));

        assertAll(
                () -> assertThat(frames.depth()).isEqualTo(2),
                () -> assertThat(frames.isEmpty()).isFalse(),
                () -> assertThat(frames.node(0)).isEqualTo("root"),
                () -> assertThat(storedChildren).containsExactly("left", "right"),
                () -> assertThat(frames.cursor(0)).isEqualTo(1),
                () -> assertThat(frames.node(1)).isEqualTo("left"));

        frames.pop();
        frames.setCursor(0, 2);
        assertThat(frames.depth()).isEqualTo(1);
        assertThat(frames.cursor(0)).isEqualTo(2);
        frames.clear();
        assertThat(frames.isEmpty()).isTrue();
    }

    @Test
    @DisplayName("frame arrays grow beyond their initial capacity")
    void growsFrameArrays() {
        final WalkFrames<Integer> frames = new WalkFrames<>();
        for (int value = 0; value < 100; value++) {
            frames.push(value, List.of());
        }

        assertAll(
                () -> assertThat(frames.depth()).isEqualTo(100),
                () -> assertThat(frames.node(0)).isZero(),
                () -> assertThat(frames.node(99)).isEqualTo(99));
    }

    @Test
    @DisplayName("invalid levels and empty pop fail without changing the stack")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsInvalidAccess() {
        final WalkFrames<String> frames = new WalkFrames<>();

        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(frames::pop)
                        .withMessage("cannot pop an empty walk frame stack"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> frames.node(0))
                        .withMessage("level 0 is outside 0..-1"),
                () -> assertThatNullPointerException().isThrownBy(() -> frames.push(null, List.of())),
                () -> assertThatNullPointerException().isThrownBy(() -> frames.push("x", null)));
    }
}
