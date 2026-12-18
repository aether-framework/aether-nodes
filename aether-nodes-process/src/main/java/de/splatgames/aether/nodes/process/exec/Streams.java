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

package de.splatgames.aether.nodes.process.exec;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Selects how standard output and standard error are drained and retained.
 *
 * <p>{@link Capture} starts two bounded-memory pumps. {@link ToFiles} uses direct JDK redirects without pump threads
 * and
 * reads bounded head-and-tail snapshots after the process settles. Separate files are required because streams are
 * never
 * merged. Implementations are immutable and thread-safe. The permitted set is complete and will not grow.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Exec#start(Command, ExecLimits, Streams)
 */
public sealed interface Streams permits Streams.Capture, Streams.ToFiles {

    /**
     * Shared capture policy marker.
     */
    @NotNull
    Capture CAPTURE = new Capture();

    /**
     * Returns the shared bounded-memory capture selection.
     *
     * @return the shared capture marker
     */
    @NotNull
    @Contract(pure = true)
    static Streams capture() {
        return CAPTURE;
    }

    /**
     * Selects separate files for stdout and stderr.
     *
     * <p>The JDK creates or truncates both files at start. Parent directories must already exist and both paths must
     * belong to the default file system, or execution settles as {@link ExecOutcome.FailedToStart} with {@link
     * StartFailure#IO_ERROR}.
     *
     * @param stdout standard-output destination
     * @param stderr standard-error destination
     * @return a new immutable redirect selection
     * @throws NullPointerException if a path is {@code null}
     * @throws IllegalArgumentException if both paths normalize to the same absolute path
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    static Streams toFiles(@NotNull final Path stdout, @NotNull final Path stderr) {
        return new ToFiles(stdout, stderr);
    }

    /**
     * Selects bounded in-memory head-and-tail capture for both streams.
     *
     * <p>The value carries no state and is immutable and thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Capture() implements Streams {
    }

    /**
     * Selects separate direct file redirects for stdout and stderr.
     *
     * <p>Values are immutable and thread-safe. File contents remain caller-owned after execution.
     *
     * @param stdout standard-output destination
     * @param stderr standard-error destination
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record ToFiles(@NotNull Path stdout, @NotNull Path stderr) implements Streams {

        /**
         * Rejects absent or aliased destinations.
         *
         * @throws NullPointerException if a path is {@code null}
         * @throws IllegalArgumentException if both paths normalize to the same absolute path
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ToFiles {
            Objects.requireNonNull(stdout, "stdout");
            Objects.requireNonNull(stderr, "stderr");
            if (stdout.toAbsolutePath().normalize().equals(stderr.toAbsolutePath().normalize())) {
                throw new IllegalArgumentException("stdout and stderr must name different files");
            }
        }
    }
}
