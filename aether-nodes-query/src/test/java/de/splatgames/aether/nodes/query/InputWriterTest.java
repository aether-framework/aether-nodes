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

import de.splatgames.aether.nodes.pipeline.query.InputDef;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies buffered input validation, coalescing and durability defaults.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class InputWriterTest {

    @Test
    @DisplayName("writer expires when its update callback returns")
    void rejectsUseAfterCallback() {
        final AtomicReference<InputWriter> retained = new AtomicReference<>();
        final InputDef<String, Integer> input = InputDef.of("number");
        final InputDef<String, Integer> loaded = InputDef.<String, Integer>builder("loaded")
                .loader(key -> 1).build();
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            engine.update(retained::set);
            final InputWriter writer = retained.get();

            assertAll(
                    () -> assertThatIllegalStateException()
                            .isThrownBy(() -> writer.set(input, "k", 1))
                            .withMessage("this input writer belongs to an update that already finished"),
                    () -> assertThatIllegalStateException()
                            .isThrownBy(() -> writer.remove(input, "k"))
                            .withMessage("this input writer belongs to an update that already finished"),
                    () -> assertThatIllegalStateException()
                            .isThrownBy(() -> writer.reload(loaded, "k"))
                            .withMessage("this input writer belongs to an update that already finished"));
        }
    }

    @Test
    @DisplayName("writer validates arguments in declaration order")
    @SuppressWarnings("NullArgumentForNonNullParameter") // Deliberately verifies public null rejection.
    void validatesArguments() {
        final InputDef<String, Integer> input = InputDef.of("number");
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            assertAll(
                    () -> assertThatNullPointerException()
                            .isThrownBy(() -> engine.update(writer -> writer.set(null, "k", 1)))
                            .withMessage("input"),
                    () -> assertThatNullPointerException()
                            .isThrownBy(() -> engine.update(writer -> writer.set(input, null, 1)))
                            .withMessage("key"),
                    () -> assertThatNullPointerException()
                            .isThrownBy(() -> engine.update(writer -> writer.set(input, "k", null)))
                            .withMessage("value"),
                    () -> assertThatNullPointerException()
                            .isThrownBy(() -> engine.update(writer -> writer.set(input, "k", 1, null)))
                            .withMessage("durability"),
                    () -> assertThatNullPointerException()
                            .isThrownBy(() -> engine.update(writer -> writer.remove(null, "k")))
                            .withMessage("input"),
                    () -> assertThatNullPointerException()
                            .isThrownBy(() -> engine.update(writer -> writer.remove(input, null)))
                            .withMessage("key"),
                    () -> assertThatNullPointerException()
                            .isThrownBy(() -> engine.update(writer -> writer.reload(null, "k")))
                            .withMessage("input"),
                    () -> assertThatNullPointerException()
                            .isThrownBy(() -> engine.update(writer -> writer.reload(input, null)))
                            .withMessage("key"),
                    () -> assertThatIllegalArgumentException()
                            .isThrownBy(() -> engine.update(writer -> writer.reload(input, "k")))
                            .withMessage("input \"number\" has no loader"));
        }
    }

    @Test
    @DisplayName("writer rejects top-level array keys with batch wording")
    void rejectsArrayKeys() {
        final InputDef<Object, Integer> input = InputDef.of("number");
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            assertAll(
                    () -> assertThatIllegalArgumentException()
                            .isThrownBy(() -> engine.update(writer -> writer.set(input, new int[0], 1)))
                            .withMessage("an input key must not be an array: int[]"),
                    () -> assertThatIllegalArgumentException()
                            .isThrownBy(() -> engine.update(writer -> writer.remove(input, new String[0])))
                            .withMessage("an input key must not be an array: java.lang.String[]"),
                    () -> assertThatIllegalArgumentException()
                            .isThrownBy(() -> engine.update(writer -> writer.reload(input, new long[0])))
                            .withMessage("an input key must not be an array: long[]"));
        }
    }

    @Test
    @DisplayName("coalescing compares each final state with the pre-update state")
    void coalescesOperations() {
        final InputDef<String, Integer> input = InputDef.of("number");
        final List<Integer> changedCounts = new ArrayList<>();
        final IncrementalQueryListener listener = new IncrementalQueryListener() {
            /* Records the changed-pair count of each applying update. */
            @Override
            @SuppressWarnings("RequireJavadocPresent")
            public void revisionStarted(final long revision, final int changedInputs) {
                changedCounts.add(changedInputs);
            }
        };
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().listener(listener).build()) {
            engine.update(writer -> {
                writer.set(input, "a", 1);
                writer.remove(input, "a");
                writer.set(input, "a", 2);
                writer.set(input, "b", 1);
                writer.set(input, "b", 2);
            });
            engine.update(writer -> {
                writer.set(input, "a", 3);
                writer.set(input, "a", 2);
                writer.remove(input, "missing");
            });
            engine.update(writer -> {
                writer.remove(input, "a");
                writer.set(input, "a", 4);
                writer.set(input, "b", 2);
            });

            assertAll(
                    () -> assertThat(engine.revision()).isEqualTo(3L),
                    () -> assertThat(changedCounts).containsExactly(2, 1));
            try (Snapshot snapshot = engine.snapshot()) {
                assertAll(
                        () -> assertThat(snapshot.inputOrNull(input, "a")).isEqualTo(4),
                        () -> assertThat(snapshot.inputOrNull(input, "b")).isEqualTo(2));
            }
        }
    }

    @Test
    @DisplayName("throwing input equivalence leaves every value and the writer gate unchanged")
    void recoversFromThrowingInputEquivalence() {
        final InputDef<String, String> input = InputDef.<String, String>builder("text")
                .equivalence((previous, next) -> {
                    if (next.equals("boom")) {
                        throw new IllegalStateException("equivalence failed");
                    }
                    return previous.equals(next);
                }).build();
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            engine.update(writer -> {
                writer.set(input, "j", "old");
                writer.set(input, "k", "old");
            });

            assertThatIllegalStateException().isThrownBy(() -> engine.update(writer -> {
                writer.set(input, "j", "new");
                writer.set(input, "k", "boom");
            })).withMessage("equivalence failed");
            engine.update(writer -> writer.set(input, "after", "value"));

            assertAll(
                    () -> assertThat(engine.revision()).isEqualTo(3L),
                    () -> {
                        try (Snapshot snapshot = engine.snapshot()) {
                            assertAll(
                                    () -> assertThat(snapshot.inputOrNull(input, "j")).isEqualTo("old"),
                                    () -> assertThat(snapshot.inputOrNull(input, "k")).isEqualTo("old"),
                                    () -> assertThat(snapshot.inputOrNull(input, "after")).isEqualTo("value"));
                        }
                    });
        }
    }

    @Test
    @DisplayName("three-argument set records low durability")
    void appliesDurabilityDefault() {
        final InputDef<String, Integer> input = InputDef.of("number");
        final QueryDef<String, Integer> value = QueryDef.of("value", (context, key) -> context.input(input, key));
        try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
            engine.update(writer -> writer.set(input, "low", 1));
            engine.update(writer -> writer.set(input, "high", 2, Durability.HIGH));
            try (Snapshot snapshot = engine.snapshot()) {
                assertThat(snapshot.get(value, "low")).isEqualTo(1);
                assertThat(snapshot.get(value, "high")).isEqualTo(2);
            }

            assertAll(
                    () -> assertThat(engine.inspect(value, "low").durability()).isZero(),
                    () -> assertThat(engine.inspect(value, "high").durability()).isEqualTo(2));
        }
    }
}
