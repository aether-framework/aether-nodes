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

package de.splatgames.aether.nodes.tree;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bounded cancellation polling and no-cancellation overload equivalence for record-tree helpers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RecordTreesCancellationTest {

    @Test
    @DisplayName("dump, equality, hashing and unsharing observe cancellation after 1,024 visits")
    void cancelsLongOperations() {
        final RecordFixtures.Expr first = RecordFixtures.chain(1_100);
        final RecordFixtures.Expr second = RecordFixtures.chain(1_100);
        final Cancellation cancelled = () -> true;

        assertAll(
                () -> assertThatThrownBy(() -> RecordFixtures.TREES.dump(first, cancelled))
                        .isSameAs(CancelledException.shared()),
                () -> assertThatThrownBy(() -> RecordFixtures.TREES.equal(first, second, cancelled))
                        .isSameAs(CancelledException.shared()),
                () -> assertThatThrownBy(() -> RecordFixtures.TREES.hash(first, cancelled))
                        .isSameAs(CancelledException.shared()),
                () -> assertThatThrownBy(() -> RecordFixtures.TREES.unshare(first, cancelled))
                        .isSameAs(CancelledException.shared()));
    }

    @Test
    @DisplayName("short forms match overloads using Cancellation.NONE")
    void shortFormsUseNoCancellation() {
        final RecordFixtures.Expr first = RecordFixtures.chain(20);
        final RecordFixtures.Expr second = RecordFixtures.chain(20);

        assertAll(
                () -> assertThat(RecordFixtures.TREES.dump(first))
                        .isEqualTo(RecordFixtures.TREES.dump(first, Cancellation.NONE)),
                () -> assertThat(RecordFixtures.TREES.equal(first, second))
                        .isEqualTo(RecordFixtures.TREES.equal(first, second, Cancellation.NONE)),
                () -> assertThat(RecordFixtures.TREES.hash(first))
                        .isEqualTo(RecordFixtures.TREES.hash(first, Cancellation.NONE)),
                () -> assertThat(RecordFixtures.TREES.unshare(first))
                        .isSameAs(RecordFixtures.TREES.unshare(first, Cancellation.NONE)));
    }

    @Test
    @DisplayName("a pre-cancelled token is not polled for fewer than 1,024 visits")
    void smallOperationsCompleteBeforeFirstPoll() {
        final RecordFixtures.Expr first = RecordFixtures.chain(10);
        final RecordFixtures.Expr second = RecordFixtures.chain(10);
        final Cancellation cancelled = () -> true;

        assertAll(
                () -> assertThat(RecordFixtures.TREES.dump(first, cancelled)).isNotEmpty(),
                () -> assertThat(RecordFixtures.TREES.equal(first, second, cancelled)).isTrue(),
                () -> assertThat(RecordFixtures.TREES.hash(first, cancelled))
                        .isEqualTo(RecordFixtures.TREES.hash(second, cancelled)),
                () -> assertThat(RecordFixtures.TREES.unshare(first, cancelled)).isSameAs(first));
    }
}
