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

package de.splatgames.aether.nodes.pipeline;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies cancellation before phases, between phases and from inside a phase.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PipelineCancellationTest {

    @Test
    @DisplayName("pre-cancelled runs name the first unstarted phase and still bracket the pipeline")
    void cancelsBeforeFirstPhase() {
        final List<String> events = new ArrayList<>();
        final PipelineListener listener = new PipelineListener() {
            /**
             * Records run entry.
             *
             * @param phases the phase names
             */
            @Override
            public void beforePipeline(@NotNull final List<String> phases) {
                events.add("beforePipeline");
            }

            /**
             * Records phase entry.
             *
             * @param phase the phase name
             */
            @Override
            public void beforePhase(@NotNull final String phase) {
                events.add("beforePhase");
            }

            /**
             * Records run exit.
             *
             * @param result the final result
             */
            @Override
            public void afterPipeline(@NotNull final PipelineResult<?> result) {
                events.add("afterPipeline");
            }
        };
        try (CancellationSource source = CancellationSource.create()) {
            source.cancel();
            final PipelineResult<String> result = Pipeline
                    .<String, String>start("first", (context, input) -> input)
                    .run("value", RunOptions.defaults()
                            .withCancellation(source.token())
                            .withListener(listener));

            assertAll(
                    () -> assertThat(result.status()).isSameAs(PipelineStatus.CANCELLED),
                    () -> assertThat(result.stoppedAt()).isEqualTo("first"),
                    () -> assertThat(result.failure()).isSameAs(CancelledException.shared()),
                    () -> assertThat(result.timings()).isEmpty(),
                    () -> assertThat(events).containsExactly("beforePipeline", "afterPipeline"));
        }
    }

    @Test
    @DisplayName("cancellation requested by a completed phase stops before the next phase")
    void cancelsBetweenPhases() {
        final List<String> events = new ArrayList<>();
        final PipelineListener listener = failedPhaseRecorder(events);
        try (CancellationSource source = CancellationSource.create()) {
            final Pipeline<String, String> pipeline = Pipeline
                    .<String, String>start("cancel", (context, input) -> {
                        assertThat(context.cancellation()).isSameAs(source.token());
                        source.cancel();
                        return input + "!";
                    })
                    .then("skipped", (context, input) -> input + "?");

            final PipelineResult<String> result = pipeline.run(
                    "value", RunOptions.defaults().withCancellation(source.token()).withListener(listener));

            assertAll(
                    () -> assertThat(result.status()).isSameAs(PipelineStatus.CANCELLED),
                    () -> assertThat(result.stoppedAt()).isEqualTo("skipped"),
                    () -> assertThat(result.timings()).extracting(PhaseTiming::phase).containsExactly("cancel"),
                    () -> assertThat(events).doesNotContain("failed"));
        }
    }

    @Test
    @DisplayName("a cancellation thrown inside a phase records its timing and failed hook")
    void phaseThrownCancellationStopsCurrentPhase() {
        final List<String> events = new ArrayList<>();
        final PipelineListener listener = failedPhaseRecorder(events);
        final CancelledException expected = CancelledException.shared();
        final PipelineResult<String> result = Pipeline
                .<String, String>start("cancel", (context, input) -> {
                    throw expected;
                })
                .run("value", RunOptions.defaults().withListener(listener));

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.CANCELLED),
                () -> assertThat(result.stoppedAt()).isEqualTo("cancel"),
                () -> assertThat(result.failure()).isSameAs(expected),
                () -> assertThat(result.timings()).extracting(PhaseTiming::phase).containsExactly("cancel"),
                () -> assertThat(events).containsExactly("failed:cancel"),
                () -> assertThat(assertThrows(CancelledException.class, result::outputOrThrow)).isSameAs(expected));
    }

    @Test
    @DisplayName("the exact configured token is visible to the phase")
    void exposesConfiguredToken() {
        final Cancellation token = () -> false;
        final AtomicReference<Cancellation> seen = new AtomicReference<>();
        final PipelineResult<String> result = Pipeline
                .<String, String>start("observe", (context, input) -> {
                    seen.set(context.cancellation());
                    return input;
                })
                .run("value", RunOptions.defaults().withCancellation(token));

        assertAll(
                () -> assertThat(result.status()).isSameAs(PipelineStatus.COMPLETED),
                () -> assertThat(seen.get()).isSameAs(token));
    }

    /**
     * Creates a listener recording only abruptly ended phases.
     *
     * @param events the shared event list
     * @return a new listener
     */
    @NotNull
    private static PipelineListener failedPhaseRecorder(@NotNull final List<String> events) {
        return new PipelineListener() {
            /**
             * Records abrupt phase exit.
             *
             * @param phase the phase name
             * @param failure the phase failure
             */
            @Override
            public void afterPhaseFailed(@NotNull final String phase, @NotNull final Throwable failure) {
                events.add("failed:" + phase);
            }
        };
    }
}
