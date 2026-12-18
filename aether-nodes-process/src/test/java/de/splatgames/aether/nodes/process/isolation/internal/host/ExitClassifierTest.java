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

import de.splatgames.aether.nodes.process.internal.OsFamily;
import de.splatgames.aether.nodes.process.isolation.limit.HardLimit;
import de.splatgames.aether.nodes.process.isolation.limit.IsolationLimits;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerFailure;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deterministic exit-classification precedence and details.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExitClassifierTest {

    /**
     * ExitOnOutOfMemoryError prefix used in literal fixtures.
     */
    private static final String OOM = "Terminating due to java.lang.OutOfMemoryError: ";

    @Test
    @DisplayName("recognized heap exhaustion messages produce the heap hard limit")
    void classifiesHeapExhaustion() {
        assertAll(
                () -> assertLimit(classify(3, OOM + "Java heap space", true), HardLimit.HEAP,
                        "the worker exceeded its heap limit of 268435456 bytes (Java heap space)"),
                () -> assertLimit(classify(3, OOM + "GC overhead limit exceeded", true), HardLimit.HEAP,
                        "the worker exceeded its heap limit of 268435456 bytes (GC overhead limit exceeded)"),
                () -> assertLimit(classify(3, OOM + "Requested array size exceeds VM limit", true), HardLimit.HEAP,
                        "the worker exceeded its heap limit of 268435456 bytes "
                                + "(Requested array size exceeds VM limit)"));
    }

    @Test
    @DisplayName("recognized metaspace messages produce the metaspace hard limit")
    void classifiesMetaspaceExhaustion() {
        assertAll(
                () -> assertLimit(classify(3, OOM + "Metaspace", true), HardLimit.METASPACE,
                        "the worker exceeded its metaspace limit of 67108864 bytes (Metaspace)"),
                () -> assertLimit(classify(3, OOM + "Compressed class space", true), HardLimit.METASPACE,
                        "the worker exceeded its metaspace limit of 67108864 bytes (Compressed class space)"));
    }

    @Test
    @DisplayName("unrecognized OutOfMemoryError termination is a JVM crash")
    void classifiesOtherOutOfMemoryFailureAsCrash() {
        final String reason = "unable to create native thread: possibly out of memory or process/resource limits "
                + "reached";
        final Ending ending = classify(3, OOM + reason, true);
        assertWorker(ending, WorkerFailure.CRASHED,
                "the worker JVM terminated after OutOfMemoryError: " + reason);
    }

    @Test
    @DisplayName("OOM rules require exit code three and the final matching line wins")
    void requiresExitThreeAndUsesLastLine() {
        final Ending ordinary = classify(1, OOM + "Java heap space", true);
        final Ending last = classify(3, OOM + "Java heap space\n" + OOM + "Metaspace", true);
        assertAll(
                () -> assertWorker(ordinary, WorkerFailure.EXITED, "the worker exited with code 1"),
                () -> assertLimit(last, HardLimit.METASPACE,
                        "the worker exceeded its metaspace limit of 67108864 bytes (Metaspace)"));
    }

    @Test
    @DisplayName("crash evidence wins before pre-ready and ordinary exit rules")
    void classifiesCrashEvidence() {
        final Path report = Path.of("/worker/hs_err_pid42.log");
        assertAll(
                () -> assertWorker(ExitClassifier.classify(
                                1, "", report, false, IsolationLimits.defaults(), OsFamily.LINUX),
                        WorkerFailure.CRASHED,
                        "the worker JVM crashed (exit code 1); crash report: /worker/hs_err_pid42.log"),
                () -> assertWorker(classify(134, "", true), WorkerFailure.CRASHED,
                        "the worker JVM crashed (exit code 134)"),
                () -> assertWorker(classify(1,
                                "# A fatal error has been detected by the Java Runtime Environment", true),
                        WorkerFailure.CRASHED,
                        "the worker JVM crashed (exit code 1)"));
    }

    @Test
    @DisplayName("an ordinary exit before ready is a startup timeout")
    void classifiesPreReadyExit() {
        final Ending ordinary = classify(1, "Error: Could not find or load main class X", false);
        final Ending oom = classify(3, OOM + "Java heap space", false);
        assertAll(
                () -> assertWorker(ordinary, WorkerFailure.START_TIMEOUT,
                        "the worker exited with code 1 before it was ready"),
                () -> assertLimit(oom, HardLimit.HEAP,
                        "the worker exceeded its heap limit of 268435456 bytes (Java heap space)"));
    }

    @Test
    @DisplayName("signal-style exit codes are external kills only on non-Windows hosts")
    void classifiesExternalSignals() {
        final Ending killed = classify(137, "", true);
        final Ending terminated = classify(143, "", true);
        final Ending windows = ExitClassifier.classify(
                137, "", null, true, IsolationLimits.defaults(), OsFamily.WINDOWS);
        assertAll(
                () -> assertWorker(killed, WorkerFailure.KILLED_EXTERNALLY,
                        "the worker was terminated by signal 9 (exit code 137)"),
                () -> assertWorker(terminated, WorkerFailure.KILLED_EXTERNALLY,
                        "the worker was terminated by signal 15 (exit code 143)"),
                () -> assertWorker(windows, WorkerFailure.EXITED, "the worker exited with code 137"));
    }

    @Test
    @DisplayName("other ready-worker exits retain their exact exit code")
    void classifiesOrdinaryExit() {
        assertAll(
                () -> assertWorker(classify(0, "", true), WorkerFailure.EXITED,
                        "the worker exited with code 0"),
                () -> assertWorker(classify(3, "", true), WorkerFailure.EXITED,
                        "the worker exited with code 3"));
    }

    /**
     * Classifies against default limits and Linux rules.
     *
     * @param code exit code
     * @param tail stderr tail
     * @param ready readiness state
     * @return classified ending
     */
    @NotNull
    private static Ending classify(final int code, @NotNull final String tail, final boolean ready) {
        return ExitClassifier.classify(code, tail, null, ready, IsolationLimits.defaults(), OsFamily.LINUX);
    }

    /**
     * Asserts one hard-limit ending.
     *
     * @param ending ending under test
     * @param limit expected limit
     * @param detail expected detail
     */
    private static void assertLimit(@NotNull final Ending ending,
            @NotNull final HardLimit limit,
            @NotNull final String detail) {
        assertAll(
                () -> assertThat(ending.kind()).isSameAs(Ending.Kind.LIMIT),
                () -> assertThat(ending.limit()).isSameAs(limit),
                () -> assertThat(ending.failure()).isNull(),
                () -> assertThat(ending.detail()).isEqualTo(detail));
    }

    /**
     * Asserts one worker-failure ending.
     *
     * @param ending ending under test
     * @param failure expected failure
     * @param detail expected detail
     */
    private static void assertWorker(@NotNull final Ending ending,
            @NotNull final WorkerFailure failure,
            @NotNull final String detail) {
        assertAll(
                () -> assertThat(ending.kind()).isSameAs(Ending.Kind.WORKER),
                () -> assertThat(ending.failure()).isSameAs(failure),
                () -> assertThat(ending.limit()).isNull(),
                () -> assertThat(ending.detail()).isEqualTo(detail));
    }
}
