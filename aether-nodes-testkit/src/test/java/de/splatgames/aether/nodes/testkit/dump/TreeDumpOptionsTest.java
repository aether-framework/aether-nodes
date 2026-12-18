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

package de.splatgames.aether.nodes.testkit.dump;

import de.splatgames.aether.nodes.syntax.TriviaDisplay;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable tree-dump option defaults, copies and value semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TreeDumpOptionsTest {

    @Test
    @DisplayName("defaults are shared with ranges and sibling trivia enabled")
    void defaultsAreShared() {
        final TreeDumpOptions first = TreeDumpOptions.defaults();
        final TreeDumpOptions second = TreeDumpOptions.defaults();

        assertAll(
                () -> assertThat(first).isSameAs(second),
                () -> assertThat(first.ranges()).isTrue(),
                () -> assertThat(first.trivia()).isSameAs(TriviaDisplay.SIBLINGS));
    }

    @Test
    @DisplayName("withRanges always returns a new value even when unchanged")
    void rangeCopyAlwaysAllocates() {
        final TreeDumpOptions defaults = TreeDumpOptions.defaults();
        final TreeDumpOptions copy = defaults.withRanges(true);

        assertAll(
                () -> assertThat(copy).isNotSameAs(defaults),
                () -> assertThat(copy).isEqualTo(defaults),
                () -> assertThat(copy.hashCode()).isEqualTo(defaults.hashCode()));
    }

    @Test
    @DisplayName("withTrivia always returns a new value even when unchanged")
    void triviaCopyAlwaysAllocates() {
        final TreeDumpOptions defaults = TreeDumpOptions.defaults();
        final TreeDumpOptions copy = defaults.withTrivia(TriviaDisplay.SIBLINGS);

        assertAll(
                () -> assertThat(copy).isNotSameAs(defaults),
                () -> assertThat(copy).isEqualTo(defaults));
    }

    @Test
    @DisplayName("boolean trivia copies select sibling and hidden representations")
    void booleanTriviaSelectsTwoRepresentations() {
        final TreeDumpOptions defaults = TreeDumpOptions.defaults();

        assertAll(
                () -> assertThat(defaults.withTrivia(true).trivia()).isSameAs(TriviaDisplay.SIBLINGS),
                () -> assertThat(defaults.withTrivia(false).trivia()).isSameAs(TriviaDisplay.HIDDEN));
    }

    @Test
    @DisplayName("enum trivia copy can select attached representation")
    void enumTriviaSelectsAttached() {
        final TreeDumpOptions options = TreeDumpOptions.defaults().withTrivia(TriviaDisplay.ATTACHED);

        assertThat(options.trivia()).isSameAs(TriviaDisplay.ATTACHED);
    }

    @Test
    @DisplayName("enum trivia copy rejects null by parameter name")
    void enumTriviaRejectsNull() {
        assertThatNullPointerException()
                .isThrownBy(() -> TreeDumpOptions.defaults().withTrivia((TriviaDisplay) null))
                .withMessage("trivia");
    }

    @Test
    @DisplayName("all six option combinations have distinct deterministic hashes")
    void allCombinationsHaveDistinctHashes() {
        final List<Integer> hashes = new ArrayList<>();
        for (final boolean ranges : List.of(false, true)) {
            for (final TriviaDisplay trivia : TriviaDisplay.values()) {
                hashes.add(TreeDumpOptions.defaults().withRanges(ranges).withTrivia(trivia).hashCode());
            }
        }

        assertThat(hashes).doesNotHaveDuplicates().hasSize(6);
    }

    @Test
    @DisplayName("selected option hashes have process-stable literal values")
    void hashesHaveStableLiteralValues() {
        assertAll(
                () -> assertThat(TreeDumpOptions.defaults().hashCode()).isEqualTo(38161),
                () -> assertThat(TreeDumpOptions.defaults().withRanges(false)
                        .withTrivia(TriviaDisplay.ATTACHED).hashCode()).isEqualTo(38348));
    }

    @Test
    @DisplayName("equal options built by different routes are symmetric and hash equal")
    void equalOptionsAreSymmetricAndHashEqual() {
        final TreeDumpOptions first = TreeDumpOptions.defaults().withRanges(false).withTrivia(false);
        final TreeDumpOptions second = TreeDumpOptions.defaults()
                .withTrivia(TriviaDisplay.HIDDEN)
                .withRanges(false);

        assertAll(
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(second).isEqualTo(first),
                () -> assertThat(first).isNotEqualTo(null).isNotEqualTo("options"),
                () -> assertThat(first.hashCode()).isEqualTo(second.hashCode()));
    }

    @Test
    @DisplayName("toString names both default settings")
    void toStringNamesSettings() {
        assertThat(TreeDumpOptions.defaults().toString())
                .isEqualTo("TreeDumpOptions[ranges=true, trivia=SIBLINGS]");
    }
}
