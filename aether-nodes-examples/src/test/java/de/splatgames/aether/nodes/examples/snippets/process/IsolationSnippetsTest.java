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

package de.splatgames.aether.nodes.examples.snippets.process;

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.json.JsonNumber;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.process.isolation.limit.BudgetKind;
import de.splatgames.aether.nodes.process.isolation.limit.HardLimit;
import de.splatgames.aether.nodes.process.isolation.IsolationResult;
import de.splatgames.aether.nodes.process.isolation.worker.LaunchWrapper;
import de.splatgames.aether.nodes.process.isolation.task.TaskRegistry;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerFailure;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerSpec;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies compiled process-isolation examples without claiming process streams.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IsolationSnippetsTest {

    /**
     * Temporary managed-cache path.
     */
    @TempDir
    Path temporaryDirectory;

    @Test
    @DisplayName("word-count codecs round-trip their documented values")
    void wordCountCodecsRoundTrip() {
        final IsolationSnippets.WordCount task = new IsolationSnippets.WordCount();
        assertAll(
                () -> assertEquals("words", task.inputCodec().decode(new JsonString("words"))),
                () -> assertEquals(new JsonString("words"), task.inputCodec().encode("words")),
                () -> assertEquals(5, task.outputCodec().decode(JsonNumber.of(5))),
                () -> assertEquals(JsonNumber.of(5), task.outputCodec().encode(5)));
    }

    @Test
    @DisplayName("registry and custom worker examples retain their documented shape")
    void registryUsesStableKeyAndCustomWorkerConstructs() {
        final TaskRegistry registry = IsolationSnippets.registry();
        assertAll(
                () -> assertEquals(List.of("wordCount"), registry.keys()),
                () -> assertTrue(registry.contains("wordCount")),
                () -> assertNotNull(new IsolationSnippets.EchoWorker()));
    }

    @Test
    @DisplayName("fresh-worker isolation example returns the completed value")
    void isolationRunReturnsCompletedValue() {
        assertEquals(10, IsolationSnippets.isolationRun());
    }

    @Test
    @DisplayName("warm worker-pool example returns the completed value")
    void workerPoolReturnsCompletedValue() throws Exception {
        assertEquals(10, IsolationSnippets.workerPool());
    }

    @Test
    @DisplayName("AOT cache and recycle policy examples retain their documented values")
    void poolConfigurationExamplesHaveExpectedShape() {
        final WorkerSpec spec = IsolationSnippets.aotCacheSpec(this.temporaryDirectory);
        assertAll(
                () -> assertTrue(spec.aotCache().isManaged()),
                () -> assertEquals(
                        this.temporaryDirectory.toAbsolutePath().normalize(),
                        spec.aotCache().directory()),
                () -> assertEquals(
                        "RecyclePolicy[tasks=500, age=PT10M, heap=0.7]",
                        IsolationSnippets.recyclePolicy().toString()));
    }

    @Test
    @DisplayName("result switch example reaches all six frozen outcome branches")
    void resultSwitchCoversEveryOutcome() {
        final DiagnosticList diagnostics = DiagnosticList.empty();
        assertAll(
                () -> assertEquals("completed 7", IsolationSnippets.isolationResultSwitch(
                        new IsolationResult.Completed<>(7, diagnostics))),
                () -> assertEquals("guest failure", IsolationSnippets.isolationResultSwitch(
                        new IsolationResult.GuestFailure<>(diagnostics))),
                () -> assertEquals("budget OUTPUT", IsolationSnippets.isolationResultSwitch(
                        new IsolationResult.BudgetExceeded<>(BudgetKind.OUTPUT, diagnostics))),
                () -> assertEquals("limit HEAP", IsolationSnippets.isolationResultSwitch(
                        new IsolationResult.LimitExceeded<>(HardLimit.HEAP, "limit"))),
                () -> assertEquals("cancelled", IsolationSnippets.isolationResultSwitch(
                        new IsolationResult.Cancelled<>())),
                () -> assertEquals("worker EXITED", IsolationSnippets.isolationResultSwitch(
                        new IsolationResult.WorkerFailed<>(WorkerFailure.EXITED, "exit", ""))));
    }

    @Test
    @DisplayName("worker specification and wrapper examples produce bounded deterministic descriptions")
    void configurationExamplesHaveExpectedShape() {
        final WorkerSpec spec = IsolationSnippets.workerSpec();
        final LaunchWrapper wrapper = IsolationSnippets.launchWrapper();
        final List<String> wrapped = wrapper.wrap(List.of("java", "@worker.args"));
        assertAll(
                () -> assertTrue(spec.command().contains("-Xmx536870912")),
                () -> assertTrue(spec.command().contains("-XX:+UseSerialGC")),
                () -> assertTrue(spec.toString().contains("heap=536870912")),
                () -> assertEquals("LaunchWrapper[bwrap + 6 arguments]", wrapper.toString()),
                () -> assertEquals(List.of(
                                "--ro-bind", "/", "/", "--unshare-net", "--die-with-parent", "--",
                                "java", "@worker.args"),
                        wrapped.subList(1, wrapped.size())));
    }

    @Test
    @DisplayName("raw worker-connection example starts a worker JVM and completes an echo request")
    void workerConnectionCompletesEcho() throws Exception {
        assertEquals(JsonObject.empty(), IsolationSnippets.workerConnection());
    }
}
