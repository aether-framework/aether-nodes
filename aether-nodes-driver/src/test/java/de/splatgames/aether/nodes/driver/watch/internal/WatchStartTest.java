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
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.driver.watch.ChangeSource;
import de.splatgames.aether.nodes.driver.watch.FileChange;
import de.splatgames.aether.nodes.driver.watch.WatchOptions;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies watch startup fallback, baseline ownership, and failure cleanup.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WatchStartTest {

    /**
     * Fixed startup clock outside all temporary-file timestamps.
     */
    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

    @Test
    @DisplayName("falls back to polling when the configured factory cannot open")
    void fallsBackWhenFactoryFails(@TempDir @NotNull final Path directory) {
        final QueueChangeSource polling = new QueueChangeSource();
        final WatchOptions options = WatchOptions.defaults().withChangeSource(() -> {
            throw new IOException("simulated");
        });

        final WatchStart.Started started = WatchStart.open(
                scope(directory),
                options,
                Cancellation.NONE,
                InstantSource.fixed(NOW),
                interval -> polling);

        assertAll(
                () -> assertThat(started.source()).isSameAs(polling),
                () -> assertThat(started.fallbackReason()).isEqualTo("I/O error: simulated"),
                () -> assertThat(polling.registrations()).containsExactly(directory));
        started.source().close();
    }

    @Test
    @DisplayName("falls back and registers every directory after platform registration fails")
    void fallsBackWhenRegistrationFails(@TempDir @NotNull final Path directory) throws Exception {
        final Path child = java.nio.file.Files.createDirectory(directory.resolve("child"));
        final QueueChangeSource platform = new QueueChangeSource();
        platform.failRegistration(path -> path.equals(child), new IOException("limit"));
        final QueueChangeSource polling = new QueueChangeSource();
        final WatchOptions options = WatchOptions.defaults().withChangeSource(() -> platform);

        final WatchStart.Started started = WatchStart.open(
                scope(directory),
                options,
                Cancellation.NONE,
                InstantSource.fixed(NOW),
                interval -> polling);

        assertAll(
                () -> assertThat(platform.closed()).isTrue(),
                () -> assertThat(started.source()).isSameAs(polling),
                () -> assertThat(started.fallbackReason()).isEqualTo("I/O error: limit"),
                () -> assertThat(polling.registrations()).containsExactly(directory, child));
        started.source().close();
    }

    @Test
    @DisplayName("closes the opened source when baseline cancellation propagates")
    void closesSourceOnCancellation(@TempDir @NotNull final Path directory) {
        final QueueChangeSource source = new QueueChangeSource();
        final WatchOptions options = WatchOptions.defaults().withChangeSource(() -> source);
        try (CancellationSource cancellation = CancellationSource.create()) {
            cancellation.cancel();

            assertThatThrownBy(() -> WatchStart.open(
                    scope(directory),
                    options,
                    cancellation.token(),
                    InstantSource.fixed(NOW),
                    interval -> new QueueChangeSource()))
                    .isInstanceOf(CancelledException.class);
        }
        assertThat(source.closed()).isTrue();
    }

    @Test
    @DisplayName("propagates a runtime registration failure and closes its source")
    void propagatesRuntimeFailureAndCloses(@TempDir @NotNull final Path directory) {
        final RuntimeRegistrationSource source = new RuntimeRegistrationSource();
        final WatchOptions options = WatchOptions.defaults().withChangeSource(() -> source);

        assertThatThrownBy(() -> WatchStart.open(
                scope(directory),
                options,
                Cancellation.NONE,
                InstantSource.fixed(NOW),
                interval -> new QueueChangeSource()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("boom");
        assertThat(source.closed()).isTrue();
    }

    /**
     * Creates a directory-only scope.
     *
     * @param directory absolute root
     * @return immutable scope
     */
    @NotNull
    private static WatchScope scope(@NotNull final Path directory) {
        return WatchScope.of(List.of(directory), List.of(), List.of(), (root, path) -> false);
    }

    /**
     * Throws during registration and records startup cleanup.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RuntimeRegistrationSource implements ChangeSource {

        /**
         * Records closure after the registration failure.
         */
        @NotNull
        private final AtomicBoolean closed = new AtomicBoolean();

        /**
         * Creates an open failing source.
         */
        private RuntimeRegistrationSource() {
        }

        /**
         * Throws the deterministic runtime failure.
         *
         * @param directory ignored directory
         */
        @Override
        public void register(@NotNull final Path directory) {
            throw new IllegalStateException("boom");
        }

        /**
         * Returns no changes; startup never reaches polling.
         *
         * @param timeout ignored timeout
         * @return empty list
         */
        @NotNull
        @Override
        public List<FileChange> poll(@NotNull final Duration timeout) {
            return List.of();
        }

        /**
         * Records idempotent closure.
         */
        @Override
        public void close() {
            this.closed.set(true);
        }

        /**
         * Reports whether cleanup closed the source.
         *
         * @return closure state
         */
        private boolean closed() {
            return this.closed.get();
        }
    }
}
