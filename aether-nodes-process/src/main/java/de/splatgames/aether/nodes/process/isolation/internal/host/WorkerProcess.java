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

import de.splatgames.aether.nodes.json.rpc.transport.MessageTransport;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.time.Duration;

/**
 * Abstracts a launched worker process so supervision can be tested without an operating-system process.
 *
 * <p>The endpoint takes ownership of {@link #transport()}. Exit, kill, stderr-drain, and cleanup operations are
 * bounded; kill and release are idempotent. Implementations retain crash reports instead of deleting their containing
 * directory.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public interface WorkerProcess {

    /**
     * Returns the message transport connected to worker stdout and stdin.
     *
     * @return owned transport, requested once by the supervisor
     */
    @NotNull
    MessageTransport transport();

    /**
     * Returns the launched process identifier.
     *
     * @return operating-system pid or deterministic fake pid
     */
    long pid();

    /**
     * Reports current process liveness.
     *
     * @return {@code true} while the process is alive
     */
    boolean isAlive();

    /**
     * Waits at most the supplied duration for process exit.
     *
     * @param wait non-negative bounded wait
     * @return {@code true} when exit was observed; interruption returns {@code false} and preserves interrupt status
     * @throws NullPointerException if {@code wait} is {@code null}
     * @throws IllegalArgumentException if {@code wait} is negative or overflows nanoseconds
     */
    boolean awaitExit(@NotNull final Duration wait);

    /**
     * Selects how long graceful teardown waits for process exit.
     *
     * <p>The default preserves the caller's requested wait. A process that performs bounded work while exiting may ask
     * for a longer wait.
     *
     * @param requested caller-requested graceful exit wait
     * @return effective graceful exit wait
     * @throws NullPointerException if {@code requested} is {@code null}
     */
    @NotNull
    default Duration exitGrace(@NotNull final Duration requested) {
        return java.util.Objects.requireNonNull(requested, "requested");
    }

    /**
     * Returns the settled process exit code.
     *
     * @return operating-system exit code
     * @throws IllegalStateException while the process is alive
     */
    int exitCode();

    /**
     * Finds the first bounded fatal-error report in the private worker directory.
     *
     * @return report path, or {@code null} when none exists
     */
    @Nullable
    Path crashReport();

    /**
     * Terminates the worker process tree and waits for forcible termination.
     *
     * @param wait non-negative forcible-termination wait
     * @return number of observed processes left alive
     * @throws NullPointerException if {@code wait} is {@code null}
     * @throws IllegalArgumentException if {@code wait} is negative or overflows nanoseconds
     */
    int kill(@NotNull final Duration wait);

    /**
     * Waits for bounded stderr drain and returns a decoded tail snapshot.
     *
     * @param drainWait non-negative pump-drain wait
     * @return decoded bounded tail, possibly empty
     * @throws NullPointerException if {@code drainWait} is {@code null}
     * @throws IllegalArgumentException if {@code drainWait} is negative or overflows nanoseconds
     */
    @NotNull
    String stderrTail(@NotNull final Duration drainWait);

    /**
     * Releases transport capture and private-directory resources idempotently.
     *
     * <p>A directory containing a crash report is retained for diagnosis.
     */
    void release();
}
