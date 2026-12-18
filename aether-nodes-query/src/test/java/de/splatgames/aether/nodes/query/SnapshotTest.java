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

package de.splatgames.aether.nodes.query;

import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.InputDef;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies snapshot observation, request cancellation, validation and lifecycle behavior.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SnapshotTest {

    @Test
    @DisplayName("fresh snapshot captures revision and exposes stable observations")
    void exposesFreshState() {
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
             Snapshot snapshot = engine.snapshot()) {
            assertAll(
                    () -> assertThat(snapshot.revision()).isEqualTo(engine.revision()),
                    () -> assertThat(snapshot.isCancelled()).isFalse(),
                    () -> assertThat(snapshot.cancelReason()).isNull(),
                    () -> assertThat(snapshot.cancellation()).isSameAs(snapshot.cancellation()),
                    () -> assertThat(snapshot.statistics()).isEqualTo(engine.statistics()),
                    () -> assertThat(snapshot.toString())
                            .isEqualTo("Snapshot[revision=1, cancelled=no, closed=false]"));
        }
    }

    @Test
    @DisplayName("close is idempotent and rejects every later read before argument validation")
    @SuppressWarnings("NullArgumentForNonNullParameter") // Deliberately verifies closed-state precedence.
    void closesIdempotently() {
        final QueryDef<String, String> identity = QueryDef.of("identity", (context, key) -> key);
        final InputDef<String, String> input = InputDef.of("input");
        final Accumulator<String> values = Accumulator.of("values");
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            final Snapshot snapshot = engine.snapshot();
            snapshot.close();
            snapshot.close();

            assertAll(
                    () -> assertThat(engine.openSnapshots()).isZero(),
                    () -> assertThatIllegalStateException()
                            .isThrownBy(() -> snapshot.get(null, null))
                            .withMessage("the snapshot is closed"),
                    () -> assertThatIllegalStateException()
                            .isThrownBy(() -> snapshot.inputOrNull(input, "k"))
                            .withMessage("the snapshot is closed"),
                    () -> assertThatIllegalStateException()
                            .isThrownBy(() -> snapshot.accumulated(identity, "k", values))
                            .withMessage("the snapshot is closed"),
                    () -> assertThat(snapshot.revision()).isEqualTo(1L),
                    () -> assertThat(snapshot.statistics()).isEqualTo(engine.statistics()),
                    () -> assertThat(snapshot.toString())
                            .isEqualTo("Snapshot[revision=1, cancelled=no, closed=true]"));
        }
    }

    @Test
    @DisplayName("request cancellation is reason carrying and identity stable")
    void carriesRequestCancellation() {
        final CancellationSource source = CancellationSource.create();
        final QueryDef<String, String> identity = QueryDef.of("identity", (context, key) -> key);
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
             Snapshot snapshot = engine.snapshot(source.token())) {
            source.cancel();
            final QueryCancelledException expected = QueryCancelledException.of(CancelReason.REQUESTED);

            assertAll(
                    () -> assertThat(snapshot.isCancelled()).isTrue(),
                    () -> assertThat(snapshot.cancelReason()).isEqualTo(CancelReason.REQUESTED),
                    () -> assertThatThrownBy(snapshot.cancellation()::checkCancelled).isSameAs(expected),
                    () -> assertThatThrownBy(() -> snapshot.get(identity, "k")).isSameAs(expected),
                    () -> assertThat(snapshot.toString())
                            .isEqualTo("Snapshot[revision=1, cancelled=REQUESTED, closed=false]"));
        }
    }

    @Test
    @DisplayName("already-cancelled request is visible when its snapshot opens")
    void observesAlreadyCancelledRequest() {
        final CancellationSource source = CancellationSource.create();
        source.cancel();
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
             Snapshot snapshot = engine.snapshot(source.token())) {
            assertAll(
                    () -> assertThat(snapshot.cancelReason()).isEqualTo(CancelReason.REQUESTED),
                    () -> assertThat(engine.openSnapshots()).isEqualTo(1));
        }
    }

    @Test
    @DisplayName("first observed reason remains latched in both request and revision orders")
    void latchesFirstObservedReason() {
        final CancellationSource requestFirst = CancellationSource.create();
        final CancellationSource revisionFirst = CancellationSource.create();
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            try (Snapshot snapshot = engine.snapshot(requestFirst.token())) {
                requestFirst.cancel();
                assertThat(snapshot.cancelReason()).isEqualTo(CancelReason.REQUESTED);
                assertThat(engine.tryUpdate(writer -> { }, Duration.ZERO)).isFalse();
                assertThat(snapshot.cancelReason()).isEqualTo(CancelReason.REQUESTED);
            }
            try (Snapshot snapshot = engine.snapshot(revisionFirst.token())) {
                assertThat(engine.tryUpdate(writer -> { }, Duration.ZERO)).isFalse();
                assertThat(snapshot.cancelReason()).isEqualTo(CancelReason.NEW_REVISION);
                revisionFirst.cancel();
                assertThat(snapshot.cancelReason()).isEqualTo(CancelReason.NEW_REVISION);
            }
        }
    }

    @Test
    @DisplayName("direct input reads are untracked and return stored value or null")
    void readsInputsWithoutMemoization() {
        final InputDef<String, Integer> input = InputDef.of("number");
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            engine.update(writer -> writer.set(input, "present", 7));
            try (Snapshot snapshot = engine.snapshot()) {
                assertAll(
                        () -> assertThat(snapshot.inputOrNull(input, "present")).isEqualTo(7),
                        () -> assertThat(snapshot.inputOrNull(input, "absent")).isNull(),
                        () -> assertThat(engine.statistics().liveMemos()).isZero());
            }
            engine.update(writer -> writer.set(input, "present", 8));
            assertThat(engine.statistics().liveMemos()).isZero();
        }
    }

    @Test
    @DisplayName("root read arguments reject null and top-level arrays")
    @SuppressWarnings("NullArgumentForNonNullParameter") // Deliberately verifies public null rejection.
    void validatesRootArguments() {
        final QueryDef<Object, Object> query = QueryDef.of("query", (context, key) -> key);
        final InputDef<Object, Object> input = InputDef.of("input");
        final Accumulator<Object> accumulator = Accumulator.of("values");
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
             Snapshot snapshot = engine.snapshot()) {
            assertAll(
                    () -> assertThatNullPointerException()
                            .isThrownBy(() -> snapshot.get(null, "k")).withMessage("query"),
                    () -> assertThatNullPointerException()
                            .isThrownBy(() -> snapshot.get(query, null)).withMessage("key"),
                    () -> assertThatNullPointerException()
                            .isThrownBy(() -> snapshot.inputOrNull(null, "k")).withMessage("input"),
                    () -> assertThatNullPointerException()
                            .isThrownBy(() -> snapshot.inputOrNull(input, null)).withMessage("key"),
                    () -> assertThatNullPointerException()
                            .isThrownBy(() -> snapshot.accumulated(null, "k", accumulator)).withMessage("query"),
                    () -> assertThatNullPointerException()
                            .isThrownBy(() -> snapshot.accumulated(query, null, accumulator)).withMessage("key"),
                    () -> assertThatNullPointerException()
                            .isThrownBy(() -> snapshot.accumulated(query, "k", null)).withMessage("accumulator"),
                    () -> assertThatIllegalArgumentException()
                            .isThrownBy(() -> snapshot.get(query, new int[0]))
                            .withMessage("a query key must not be an array: int[]"),
                    () -> assertThatIllegalArgumentException()
                            .isThrownBy(() -> snapshot.inputOrNull(input, new int[0]))
                            .withMessage("an input key must not be an array: int[]"));
        }
    }
}
