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
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.NotDirectoryException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deterministic direct-directory polling and lifecycle behavior.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PollingChangeSourceTest {

    @Test
    @DisplayName("reports a created file")
    void reportsCreatedFile(@TempDir @NotNull final Path directory) throws Exception {
        final ManualTicker ticker = new ManualTicker();
        try (PollingChangeSource source = new PollingChangeSource(Duration.ofMillis(1), ticker, 4_096)) {
            source.register(directory);
            final Path file = Files.writeString(directory.resolve("a.calc"), "a", UTF_8);

            assertThat(source.poll(Duration.ZERO)).containsExactly(
                    new FileChange(file, FileChange.Kind.CREATED));
        }
    }

    @Test
    @DisplayName("follows a symbolic link to a registered directory")
    void followsDirectoryLink(@TempDir @NotNull final Path directory) throws Exception {
        final Path target = Files.createDirectory(directory.resolve("target"));
        final Path link = directory.resolve("link");
        try {
            Files.createSymbolicLink(link, target);
        } catch (final IOException | UnsupportedOperationException | SecurityException _) {
            Assumptions.abort("symbolic links are unavailable");
        }
        final ManualTicker ticker = new ManualTicker();
        try (PollingChangeSource source = new PollingChangeSource(Duration.ofMillis(1), ticker, 4_096)) {
            source.register(link);
            final Path file = Files.writeString(link.resolve("a.calc"), "a", UTF_8);

            assertThat(source.poll(Duration.ZERO)).containsExactly(
                    new FileChange(file, FileChange.Kind.CREATED));
        }
    }

    @Test
    @DisplayName("reports a file whose size changed")
    void reportsModifiedSize(@TempDir @NotNull final Path directory) throws Exception {
        final Path file = Files.writeString(directory.resolve("a.calc"), "a", UTF_8);
        final ManualTicker ticker = new ManualTicker();
        try (PollingChangeSource source = new PollingChangeSource(Duration.ofMillis(1), ticker, 4_096)) {
            source.register(directory);
            Files.writeString(file, "abc", UTF_8);

            assertThat(source.poll(Duration.ZERO)).containsExactly(
                    new FileChange(file, FileChange.Kind.MODIFIED));
        }
    }

    @Test
    @DisplayName("reports a deleted file")
    void reportsDeletedFile(@TempDir @NotNull final Path directory) throws Exception {
        final Path file = Files.writeString(directory.resolve("a.calc"), "a", UTF_8);
        final ManualTicker ticker = new ManualTicker();
        try (PollingChangeSource source = new PollingChangeSource(Duration.ofMillis(1), ticker, 4_096)) {
            source.register(directory);
            Files.delete(file);

            assertThat(source.poll(Duration.ZERO)).containsExactly(
                    new FileChange(file, FileChange.Kind.DELETED));
        }
    }

    @Test
    @DisplayName("unregisters a deleted registered directory")
    void reportsDeletedRegisteredDirectory(@TempDir @NotNull final Path parent) throws Exception {
        final Path directory = Files.createDirectory(parent.resolve("watched"));
        final ManualTicker ticker = new ManualTicker();
        try (PollingChangeSource source = new PollingChangeSource(Duration.ofMillis(1), ticker, 4_096)) {
            source.register(directory);
            Files.delete(directory);

            assertThat(source.poll(Duration.ZERO)).containsExactly(
                    new FileChange(directory, FileChange.Kind.DELETED));

            Files.createDirectory(directory);
            Files.writeString(directory.resolve("a.calc"), "a", UTF_8);
            ticker.advance(Duration.ofMillis(1));
            assertThat(source.poll(Duration.ZERO)).isEmpty();
        }
    }

    @Test
    @DisplayName("registering one directory twice keeps one baseline")
    void registerIsIdempotent(@TempDir @NotNull final Path directory) throws Exception {
        final ManualTicker ticker = new ManualTicker();
        try (PollingChangeSource source = new PollingChangeSource(Duration.ofMillis(1), ticker, 4_096)) {
            source.register(directory);
            source.register(directory);
            final Path file = Files.writeString(directory.resolve("a.calc"), "a", UTF_8);

            assertThat(source.poll(Duration.ZERO)).containsExactly(
                    new FileChange(file, FileChange.Kind.CREATED));
        }
    }

    @Test
    @DisplayName("rejects a missing path and a regular file registration")
    void rejectsMissingAndNonDirectory(@TempDir @NotNull final Path directory) throws Exception {
        final Path file = Files.writeString(directory.resolve("a.calc"), "a", UTF_8);
        final Path missing = directory.resolve("missing");
        try (PollingChangeSource source = new PollingChangeSource(Duration.ofMillis(1))) {
            assertAll(
                    () -> assertThatThrownBy(() -> source.register(missing))
                            .isInstanceOf(NoSuchFileException.class),
                    () -> assertThatThrownBy(() -> source.register(file))
                            .isInstanceOf(NotDirectoryException.class));
        }
    }

    @Test
    @DisplayName("replaces excess concrete changes with one directory overflow")
    void replacesExcessChangesWithOverflow(@TempDir @NotNull final Path directory) throws Exception {
        final ManualTicker ticker = new ManualTicker();
        try (PollingChangeSource source = new PollingChangeSource(Duration.ofMillis(1), ticker, 2)) {
            source.register(directory);
            Files.writeString(directory.resolve("a.calc"), "a", UTF_8);
            Files.writeString(directory.resolve("b.calc"), "b", UTF_8);
            Files.writeString(directory.resolve("c.calc"), "c", UTF_8);

            assertThat(source.poll(Duration.ZERO)).containsExactly(
                    new FileChange(directory, FileChange.Kind.OVERFLOW));
        }
    }

    @Test
    @DisplayName("poll after close returns an empty list")
    void pollAfterCloseReturnsEmpty() throws Exception {
        final PollingChangeSource source = new PollingChangeSource(Duration.ofMillis(1));
        source.close();

        assertThat(source.poll(Duration.ofSeconds(2))).isEmpty();
    }

    @Test
    @Timeout(60)
    @DisplayName("close wakes a blocked poll")
    void closeWakesBlockedPoll(@TempDir @NotNull final Path directory) throws Exception {
        final PollingChangeSource source = new PollingChangeSource(Duration.ofHours(1));
        source.register(directory);
        assertThat(source.poll(Duration.ZERO)).isEmpty();
        final CountDownLatch started = new CountDownLatch(1);
        final AtomicReference<List<FileChange>> result = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = Thread.ofPlatform().name("polling-source-test").unstarted(() -> {
            started.countDown();
            try {
                result.set(source.poll(Duration.ofSeconds(10)));
            } catch (final Throwable problem) {
                failure.set(problem);
            }
        });
        thread.start();
        assertThat(started.await(60, TimeUnit.SECONDS)).isTrue();

        source.close();
        thread.join(60_000L);

        assertAll(
                () -> assertThat(thread.isAlive()).isFalse(),
                () -> assertThat(failure.get()).isNull(),
                () -> assertThat(result.get()).isEmpty());
    }

    @Test
    @DisplayName("rejects a negative poll timeout")
    void rejectsNegativeTimeout() {
        try (PollingChangeSource source = new PollingChangeSource(Duration.ofMillis(1))) {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> source.poll(Duration.ofNanos(-1)))
                    .withMessage("timeout must not be negative: PT-0.000000001S");
        }
    }

    @Test
    @DisplayName("a zero timeout does not wait for a future walk")
    void zeroTimeoutDoesNotWait(@TempDir @NotNull final Path directory) throws Exception {
        final ManualTicker ticker = new ManualTicker();
        try (PollingChangeSource source = new PollingChangeSource(Duration.ofHours(1), ticker, 4_096)) {
            source.register(directory);
            assertThat(source.poll(Duration.ZERO)).isEmpty();

            assertThat(source.poll(Duration.ZERO)).isEmpty();
        }
    }
}
