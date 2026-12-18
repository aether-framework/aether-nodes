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

package de.splatgames.aether.nodes.process.isolation;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.process.isolation.internal.worker.HostTasks;
import de.splatgames.aether.nodes.process.isolation.internal.worker.Tasks;
import de.splatgames.aether.nodes.process.isolation.limit.HardLimit;
import de.splatgames.aether.nodes.process.isolation.limit.IsolationLimits;
import de.splatgames.aether.nodes.process.isolation.task.IsolatedTask;
import de.splatgames.aether.nodes.process.isolation.task.TaskContext;
import de.splatgames.aether.nodes.process.isolation.task.TaskOptions;
import de.splatgames.aether.nodes.process.isolation.worker.ClassPath;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerFailure;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerMain;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerSpec;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies facade validation and pre-launch outcomes without spawning worker processes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IsolationTest {

    /**
     * Temporary Java home with no launcher.
     */
    @TempDir
    Path temporaryDirectory;

    @Test
    @DisplayName("pre-cancelled isolation returns cancellation without spawning a worker JVM")
    void returnsPreCancelled() {
        final long children = ProcessHandle.current().children().count();
        try (CancellationSource source = CancellationSource.create()) {
            source.cancel();
            final IsolationResult<JsonValue> result = Isolation.run(
                    Tasks.FixtureTask.class,
                    JsonObject.builder().put("op", "echo").put("value", "x").build(),
                    IsolationLimits.defaults(),
                    TaskOptions.defaults(),
                    SourceMap.create(),
                    source.token());
            assertThat(result).isInstanceOf(IsolationResult.Cancelled.class);
        }
        assertThat(ProcessHandle.current().children().count()).isEqualTo(children);
    }

    @Test
    @DisplayName("an empty worker class path reports the missing worker main without spawning")
    void rejectsMissingWorkerMain() {
        final long children = ProcessHandle.current().children().count();
        final WorkerSpec spec = WorkerSpec.java().classPath(ClassPath.of(List.of())).build();
        final IsolationResult<String> result = Isolation.run(
                spec,
                "fixture",
                JsonCodecs.STRING,
                JsonCodecs.STRING,
                "x",
                TaskOptions.defaults(),
                SourceMap.create(),
                Cancellation.none());
        assertThat(result).isEqualTo(new IsolationResult.WorkerFailed<>(
                WorkerFailure.CLASS_NOT_FOUND,
                WorkerMain.class.getName(),
                ""));
        assertThat(ProcessHandle.current().children().count()).isEqualTo(children);
    }

    @Test
    @DisplayName("an oversized run request hits the frame limit without spawning")
    void rejectsOversizedRunRequest() {
        final long children = ProcessHandle.current().children().count();
        final IsolationLimits limits = IsolationLimits.defaults().withMaxFrameBytes(1_024);
        final WorkerSpec spec = WorkerSpec.java()
                .classPath(ClassPath.current())
                .limits(limits)
                .build();
        final IsolationResult<String> result = Isolation.run(
                spec,
                "fixture",
                JsonCodecs.STRING,
                JsonCodecs.STRING,
                "x".repeat(2_000),
                TaskOptions.defaults(),
                SourceMap.create(),
                Cancellation.none());
        assertThat(result).isInstanceOfSatisfying(IsolationResult.LimitExceeded.class, exceeded -> {
            assertThat(exceeded.limit()).isSameAs(HardLimit.FRAME_SIZE);
            assertThat(exceeded.detail()).startsWith("the run request needs ")
                    .endsWith("bytes; the frame limit is 1024 bytes");
        });
        assertThat(ProcessHandle.current().children().count()).isEqualTo(children);
    }

    @Test
    @DisplayName("a run request beyond the worker JSON nesting limit is rejected before launch")
    void rejectsOverdeepRunRequest() {
        final long children = ProcessHandle.current().children().count();
        final WorkerSpec spec = WorkerSpec.java().classPath(ClassPath.current()).build();
        final IsolationResult<JsonValue> result = Isolation.run(
                spec,
                HostTasks.EchoTask.class.getName(),
                JsonCodecs.RAW,
                JsonCodecs.RAW,
                nestedArray(600),
                TaskOptions.defaults(),
                SourceMap.create(),
                Cancellation.none());
        assertThat(result).isInstanceOfSatisfying(IsolationResult.LimitExceeded.class, exceeded -> {
            assertThat(exceeded.limit()).isSameAs(HardLimit.FRAME_SIZE);
            assertThat(exceeded.detail()).isEqualTo("the run request exceeds the worker JSON nesting limit of 512");
        });
        assertThat(ProcessHandle.current().children().count()).isEqualTo(children);
    }

    @Test
    @DisplayName("a Java home without bin java reports launch failure after preflight")
    void reportsLaunchFailure() {
        final WorkerSpec spec = WorkerSpec.java()
                .classPath(ClassPath.current())
                .javaHome(this.temporaryDirectory)
                .build();
        final IsolationResult<String> result = Isolation.run(
                spec,
                "fixture",
                JsonCodecs.STRING,
                JsonCodecs.STRING,
                "x",
                TaskOptions.defaults(),
                SourceMap.create(),
                Cancellation.none());
        assertThat(result).isInstanceOfSatisfying(IsolationResult.WorkerFailed.class, failed -> {
            assertThat(failed.failure()).isSameAs(WorkerFailure.LAUNCH_FAILED);
            assertThat(failed.detail()).startsWith("java executable ").endsWith(" does not exist");
        });
    }

    @Test
    @DisplayName("an option source from another map is rejected before launch")
    void rejectsForeignSourceMap() {
        final SourceMap first = SourceMap.create();
        final SourceMap second = SourceMap.create();
        final SourceUnit unit = first.addRoot(SourceText.of("test", "x"));
        final WorkerSpec spec = WorkerSpec.java().classPath(ClassPath.current()).build();
        assertThatIllegalArgumentException().isThrownBy(() -> Isolation.run(
                spec,
                "fixture",
                JsonCodecs.STRING,
                JsonCodecs.STRING,
                "x",
                TaskOptions.defaults().withSource("main", unit),
                second,
                Cancellation.none()));
    }

    @Test
    @DisplayName("non-public task classes are rejected by host codec discovery")
    void rejectsUnusableTaskClass() {
        assertThatIllegalArgumentException().isThrownBy(() -> Isolation.run(
                        PrivateTask.class,
                        "x",
                        IsolationLimits.defaults(),
                        TaskOptions.defaults(),
                        SourceMap.create(),
                        Cancellation.none()))
                .withMessageStartingWith("task class ")
                .withMessageContaining("cannot be used in the host");
    }

    @Test
    @DisplayName("an empty explicit task key is rejected")
    void rejectsEmptyTaskKey() {
        final WorkerSpec spec = WorkerSpec.java().classPath(ClassPath.current()).build();
        assertThatIllegalArgumentException().isThrownBy(() -> Isolation.run(
                spec,
                "",
                JsonCodecs.STRING,
                JsonCodecs.STRING,
                "x",
                TaskOptions.defaults(),
                SourceMap.create(),
                Cancellation.none()));
    }

    @Test
    @DisplayName("public overloads reject null reference arguments")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNulls() {
        final WorkerSpec spec = WorkerSpec.java().classPath(ClassPath.current()).build();
        assertAll(List.of(
                () -> assertThatNullPointerException().isThrownBy(
                        () -> Isolation.run((Class<PrivateTask>) null, "x")),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> Isolation.run(PrivateTask.class, null)),
                () -> assertThatNullPointerException().isThrownBy(() -> Isolation.run(
                        spec, null, JsonCodecs.STRING, JsonCodecs.STRING, "x",
                        TaskOptions.defaults(), SourceMap.create(), Cancellation.none())),
                () -> assertThatNullPointerException().isThrownBy(() -> Isolation.run(
                        spec, "x", null, JsonCodecs.STRING, "x",
                        TaskOptions.defaults(), SourceMap.create(), Cancellation.none()))));
    }

    /**
     * Builds a JSON value whose container nesting is too deep for one worker request envelope.
     *
     * @param depth number of nested arrays
     * @return nested-array value terminating in JSON null
     */
    @NotNull
    private static JsonValue nestedArray(final int depth) {
        return depth == 0 ? JsonNull.INSTANCE : JsonArray.of(List.of(nestedArray(depth - 1)));
    }

    /**
     * Deliberately non-public task used to verify host reflective validation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class PrivateTask implements IsolatedTask<String, String> {

        /**
         * Creates the deliberately inaccessible fixture.
         */
        private PrivateTask() {
        }

        /**
         * Returns the string input codec.
         *
         * @return string codec
         */
        @NotNull
        @Override
        public JsonCodec<String> inputCodec() {
            return JsonCodecs.STRING;
        }

        /**
         * Returns the string output codec.
         *
         * @return string codec
         */
        @NotNull
        @Override
        public JsonCodec<String> outputCodec() {
            return JsonCodecs.STRING;
        }

        /**
         * Returns the input unchanged.
         *
         * @param input input string
         * @param context task context
         * @return input string
         */
        @NotNull
        @Override
        public String run(@NotNull final String input, @NotNull final TaskContext context) {
            return input;
        }
    }
}
