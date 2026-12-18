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

package de.splatgames.aether.nodes.driver.watch.internal;

import de.splatgames.aether.nodes.driver.watch.ChangeSource;
import de.splatgames.aether.nodes.driver.watch.FileChange;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.ClosedWatchServiceException;
import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Adapts the default file system's {@link WatchService} to the driver change-source SPI.
 *
 * <p>Registration and polling are confined to one watch thread. Closing is safe from any thread and wakes a blocked
 * poll. A bounded pending queue preserves event order when one platform drain contains more events than a caller may
 * receive in one batch.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class WatchServiceChangeSource implements ChangeSource {

    /**
     * Maximum number of changes returned by one poll.
     */
    private static final int MAX_CHANGES = 4_096;

    /**
     * Largest timeout representable by the timed watch-service method.
     */
    @NotNull
    private static final Duration MAX_TIMEOUT = Duration.ofNanos(Long.MAX_VALUE);

    /**
     * Owned platform service.
     */
    @NotNull
    private final WatchService service;

    /**
     * Registered directory for every live key.
     */
    @NotNull
    private final Map<WatchKey, Path> directories = new HashMap<>();

    /**
     * Changes already drained from a key but deferred to preserve the poll bound.
     */
    @NotNull
    private final ArrayDeque<FileChange> pending = new ArrayDeque<>();

    /**
     * Publishes closure to the registration and polling thread.
     */
    private volatile boolean closed;

    /**
     * Opens the default file system's platform watch service.
     *
     * @throws IOException if the service cannot be opened
     */
    @Blocking
    public WatchServiceChangeSource() throws IOException {
        this(FileSystems.getDefault().newWatchService());
    }

    /**
     * Adapts an already-open service for deterministic package tests.
     *
     * @param service platform service owned and closed by this source
     * @throws NullPointerException if {@code service} is {@code null}
     */
    WatchServiceChangeSource(@NotNull final WatchService service) {
        this.service = Objects.requireNonNull(service, "service");
    }

    /**
     * Adapts a service with predetermined registrations for deterministic package tests.
     *
     * @param service platform service owned and closed by this source
     * @param directories live key-to-directory registrations
     * @throws NullPointerException if an argument is {@code null}
     */
    WatchServiceChangeSource(@NotNull final WatchService service,
            @NotNull final Map<WatchKey, Path> directories) {
        this(service);
        this.directories.putAll(Objects.requireNonNull(directories, "directories"));
    }

    /**
     * Registers create, delete, and modify events for one directory.
     *
     * @param directory absolute normalized directory
     * @throws NullPointerException if {@code directory} is {@code null}
     * @throws IOException if the platform rejects registration
     * @throws IllegalStateException if the source is closed
     */
    @Override
    public void register(@NotNull final Path directory) throws IOException {
        Objects.requireNonNull(directory, "directory");
        if (this.closed) {
            throw new IllegalStateException("change source is closed");
        }
        try {
            final WatchKey key = directory.register(
                    this.service,
                    StandardWatchEventKinds.ENTRY_CREATE,
                    StandardWatchEventKinds.ENTRY_DELETE,
                    StandardWatchEventKinds.ENTRY_MODIFY);
            this.directories.put(key, directory);
        } catch (final ClosedWatchServiceException closedService) {
            throw new IllegalStateException("change source is closed", closedService);
        }
    }

    /**
     * Waits for one key when no event is pending, then drains available keys in platform arrival order.
     *
     * @param timeout maximum wait
     * @return at most 4,096 changes
     * @throws NullPointerException if {@code timeout} is {@code null}
     * @throws IllegalArgumentException if {@code timeout} is negative
     * @throws InterruptedException if interrupted while waiting
     */
    @Blocking
    @NotNull
    @Override
    public List<FileChange> poll(@NotNull final Duration timeout) throws InterruptedException {
        Objects.requireNonNull(timeout, "timeout");
        if (timeout.isNegative()) {
            throw new IllegalArgumentException("timeout must not be negative: " + timeout);
        }
        final List<FileChange> changes = new ArrayList<>(Math.min(MAX_CHANGES, this.pending.size() + 16));
        this.drainPending(changes);
        if (!this.pending.isEmpty()) {
            return List.copyOf(changes);
        }
        try {
            WatchKey key = changes.isEmpty()
                    ? this.service.poll(toNanos(timeout), TimeUnit.NANOSECONDS)
                    : this.service.poll();
            while (key != null) {
                this.drainKey(key, changes);
                if (changes.size() == MAX_CHANGES || !this.pending.isEmpty()) {
                    break;
                }
                key = this.service.poll();
            }
            return List.copyOf(changes);
        } catch (final ClosedWatchServiceException _) {
            return List.copyOf(changes);
        }
    }

    /**
     * Closes the platform service and wakes its blocked poll.
     */
    @Override
    public void close() {
        if (this.closed) {
            return;
        }
        this.closed = true;
        try {
            this.service.close();
        } catch (final IOException _) {
            // The SPI's close contract is intentionally best effort and never throws.
        }
    }

    /**
     * Moves deferred changes into one bounded result.
     *
     * @param changes result under construction
     */
    private void drainPending(@NotNull final List<FileChange> changes) {
        while (changes.size() < MAX_CHANGES && !this.pending.isEmpty()) {
            changes.add(this.pending.removeFirst());
        }
    }

    /**
     * Maps and drains all events from one signalled key before resetting it.
     *
     * @param key signalled platform key
     * @param changes result under construction
     */
    private void drainKey(@NotNull final WatchKey key, @NotNull final List<FileChange> changes) {
        final Path directory = this.directories.get(key);
        if (directory != null) {
            for (final WatchEvent<?> event : key.pollEvents()) {
                final FileChange mapped = map(directory, event);
                if (mapped != null) {
                    if (changes.size() < MAX_CHANGES) {
                        changes.add(mapped);
                    } else {
                        this.pending.addLast(mapped);
                    }
                }
            }
        } else {
            key.pollEvents();
        }
        if (!key.reset()) {
            this.directories.remove(key);
        }
    }

    /**
     * Maps one standard platform event to an absolute driver hint.
     *
     * @param directory registered directory associated with the event key
     * @param event platform event
     * @return mapped change, or {@code null} for an unsupported event kind
     */
    @Nullable
    private static FileChange map(@NotNull final Path directory, @NotNull final WatchEvent<?> event) {
        final WatchEvent.Kind<?> kind = event.kind();
        if (kind == StandardWatchEventKinds.OVERFLOW) {
            return new FileChange(directory, FileChange.Kind.OVERFLOW);
        }
        final Object context = event.context();
        if (!(context instanceof Path relative)) {
            return null;
        }
        final Path path = directory.resolve(relative);
        if (kind == StandardWatchEventKinds.ENTRY_CREATE) {
            return new FileChange(path, FileChange.Kind.CREATED);
        }
        if (kind == StandardWatchEventKinds.ENTRY_MODIFY) {
            return new FileChange(path, FileChange.Kind.MODIFIED);
        }
        if (kind == StandardWatchEventKinds.ENTRY_DELETE) {
            return new FileChange(path, FileChange.Kind.DELETED);
        }
        return null;
    }

    /**
     * Converts a non-negative duration to nanoseconds without arithmetic overflow.
     *
     * @param timeout validated non-negative timeout
     * @return saturated nanosecond count
     */
    private static long toNanos(@NotNull final Duration timeout) {
        return timeout.compareTo(MAX_TIMEOUT) > 0 ? Long.MAX_VALUE : timeout.toNanos();
    }
}
