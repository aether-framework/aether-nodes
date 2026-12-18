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

package de.splatgames.aether.nodes.driver.watch;

import de.splatgames.aether.nodes.driver.watch.internal.PollingChangeSource;
import de.splatgames.aether.nodes.driver.watch.internal.WatchServiceChangeSource;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.nio.file.NotDirectoryException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

/**
 * Supplies non-recursive file-change hints for compiler-driver watch mode.
 *
 * <p>Registering a directory watches its direct entries. The driver registers every directory in each watched tree and
 * treats returned changes only as hints: it rescans and hashes file contents before rebuilding. Registering an already
 * registered directory is allowed and has no further effect.
 *
 * <h2>Custom sources</h2>
 * A custom source may delegate to another source or connect watch mode to an external notification system. Configure a
 * factory so every watch session receives a fresh source:
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=pollingWatch :
 * final WatchOptions polling = WatchOptions.defaults()
 *         .withChangeSource(() -> ChangeSource.polling(Duration.ofSeconds(1)));
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety and lifecycle</h2>
 * The driver calls {@link #register(Path)} and {@link #poll(Duration)} from one watch thread, never concurrently with
 * each other. {@link #close()} may be called from any thread, is idempotent, and promptly wakes a blocked poll. The
 * source belongs to the watch session and is closed by the driver.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see WatchOptions#withChangeSource(Factory)
 */
public interface ChangeSource extends AutoCloseable {

    /**
     * Registers one absolute normalized directory for direct-entry change hints.
     *
     * @param directory absolute normalized directory to register
     * @throws NullPointerException if {@code directory} is {@code null}
     * @throws NoSuchFileException if the directory does not exist
     * @throws NotDirectoryException if the path is not a directory
     * @throws IOException if the directory cannot be watched
     * @throws IllegalStateException if the source is closed
     */
    void register(@NotNull final Path directory) throws IOException;

    /**
     * Waits at most the requested duration and drains changes currently available in arrival order.
     *
     * <p>A zero duration checks without waiting. A timeout larger than {@link Long#MAX_VALUE} nanoseconds is treated as
     * that maximum rather than overflowing. Closing the source causes polling to return promptly with changes already
     * collected, or an empty list when none were collected.
     *
     * @param timeout maximum wait; must not be negative
     * @return changes available at return time, or an empty list when the timeout elapsed or the source was closed
     * @throws NullPointerException if {@code timeout} is {@code null}
     * @throws IllegalArgumentException if {@code timeout} is negative
     * @throws InterruptedException if interrupted while waiting
     */
    @Blocking
    @NotNull
    List<FileChange> poll(@NotNull final Duration timeout) throws InterruptedException;

    /**
     * Closes the source and wakes a blocked poll.
     *
     * <p>Repeated close calls have no further effect. Implementations do not throw while closing.
     */
    @Override
    void close();

    /**
     * Opens a source backed by the default file system's {@link java.nio.file.WatchService}.
     *
     * <p>No fallback is performed here. The compiler driver reports {@code AN0870} and changes to polling when opening
     * or registering with the platform service fails.
     *
     * @return new unregistered source owned by its caller
     * @throws IOException if the platform watch service cannot be opened
     */
    @Blocking
    @NotNull
    @CheckReturnValue
    static ChangeSource watchService() throws IOException {
        return new WatchServiceChangeSource();
    }

    /**
     * Creates a source that periodically compares direct directory listings.
     *
     * @param interval interval between directory walks, from one millisecond through one hour inclusive
     * @return new unregistered source owned by its caller
     * @throws NullPointerException if {@code interval} is {@code null}
     * @throws IllegalArgumentException if {@code interval} is outside the supported range
     */
    @NotNull
    @CheckReturnValue
    static ChangeSource polling(@NotNull final Duration interval) {
        return new PollingChangeSource(interval);
    }

    /**
     * Opens a fresh change source for one watch session.
     *
     * <p>An {@link IOException} causes the driver to report {@code AN0870} and use polling. Any other failure is
     * reported as {@code AN0852} during watch setup. Implementations may be called concurrently when the same driver
     * serves independent runs and must synchronize mutable factory state.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface Factory {

        /**
         * Opens a new, unregistered source that the driver will close.
         *
         * @return new source for one watch session
         * @throws IOException if the source cannot be opened
         */
        @Blocking
        @NotNull
        ChangeSource open() throws IOException;
    }
}
