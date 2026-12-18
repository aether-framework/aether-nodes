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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.driver.watch.ChangeSource;
import de.splatgames.aether.nodes.driver.watch.FileChange;
import de.splatgames.aether.nodes.driver.watch.WatchOptions;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.List;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies debounce, rescan, fallback, listener, and bounded lifecycle behavior.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ChangeMonitorTest {

    /**
     * Fixed scan time that makes explicitly stamped files racy.
     */
    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

    @Test
    @DisplayName("settles one relevant batch after a quiet poll")
    void settlesAfterQuietPoll(@TempDir @NotNull final Path directory) throws Exception {
        final Path file = racyFile(directory, "a.calc", "old");
        final QueueChangeSource source = new QueueChangeSource();
        final WatchScope scope = scope(directory);
        final RecordingListener listener = new RecordingListener();
        final ChangeMonitor monitor = monitor(
                scope, source, listener, WatchOptions.defaults().withDebounce(Duration.ZERO));
        Files.writeString(file, "new", UTF_8);
        source.offer(new FileChange(file, FileChange.Kind.MODIFIED));

        monitor.step();
        monitor.step();

        assertThat(listener.changes()).containsExactly(new ChangeEvent(new TreeSet<>(List.of(file)), false));
        monitor.close();
    }

    @Test
    @DisplayName("ignores irrelevant hints without rescanning")
    void ignoresIrrelevantHints(@TempDir @NotNull final Path directory) throws Exception {
        final QueueChangeSource source = new QueueChangeSource();
        final WatchScope scope = WatchScope.of(
                List.of(directory),
                List.of(),
                WatchOptions.defaults().ignored(),
                (root, path) -> path.startsWith(root.resolve("out")));
        final RecordingListener listener = new RecordingListener();
        final ChangeMonitor monitor = monitor(
                scope, source, listener, WatchOptions.defaults().withDebounce(Duration.ZERO));
        final int registrations = source.registrations().size();
        source.offer(
                new FileChange(directory.resolve("a.calc~"), FileChange.Kind.MODIFIED),
                new FileChange(directory.resolve("out/a.txt"), FileChange.Kind.CREATED));

        monitor.step();

        assertAll(
                () -> assertThat(listener.changes()).isEmpty(),
                () -> assertThat(source.registrations()).hasSize(registrations));
        monitor.close();
    }

    @Test
    @DisplayName("a metadata-only hint with equal content does not notify")
    void touchDoesNotNotify(@TempDir @NotNull final Path directory) throws Exception {
        final Path file = racyFile(directory, "a.calc", "same");
        final QueueChangeSource source = new QueueChangeSource();
        final RecordingListener listener = new RecordingListener();
        final ChangeMonitor monitor = monitor(
                scope(directory), source, listener, WatchOptions.defaults().withDebounce(Duration.ZERO));
        Files.setLastModifiedTime(file, FileTime.from(NOW.plusMillis(10)));
        source.offer(new FileChange(file, FileChange.Kind.MODIFIED));

        monitor.step();
        monitor.step();

        assertThat(listener.changes()).isEmpty();
        monitor.close();
    }

    @Test
    @DisplayName("an overflow flag reaches the rebuild caused by its rescan")
    void overflowFlagReachesListener(@TempDir @NotNull final Path directory) throws Exception {
        final Path file = racyFile(directory, "a.calc", "old");
        final QueueChangeSource source = new QueueChangeSource();
        final RecordingListener listener = new RecordingListener();
        final ChangeMonitor monitor = monitor(
                scope(directory), source, listener, WatchOptions.defaults().withDebounce(Duration.ZERO));
        Files.writeString(file, "new", UTF_8);
        source.offer(
                new FileChange(directory, FileChange.Kind.OVERFLOW),
                new FileChange(file, FileChange.Kind.MODIFIED));

        monitor.step();
        monitor.step();

        assertThat(listener.changes()).containsExactly(new ChangeEvent(new TreeSet<>(List.of(file)), true));
        monitor.close();
    }

    @Test
    @DisplayName("an overflow with no content change is dropped")
    void overflowWithoutChangeIsDropped(@TempDir @NotNull final Path directory) throws Exception {
        final Path file = racyFile(directory, "a.calc", "old");
        final QueueChangeSource source = new QueueChangeSource();
        final RecordingListener listener = new RecordingListener();
        final ChangeMonitor monitor = monitor(
                scope(directory), source, listener, WatchOptions.defaults().withDebounce(Duration.ZERO));
        source.offer(new FileChange(directory, FileChange.Kind.OVERFLOW));
        monitor.step();
        monitor.step();
        Files.writeString(file, "new", UTF_8);
        source.offer(new FileChange(file, FileChange.Kind.MODIFIED));

        monitor.step();
        monitor.step();

        assertThat(listener.changes()).containsExactly(new ChangeEvent(new TreeSet<>(List.of(file)), false));
        monitor.close();
    }

    @Test
    @DisplayName("the settle limit forces a rescan during a continuing burst")
    void settleLimitForcesRescan(@TempDir @NotNull final Path directory) throws Exception {
        final Path file = racyFile(directory, "a.calc", "old");
        final QueueChangeSource source = new QueueChangeSource();
        final RecordingListener listener = new RecordingListener();
        final ManualTicker ticker = new ManualTicker();
        final WatchOptions options = WatchOptions.defaults().withDebounce(Duration.ofSeconds(10));
        final ChangeMonitor monitor = monitor(scope(directory), source, listener, options, ticker, duration -> source);
        Files.writeString(file, "new", UTF_8);

        for (int batch = 0; batch < 5; batch++) {
            source.offer(new FileChange(file, FileChange.Kind.MODIFIED));
            monitor.step();
            ticker.advance(Duration.ofSeconds(30));
        }

        assertThat(listener.changes()).containsExactly(new ChangeEvent(new TreeSet<>(List.of(file)), false));
        monitor.close();
    }

    @Test
    @DisplayName("a registration failure switches to polling and preserves the change")
    void fallsBackMidSession(@TempDir @NotNull final Path directory) throws Exception {
        final QueueChangeSource platform = new QueueChangeSource();
        final QueueChangeSource polling = new QueueChangeSource();
        final RecordingListener listener = new RecordingListener();
        final WatchOptions options = WatchOptions.defaults()
                .withDebounce(Duration.ZERO)
                .withPollInterval(Duration.ofSeconds(2));
        final ChangeMonitor monitor = monitor(
                scope(directory), platform, listener, options, new ManualTicker(), duration -> polling);
        final Path child = Files.createDirectory(directory.resolve("child"));
        final Path file = Files.writeString(child.resolve("a.calc"), "new", UTF_8);
        platform.failRegistration(path -> path.equals(child), new IOException("limit"));
        platform.offer(new FileChange(child, FileChange.Kind.CREATED));

        monitor.step();
        monitor.step();

        assertAll(
                () -> assertThat(platform.closed()).isTrue(),
                () -> assertThat(polling.registrations()).contains(directory, child),
                () -> assertThat(listener.fallbacks()).containsExactly(
                        new FallbackEvent("I/O error: limit", Duration.ofSeconds(2))),
                () -> assertThat(listener.changes()).containsExactly(
                        new ChangeEvent(new TreeSet<>(List.of(file)), false)));
        monitor.close();
    }

    @Test
    @DisplayName("a created directory is registered before its contents trigger a rebuild")
    void createdDirectoryIsRegistered(@TempDir @NotNull final Path directory) throws Exception {
        final QueueChangeSource source = new QueueChangeSource();
        final RecordingListener listener = new RecordingListener();
        final ChangeMonitor monitor = monitor(
                scope(directory), source, listener, WatchOptions.defaults().withDebounce(Duration.ZERO));
        final Path child = Files.createDirectory(directory.resolve("child"));
        final Path file = Files.writeString(child.resolve("a.calc"), "new", UTF_8);
        source.offer(new FileChange(child, FileChange.Kind.CREATED));

        monitor.step();
        monitor.step();

        assertAll(
                () -> assertThat(source.registrations()).contains(directory, child),
                () -> assertThat(listener.changes()).containsExactly(
                        new ChangeEvent(new TreeSet<>(List.of(file)), false)));
        monitor.close();
    }

    @Test
    @Timeout(60)
    @DisplayName("the watch thread reports a polling failure and closes promptly")
    void threadReportsPollFailure(@TempDir @NotNull final Path directory) throws Exception {
        final QueueChangeSource source = new QueueChangeSource();
        final CountDownLatch failed = new CountDownLatch(1);
        final RecordingListener listener = new RecordingListener(failed);
        final ChangeMonitor monitor = monitor(scope(directory), source, listener, WatchOptions.defaults());
        monitor.start();

        source.failPoll(new IllegalStateException("boom"));
        assertThat(failed.await(60, TimeUnit.SECONDS)).isTrue();
        monitor.close();

        assertAll(
                () -> assertThat(listener.failure()).isInstanceOf(IllegalStateException.class).hasMessage("boom"),
                () -> assertThat(source.closed()).isTrue(),
                () -> assertThat(watchThreads()).isEmpty());
    }

    @Test
    @DisplayName("close before start closes the prepared source")
    void closeBeforeStartClosesSource(@TempDir @NotNull final Path directory) throws Exception {
        final QueueChangeSource source = new QueueChangeSource();
        final ChangeMonitor monitor = monitor(
                scope(directory), source, new RecordingListener(), WatchOptions.defaults());

        monitor.close();

        assertThat(source.closed()).isTrue();
    }

    @Test
    @DisplayName("close is idempotent")
    void closeIsIdempotent(@TempDir @NotNull final Path directory) throws Exception {
        final QueueChangeSource source = new QueueChangeSource();
        final ChangeMonitor monitor = monitor(
                scope(directory), source, new RecordingListener(), WatchOptions.defaults());

        monitor.close();
        monitor.close();

        assertThat(source.closed()).isTrue();
    }

    @Test
    @DisplayName("a second start fails")
    void secondStartFails(@TempDir @NotNull final Path directory) throws Exception {
        final QueueChangeSource source = new QueueChangeSource();
        final ChangeMonitor monitor = monitor(
                scope(directory), source, new RecordingListener(), WatchOptions.defaults());
        monitor.start();

        assertThatIllegalStateException()
                .isThrownBy(monitor::start)
                .withMessage("change monitor has already been started");
        monitor.close();
    }

    /**
     * Creates a racy baseline file with a deterministic timestamp.
     *
     * @param directory parent directory
     * @param name file name
     * @param text initial text
     * @return created file
     * @throws IOException if creation fails
     */
    @NotNull
    private static Path racyFile(@NotNull final Path directory,
            @NotNull final String name,
            @NotNull final String text) throws IOException {
        final Path file = Files.writeString(directory.resolve(name), text, UTF_8);
        Files.setLastModifiedTime(file, FileTime.from(NOW));
        return file;
    }

    /**
     * Creates a directory-only scope without exclusions.
     *
     * @param directory absolute root
     * @return immutable scope
     */
    @NotNull
    private static WatchScope scope(@NotNull final Path directory) {
        return WatchScope.of(List.of(directory), List.of(), List.of(), (root, path) -> false);
    }

    /**
     * Creates a deterministic synchronous monitor using the source for unused fallback.
     *
     * @param scope fixed scope
     * @param source queue source
     * @param listener recording listener
     * @param options watch options
     * @return open monitor
     * @throws IOException if baseline registration fails
     */
    @NotNull
    private static ChangeMonitor monitor(@NotNull final WatchScope scope,
            @NotNull final QueueChangeSource source,
            @NotNull final RecordingListener listener,
            @NotNull final WatchOptions options) throws IOException {
        return monitor(scope, source, listener, options, new ManualTicker(), duration -> source);
    }

    /**
     * Creates a deterministic synchronous monitor with explicit clock and fallback.
     *
     * @param scope fixed scope
     * @param source initial queue source
     * @param listener recording listener
     * @param options watch options
     * @param ticker monotonic ticker
     * @param polling fallback factory
     * @return open monitor
     * @throws IOException if baseline registration fails
     */
    @NotNull
    private static ChangeMonitor monitor(@NotNull final WatchScope scope,
            @NotNull final QueueChangeSource source,
            @NotNull final RecordingListener listener,
            @NotNull final WatchOptions options,
            @NotNull final ManualTicker ticker,
            @NotNull final java.util.function.Function<Duration, ChangeSource> polling) throws IOException {
        final TreeSnapshot.Scan baseline = TreeSnapshot.scan(
                scope,
                null,
                java.util.Set.of(),
                true,
                source::register,
                InstantSource.fixed(NOW.plusSeconds(1)),
                Cancellation.NONE);
        return new ChangeMonitor(
                scope,
                new WatchStart.Started(source, baseline.snapshot(), null),
                options,
                listener,
                ticker,
                InstantSource.fixed(NOW.plusSeconds(1)),
                polling);
    }

    /**
     * Returns live threads with the monitor's fixed diagnostic name.
     *
     * @return live matching threads
     */
    @NotNull
    private static List<Thread> watchThreads() {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(Thread::isAlive)
                .filter(thread -> "aether-driver-watch".equals(thread.getName()))
                .toList();
    }

    /**
     * Records listener events in thread-safe collections.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RecordingListener implements ChangeMonitor.Listener {

        /**
         * Changed callbacks in delivery order.
         */
        @NotNull
        private final List<ChangeEvent> changes = new CopyOnWriteArrayList<>();

        /**
         * Fallback callbacks in delivery order.
         */
        @NotNull
        private final List<FallbackEvent> fallbacks = new CopyOnWriteArrayList<>();

        /**
         * Last terminal failure.
         */
        @NotNull
        private final AtomicReference<Throwable> failure = new AtomicReference<>();

        /**
         * Optional threaded-test completion signal.
         */
        @Nullable
        private final CountDownLatch failed;

        /**
         * Creates a recorder without a failure signal.
         */
        private RecordingListener() {
            this(null);
        }

        /**
         * Creates a recorder with an optional terminal-failure signal.
         *
         * @param failed latch released after failure recording, or {@code null}
         */
        private RecordingListener(@Nullable final CountDownLatch failed) {
            this.failed = failed;
        }

        /**
         * Records one immutable changed callback.
         *
         * @param paths changed paths
         * @param overflow overflow flag
         */
        @Override
        public void changed(@NotNull final SortedSet<Path> paths, final boolean overflow) {
            this.changes.add(new ChangeEvent(new TreeSet<>(paths), overflow));
        }

        /**
         * Records one fallback callback.
         *
         * @param reason fallback reason
         * @param interval polling interval
         */
        @Override
        public void fellBack(@NotNull final String reason, @NotNull final Duration interval) {
            this.fallbacks.add(new FallbackEvent(reason, interval));
        }

        /**
         * Records and signals one terminal failure.
         *
         * @param problem terminal failure
         */
        @Override
        public void failed(@NotNull final Throwable problem) {
            this.failure.set(problem);
            if (this.failed != null) {
                this.failed.countDown();
            }
        }

        /**
         * Returns changed callbacks.
         *
         * @return immutable snapshot
         */
        @NotNull
        private List<ChangeEvent> changes() {
            return List.copyOf(this.changes);
        }

        /**
         * Returns fallback callbacks.
         *
         * @return immutable snapshot
         */
        @NotNull
        private List<FallbackEvent> fallbacks() {
            return List.copyOf(this.fallbacks);
        }

        /**
         * Returns the terminal failure when present.
         *
         * @return failure, or {@code null}
         */
        @Nullable
        private Throwable failure() {
            return this.failure.get();
        }
    }

    /**
     * Captures one changed callback value.
     *
     * @param paths changed paths
     * @param overflow overflow flag
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ChangeEvent(@NotNull SortedSet<Path> paths, boolean overflow) {
    }

    /**
     * Captures one fallback callback value.
     *
     * @param reason fallback reason
     * @param interval polling interval
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record FallbackEvent(@NotNull String reason, @NotNull Duration interval) {
    }
}
