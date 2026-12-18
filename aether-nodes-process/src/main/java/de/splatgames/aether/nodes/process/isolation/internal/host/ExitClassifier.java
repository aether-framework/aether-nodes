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
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Classifies a worker exit from its code, fully drained stderr tail, crash report, and readiness state.
 *
 * <p>Heap and metaspace evidence wins before crash and pre-ready rules. Fatal-error evidence wins before readiness and
 * signal-style exit codes. The classifier is pure and is invoked only when the host did not already kill the worker.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExitClassifier {

    /**
     * Prefix written by {@code ExitOnOutOfMemoryError}.
     */
    private static final String OOM_PREFIX = "Terminating due to java.lang.OutOfMemoryError: ";

    /**
     * Fatal-error banner text emitted by HotSpot.
     */
    private static final String FATAL_BANNER = "# A fatal error has been detected by the Java Runtime Environment";

    /**
     * Prevents construction of the static utility.
     */
    private ExitClassifier() {
    }

    /**
     * Applies the stable first-match exit-classification rules.
     *
     * @param exitCode settled child exit code
     * @param stderrTail decoded tail after bounded pump drain
     * @param crashReport fatal-error report path, or {@code null}
     * @param readySeen whether a valid ready notification was observed
     * @param limits configured hard limits
     * @param os running operating-system family
     * @return authoritative ending
     * @throws NullPointerException if {@code stderrTail}, {@code limits}, or {@code os} is {@code null}
     */
    @NotNull
    static Ending classify(final int exitCode,
            @NotNull final String stderrTail,
            @Nullable final Path crashReport,
            final boolean readySeen,
            @NotNull final IsolationLimits limits,
            @NotNull final OsFamily os) {
        Objects.requireNonNull(stderrTail, "stderrTail");
        Objects.requireNonNull(limits, "limits");
        Objects.requireNonNull(os, "os");
        final String oom = stderrTail.lines()
                .filter(line -> line.startsWith(OOM_PREFIX))
                .reduce((left, right) -> right)
                .map(line -> line.substring(OOM_PREFIX.length()))
                .orElse(null);
        if (exitCode == 3 && oom != null) {
            if (isHeap(oom)) {
                return limit(HardLimit.HEAP, "the worker exceeded its heap limit of " + limits.heapBytes()
                        + " bytes (" + oom + ')', stderrTail);
            }
            if (isMetaspace(oom)) {
                return limit(HardLimit.METASPACE, "the worker exceeded its metaspace limit of "
                        + limits.metaspaceBytes() + " bytes (" + oom + ')', stderrTail);
            }
            return worker(WorkerFailure.CRASHED,
                    "the worker JVM terminated after OutOfMemoryError: " + oom, stderrTail);
        }
        if (crashReport != null || exitCode == 134 || stderrTail.contains(FATAL_BANNER)) {
            final String report = crashReport == null ? "" : "; crash report: " + crashReport;
            return worker(WorkerFailure.CRASHED,
                    "the worker JVM crashed (exit code " + exitCode + ')' + report, stderrTail);
        }
        if (!readySeen) {
            return worker(WorkerFailure.START_TIMEOUT,
                    "the worker exited with code " + exitCode + " before it was ready", stderrTail);
        }
        if (!os.isWindows() && (exitCode == 137 || exitCode == 143)) {
            final int signal = exitCode == 137 ? 9 : 15;
            return worker(WorkerFailure.KILLED_EXTERNALLY,
                    "the worker was terminated by signal " + signal + " (exit code " + exitCode + ')', stderrTail);
        }
        return worker(WorkerFailure.EXITED, "the worker exited with code " + exitCode, stderrTail);
    }

    /**
     * Tests recognized heap-exhaustion messages.
     *
     * @param reason text after the OOM prefix
     * @return {@code true} for heap hard-limit evidence
     */
    private static boolean isHeap(@NotNull final String reason) {
        return reason.equals("Java heap space")
                || reason.equals("GC overhead limit exceeded")
                || reason.equals("Requested array size exceeds VM limit");
    }

    /**
     * Tests recognized metadata-space exhaustion messages.
     *
     * @param reason text after the OOM prefix
     * @return {@code true} for metaspace hard-limit evidence
     */
    private static boolean isMetaspace(@NotNull final String reason) {
        return reason.equals("Metaspace") || reason.equals("Compressed class space");
    }

    /**
     * Creates a hard-limit ending.
     *
     * @param limit hard-limit kind
     * @param detail deterministic detail
     * @param stderrTail captured tail
     * @return limit ending
     */
    @NotNull
    private static Ending limit(@NotNull final HardLimit limit,
            @NotNull final String detail,
            @NotNull final String stderrTail) {
        return new Ending(Ending.Kind.LIMIT, limit, null, detail, stderrTail);
    }

    /**
     * Creates a worker-failure ending.
     *
     * @param failure worker-failure kind
     * @param detail deterministic detail
     * @param stderrTail captured tail
     * @return worker ending
     */
    @NotNull
    private static Ending worker(@NotNull final WorkerFailure failure,
            @NotNull final String detail,
            @NotNull final String stderrTail) {
        return new Ending(Ending.Kind.WORKER, null, failure, detail, stderrTail);
    }
}
