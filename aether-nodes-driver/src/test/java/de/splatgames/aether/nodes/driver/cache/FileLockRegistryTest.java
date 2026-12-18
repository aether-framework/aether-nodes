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

package de.splatgames.aether.nodes.driver.cache;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies process-wide non-reentrant lock-file ownership.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FileLockRegistryTest {

    /**
     * Seconds a child JVM gets to start, probe one lock and exit before being treated as hung.
     */
    private static final long CHILD_JVM_SECONDS = 30L;

    @Test
    @DisplayName("a held path is non-reentrant on the same and another thread")
    void rejectsSecondInJvmAcquisition(@NotNull @TempDir final Path directory) throws Exception {
        final Path lockFile = directory.resolve("lock");
        final FileLockRegistry registry = FileLockRegistry.shared();
        final FileLockRegistry.Held held = Objects.requireNonNull(registry.tryAcquire(lockFile));
        final AtomicReference<FileLockRegistry.Held> result = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(() -> {
            try {
                result.set(registry.tryAcquire(lockFile));
            } catch (final Throwable thrown) {
                failure.set(thrown);
            }
        }, "cache-lock-contender");
        try {
            assertThat(registry.tryAcquire(lockFile)).isNull();
            thread.start();
            thread.join(60_000L);
            assertAll(
                    () -> assertThat(thread.isAlive()).isFalse(),
                    () -> assertThat(failure.get()).isNull(),
                    () -> assertThat(result.get()).isNull(),
                    () -> assertThat(probe(lockFile)).isEqualTo("busy"));
        } finally {
            held.close();
            held.close();
            if (thread.isAlive()) {
                thread.interrupt();
                thread.join(60_000L);
            }
        }
        assertThat(probe(lockFile)).isEqualTo("locked");
    }

    @Test
    @DisplayName("symlinked spellings of one cache root share a claim when symbolic links are available")
    void canonicalizesSymlinkedParents(@NotNull @TempDir final Path directory) throws IOException {
        final Path root = Files.createDirectory(directory.resolve("root"));
        final Path alias = directory.resolve("alias");
        try {
            Files.createSymbolicLink(alias, root);
        } catch (final IOException | UnsupportedOperationException | SecurityException failure) {
            Assumptions.assumeTrue(
                    false, "symbolic links are unavailable: " + failure.getClass().getSimpleName());
            return;
        }
        final FileLockRegistry registry = FileLockRegistry.shared();
        try (FileLockRegistry.Held held = Objects.requireNonNull(registry.tryAcquire(root.resolve("lock")))) {
            assertThat(registry.tryAcquire(alias.resolve("lock"))).isNull();
        }
    }

    /**
     * Runs one bounded child-JVM lock probe and returns its single protocol line.
     *
     * @param lockFile lock path
     * @return {@code locked} or {@code busy}
     * @throws Exception if process launch, waiting, or output reading fails
     */
    @NotNull
    private static String probe(@NotNull final Path lockFile) throws Exception {
        final Path java = Path.of(System.getProperty("java.home"), "bin", "java");
        final ProcessBuilder builder = new ProcessBuilder(
                java.toString(),
                "-cp",
                System.getProperty("java.class.path"),
                LockHolderMain.class.getName(),
                lockFile.toString(),
                "try");
        builder.redirectErrorStream(true);
        builder.environment().put("LC_ALL", "C.UTF-8");
        final Process process = builder.start();
        try {
            final boolean exited = process.waitFor(CHILD_JVM_SECONDS, TimeUnit.SECONDS);
            assertThat(exited)
                    .as("child lock probe exits within %s seconds", CHILD_JVM_SECONDS)
                    .isTrue();
            final String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            assertThat(process.exitValue()).isZero();
            return output;
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
                assertThat(process.waitFor(60L, TimeUnit.SECONDS))
                        .as("forced child lock probe exits within two seconds").isTrue();
            }
        }
    }
}
