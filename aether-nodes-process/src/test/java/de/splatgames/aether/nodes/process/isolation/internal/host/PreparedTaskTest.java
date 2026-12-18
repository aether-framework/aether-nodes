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

package de.splatgames.aether.nodes.process.isolation.internal.host;

import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonNumber;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.process.isolation.IsolationResult;
import de.splatgames.aether.nodes.process.isolation.internal.worker.HostTasks;
import de.splatgames.aether.nodes.process.isolation.limit.HardLimit;
import de.splatgames.aether.nodes.process.isolation.limit.IsolationBudget;
import de.splatgames.aether.nodes.process.isolation.limit.IsolationLimits;
import de.splatgames.aether.nodes.process.isolation.task.TaskOptions;
import de.splatgames.aether.nodes.process.isolation.worker.ClassPath;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerSpec;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies shared task preparation, exact configuration text, source ownership, and preflight results.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PreparedTaskTest {

    @Test
    @DisplayName("defaults select worker deadline and budget while preserving decimal configuration text")
    void resolvesDefaultsAndExactConfigText() {
        final IsolationLimits limits = IsolationLimits.defaults()
                .withWallTime(Duration.ofSeconds(7))
                .withBudget(new IsolationBudget(11, 12, 13, 14));
        final WorkerSpec spec = WorkerSpec.java().classPath(ClassPath.current()).limits(limits).build();
        final TaskOptions options = TaskOptions.defaults().withConfig(
                JsonObject.builder().put("n", JsonNumber.parse("1.0")).build());

        final PreparedTask<String> prepared = PreparedTask.prepare(
                spec, "fixture", JsonCodecs.STRING, JsonCodecs.STRING, "x", options);

        assertAll(
                () -> assertThat(prepared.taskKey()).isEqualTo("fixture"),
                () -> assertThat(prepared.config()).isSameAs(options.config()),
                () -> assertThat(prepared.configText()).isEqualTo("{\"n\":1.0}"),
                () -> assertThat(prepared.deadline()).isEqualTo(Duration.ofSeconds(7)),
                () -> assertThat(prepared.params().budget()).isEqualTo(new IsolationBudget(11, 12, 13, 14)),
                () -> assertThat(prepared.params().deadlineMillis()).isEqualTo(7_000L),
                () -> assertThat(prepared.outputCodec()).isSameAs(JsonCodecs.STRING),
                () -> assertThat(prepared.options()).isSameAs(options),
                () -> assertThat(prepared.preflightFailure()).isNull());
    }

    @Test
    @DisplayName("oversized encoded input becomes a frame-size result")
    void rejectsOversizedRunRequest() {
        final WorkerSpec spec = WorkerSpec.java()
                .classPath(ClassPath.current())
                .limits(IsolationLimits.defaults().withMaxFrameBytes(1_024))
                .build();

        final PreparedTask<String> prepared = PreparedTask.prepare(
                spec,
                "fixture",
                JsonCodecs.STRING,
                JsonCodecs.STRING,
                "x".repeat(2_000),
                TaskOptions.defaults());

        assertThat(prepared.preflightFailure()).isInstanceOfSatisfying(
                IsolationResult.LimitExceeded.class,
                failure -> assertAll(
                        () -> assertThat(failure.limit()).isSameAs(HardLimit.FRAME_SIZE),
                        () -> assertThat(failure.detail()).startsWith("the run request needs ")
                                .endsWith("bytes; the frame limit is 1024 bytes")));
    }

    @Test
    @DisplayName("overdeep encoded input has the exact worker parser rejection")
    void rejectsOverdeepRunRequest() {
        final WorkerSpec spec = WorkerSpec.java().classPath(ClassPath.current()).build();

        final PreparedTask<JsonValue> prepared = PreparedTask.prepare(
                spec,
                "fixture",
                JsonCodecs.RAW,
                JsonCodecs.RAW,
                nestedArray(600),
                TaskOptions.defaults());

        assertThat(prepared.preflightFailure()).isEqualTo(new IsolationResult.LimitExceeded<>(
                HardLimit.FRAME_SIZE,
                "the run request exceeds the worker JSON nesting limit of 512"));
    }

    @Test
    @DisplayName("foreign selected sources retain the established validation message")
    void rejectsForeignSourceMap() {
        final SourceMap first = SourceMap.create();
        final SourceMap second = SourceMap.create();
        final SourceUnit unit = first.addRoot(SourceText.of("test", "x"));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> PreparedTask.validateSources(
                        TaskOptions.defaults().withSource("main", unit).sources(), second))
                .withMessage("source main does not belong to the supplied source map");
    }

    @Test
    @DisplayName("host codec discovery retains task usability validation")
    void discoversHostCodecs() {
        final PreparedTask.HostCodecs<String, String> codecs =
                PreparedTask.hostCodecs(HostTasks.EchoTask.class);

        assertAll(
                () -> assertThat(codecs.input()).isSameAs(JsonCodecs.STRING),
                () -> assertThat(codecs.output()).isSameAs(JsonCodecs.STRING));
    }

    /**
     * Builds a deeply nested JSON value iteratively.
     *
     * @param depth number of enclosing arrays
     * @return nested arrays terminating in JSON null
     */
    @NotNull
    private static JsonValue nestedArray(final int depth) {
        JsonValue value = JsonNull.INSTANCE;
        for (int index = 0; index < depth; index++) {
            value = JsonArray.of(List.of(value));
        }
        return value;
    }
}
