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

import de.splatgames.aether.nodes.driver.watch.FileChange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.NotDirectoryException;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.nio.file.Watchable;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies platform watch-service mapping, validation, and closure.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WatchServiceChangeSourceTest {

    @Test
    @Timeout(60)
    @DisplayName("delivers a created file through the real platform watch service")
    void deliversCreatedFile(@TempDir @NotNull final Path directory) throws Exception {
        try (WatchServiceChangeSource source = new WatchServiceChangeSource()) {
            source.register(directory);
            final Path file = Files.writeString(directory.resolve("a.calc"), "a", UTF_8);
            final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
            final List<FileChange> observed = new ArrayList<>();

            while (System.nanoTime() < deadline
                    && observed.stream().noneMatch(change -> change.path().equals(file)
                            && change.kind() == FileChange.Kind.CREATED)) {
                final long remaining = Math.max(0L, deadline - System.nanoTime());
                observed.addAll(source.poll(Duration.ofNanos(remaining)));
            }

            assertThat(observed).contains(new FileChange(file, FileChange.Kind.CREATED));
        }
    }

    @Test
    @Timeout(65)
    @DisplayName("resets every key while draining more than the per-poll change bound")
    void resetsEveryKeyAtChangeBound(@TempDir @NotNull final Path directory) throws Exception {
        final int directoryCount = 4_097;
        final List<Path> directories = new ArrayList<>(directoryCount);
        try (WatchServiceChangeSource source = new WatchServiceChangeSource()) {
            for (int index = 0; index < directoryCount; index++) {
                final Path child = Files.createDirectory(directory.resolve("d" + index));
                directories.add(child);
                source.register(child);
            }
            for (final Path child : directories) {
                Files.createFile(child.resolve("first"));
            }

            assertThat(source.poll(Duration.ofSeconds(60))).hasSize(4_096);

            final Set<Path> expected = new HashSet<>(directoryCount);
            for (final Path child : directories) {
                final Path file = Files.createFile(child.resolve("second"));
                expected.add(file);
            }

            assertThat(createdPaths(source, expected)).containsExactlyInAnyOrderElementsOf(expected);
        }
    }

    @Test
    @DisplayName("defers excess events and removes a key whose reset fails")
    void defersExcessEventsAndRemovesInvalidKey(@TempDir @NotNull final Path directory) throws Exception {
        final FakeWatchService service = new FakeWatchService();
        final Path deferredDirectory = directory.resolve("deferred");
        final FakeWatchKey deferred = new FakeWatchKey(deferredDirectory, createdEvents(4_097), true);
        final Path invalidDirectory = directory.resolve("invalid");
        final FakeWatchKey invalid = new FakeWatchKey(
                invalidDirectory,
                List.of(new FakeWatchEvent(StandardWatchEventKinds.ENTRY_CREATE, Path.of("first"))),
                false);
        service.offer(deferred);
        try (WatchServiceChangeSource source = new WatchServiceChangeSource(
                service, Map.of(deferred, deferredDirectory, invalid, invalidDirectory))) {
            assertThat(source.poll(Duration.ZERO)).hasSize(4_096);
            assertThat(source.poll(Duration.ZERO)).containsExactly(
                    new FileChange(deferredDirectory.resolve("e4096"), FileChange.Kind.CREATED));

            service.offer(invalid);
            assertThat(source.poll(Duration.ZERO)).containsExactly(
                    new FileChange(invalidDirectory.resolve("first"), FileChange.Kind.CREATED));

            invalid.offer(new FakeWatchEvent(StandardWatchEventKinds.ENTRY_CREATE, Path.of("after")));
            service.offer(invalid);
            assertThat(source.poll(Duration.ZERO)).isEmpty();
        }
    }

    /**
     * Collects created-file paths until every expected path arrives or the service fails to deliver one.
     *
     * @param source source whose events are collected
     * @param expected paths that must be reported as created
     * @return paths reported as created while waiting for the expectation
     * @throws InterruptedException if polling is interrupted
     */
    @NotNull
    private static Set<Path> createdPaths(@NotNull final WatchServiceChangeSource source,
            @NotNull final Set<Path> expected) throws InterruptedException {
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        final Set<Path> observed = new HashSet<>(expected.size());
        while (System.nanoTime() < deadline && !observed.containsAll(expected)) {
            final long remaining = Math.max(0L, deadline - System.nanoTime());
            for (final FileChange change : source.poll(Duration.ofNanos(remaining))) {
                if (change.kind() == FileChange.Kind.CREATED && expected.contains(change.path())) {
                    observed.add(change.path());
                }
            }
        }
        return observed;
    }

    @Test
    @DisplayName("rejects a missing directory")
    void rejectsMissingDirectory(@TempDir @NotNull final Path directory) throws Exception {
        try (WatchServiceChangeSource source = new WatchServiceChangeSource()) {
            assertThatThrownBy(() -> source.register(directory.resolve("missing")))
                    .isInstanceOf(NoSuchFileException.class);
        }
    }

    @Test
    @DisplayName("rejects a regular file")
    void rejectsRegularFile(@TempDir @NotNull final Path directory) throws Exception {
        final Path file = Files.writeString(directory.resolve("a.calc"), "a", UTF_8);
        try (WatchServiceChangeSource source = new WatchServiceChangeSource()) {
            assertThatThrownBy(() -> source.register(file))
                    .isInstanceOf(NotDirectoryException.class);
        }
    }

    @Test
    @DisplayName("poll after close returns empty")
    void pollAfterCloseReturnsEmpty() throws Exception {
        final WatchServiceChangeSource source = new WatchServiceChangeSource();
        source.close();

        assertThat(source.poll(Duration.ofSeconds(1))).isEmpty();
    }

    @Test
    @DisplayName("registration after close reports the source lifecycle")
    void registerAfterCloseFails(@TempDir @NotNull final Path directory) throws Exception {
        final WatchServiceChangeSource source = new WatchServiceChangeSource();
        source.close();

        assertThatIllegalStateException()
                .isThrownBy(() -> source.register(directory))
                .withMessage("change source is closed");
    }

    @Test
    @DisplayName("close is idempotent")
    void closeIsIdempotent() throws Exception {
        final WatchServiceChangeSource source = new WatchServiceChangeSource();

        source.close();
        source.close();

        assertThat(source.poll(Duration.ZERO)).isEmpty();
    }

    @Test
    @DisplayName("a huge timeout saturates instead of overflowing")
    void saturatesHugeTimeout() throws Exception {
        final WatchServiceChangeSource source = new WatchServiceChangeSource();
        source.close();

        assertAll(
                () -> assertThat(source.poll(Duration.ofSeconds(Long.MAX_VALUE))).isEmpty(),
                () -> assertThat(source.poll(Duration.ZERO)).isEmpty());
    }

    /**
     * Creates a deterministic sequence of create events for one registered directory.
     *
     * @param count number of events to create
     * @return ordered create events with distinct relative names
     */
    @NotNull
    private static List<WatchEvent<?>> createdEvents(final int count) {
        final List<WatchEvent<?>> events = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            events.add(new FakeWatchEvent(StandardWatchEventKinds.ENTRY_CREATE, Path.of("e" + index)));
        }
        return List.copyOf(events);
    }

    /**
     * Supplies deterministic signalled keys without blocking a test.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FakeWatchService implements WatchService {

        /**
         * Keys available to either non-blocking poll form.
         */
        @NotNull
        private final ArrayDeque<WatchKey> keys = new ArrayDeque<>();

        /**
         * Creates an open service with no signalled keys.
         */
        private FakeWatchService() {
        }

        /**
         * Adds one key to the next poll result.
         *
         * @param key signalled key
         */
        private void offer(@NotNull final WatchKey key) {
            this.keys.addLast(key);
        }

        /**
         * Returns the next queued key without waiting.
         *
         * @return queued key, or {@code null} when none remains
         */
        @Nullable
        @Override
        public WatchKey poll() {
            return this.keys.pollFirst();
        }

        /**
         * Returns the next queued key without waiting because test queues are deterministic.
         *
         * @param timeout ignored bounded timeout
         * @param unit ignored timeout unit
         * @return queued key, or {@code null} when none remains
         */
        @Nullable
        @Override
        public WatchKey poll(final long timeout, @NotNull final TimeUnit unit) {
            return this.poll();
        }

        /**
         * Returns the next queued key without waiting because no test invokes blocking take.
         *
         * @return queued key, or {@code null} when none remains
         */
        @Nullable
        @Override
        public WatchKey take() {
            return this.poll();
        }

        /**
         * Records idempotent closure.
         */
        @Override
        public void close() {
        }
    }

    /**
     * Supplies one mutable event batch and a predetermined reset outcome.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FakeWatchKey implements WatchKey {

        /**
         * Registered path returned as the watched object.
         */
        @NotNull
        private final Path directory;

        /**
         * Event batch returned once by the next drain.
         */
        @NotNull
        private final List<WatchEvent<?>> events;

        /**
         * Reset outcome that simulates valid and invalid platform keys.
         */
        private final boolean resetSucceeds;

        /**
         * Creates one key with its first event batch.
         *
         * @param directory registered directory
         * @param events events delivered by the first drain
         * @param resetSucceeds whether reset retains the key
         */
        private FakeWatchKey(@NotNull final Path directory,
                @NotNull final List<WatchEvent<?>> events,
                final boolean resetSucceeds) {
            this.directory = directory;
            this.events = new ArrayList<>(events);
            this.resetSucceeds = resetSucceeds;
        }

        /**
         * Adds an event for a later queued drain.
         *
         * @param event event to deliver
         */
        private void offer(@NotNull final WatchEvent<?> event) {
            this.events.add(event);
        }

        /**
         * Reports whether reset retains this key.
         *
         * @return predetermined reset outcome
         */
        @Override
        public boolean isValid() {
            return this.resetSucceeds;
        }

        /**
         * Returns and clears the current event batch.
         *
         * @return immutable current event batch
         */
        @NotNull
        @Override
        public List<WatchEvent<?>> pollEvents() {
            final List<WatchEvent<?>> result = List.copyOf(this.events);
            this.events.clear();
            return result;
        }

        /**
         * Returns the predetermined validity outcome.
         *
         * @return whether this key remains registered
         */
        @Override
        public boolean reset() {
            return this.resetSucceeds;
        }

        /**
         * Does nothing because test cancellation has no queued side effect.
         */
        @Override
        public void cancel() {
        }

        /**
         * Returns the registered directory as the watched object.
         *
         * @return registered directory
         */
        @NotNull
        @Override
        public Watchable watchable() {
            return this.directory;
        }
    }

    /**
     * Supplies a standard event kind, count, and relative path context.
     *
     * @param kind standard event kind
     * @param context relative event path
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record FakeWatchEvent(@NotNull WatchEvent.Kind<Path> kind,
            @NotNull Path context) implements WatchEvent<Path> {

        /**
         * Reports one occurrence for deterministic mapping.
         *
         * @return one event occurrence
         */
        @Override
        public int count() {
            return 1;
        }
    }
}
