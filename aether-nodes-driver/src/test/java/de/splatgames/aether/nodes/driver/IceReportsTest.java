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

package de.splatgames.aether.nodes.driver;

import de.splatgames.aether.nodes.driver.cache.Digest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bounded and collision-safe internal-error reports.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class IceReportsTest {

    /**
     * Fixed timestamp shared by collision assertions.
     */
    @NotNull
    private static final Instant NOW = Instant.parse("2026-09-29T12:34:56Z");

    @Test
    @DisplayName("writes exact headers, quoted arguments and cause text")
    void writesReportContent(@NotNull @TempDir final Path directory) throws IOException {
        final CompilerIdentity identity = identity();
        final IceReports reports = new IceReports(identity, "aether-nodes/abc", directory,
                Clock.fixed(NOW, ZoneOffset.UTC));
        reports.arguments(List.of("quote\"", "tab\t", "Grüße"));
        final IllegalStateException cause = new IllegalStateException("cause");
        final RuntimeException failure = new RuntimeException("root", cause);

        final Path path = reports.report("driver:key material", failure);
        final String text = Files.readString(path);

        assertAll(
                () -> assertThat(path.getFileName().toString())
                        .matches("^calc-ice-\\d{8}T\\d{6}Z-\\d+(-\\d+)?\\.txt$"),
                () -> assertThat(reports.firstReport()).isEqualTo(path),
                () -> assertThat(text).startsWith("internal compiler error report\n")
                        .contains("language: calc\n")
                        .contains("version: 1.0.0\n")
                        .contains("implementation: " + identity.implementationDigest().toHex() + "\n")
                        .contains("framework: aether-nodes/abc\n")
                        .contains("subject: driver:key material\n")
                        .contains("  \"quote\\\"\"\n")
                        .contains("  \"tab\\t\"\n")
                        .contains("  \"Grüße\"\n")
                        .contains("failure:\njava.lang.RuntimeException: root\n")
                        .contains("Caused by: java.lang.IllegalStateException: cause\n"),
                () -> assertThat(text).doesNotContain("\r"));
    }

    @Test
    @DisplayName("uses numeric suffixes after a deterministic collision")
    void retriesNameCollisions(@NotNull @TempDir final Path directory) throws IOException {
        final String stem = "calc-ice-20260929T123456Z-" + ProcessHandle.current().pid();
        Files.writeString(directory.resolve(stem + ".txt"), "occupied");
        final IceReports reports = new IceReports(identity(), "framework", directory,
                Clock.fixed(NOW, ZoneOffset.UTC));

        final Path path = reports.report("driver:planning", new RuntimeException("failure"));

        assertThat(path.getFileName().toString()).isEqualTo(stem + "-2.txt");
    }

    @Test
    @DisplayName("caps cause traversal and stops identity cycles")
    void boundsCauseTraversal(@NotNull @TempDir final Path directory) throws IOException {
        Throwable failure = new RuntimeException("tail");
        for (int index = 0; index < 80; index++) {
            failure = new RuntimeException("cause-" + index, failure);
        }
        final IceReports capped = new IceReports(identity(), "framework", directory.resolve("cap"),
                Clock.fixed(NOW, ZoneOffset.UTC));
        final String cappedText = Files.readString(capped.report("driver:execution", failure));
        final IceReports cyclic = new IceReports(identity(), "framework", directory.resolve("cycle"),
                Clock.fixed(NOW, ZoneOffset.UTC));
        final String cycleText = Files.readString(cyclic.report("driver:execution", new CyclicThrowable()));

        assertAll(
                () -> assertThat(cappedText.split("Caused by:", -1)).hasSize(65),
                () -> assertThat(cycleText.split("CyclicThrowable", -1)).hasSize(2));
    }

    /**
     * Returns the stable fixture compiler identity.
     */
    @NotNull
    private static CompilerIdentity identity() {
        return new CompilerIdentity("calc", "1.0.0", Digest.of(new byte[] {1}));
    }

    /**
     * Throwable whose cause is itself, exercising identity-cycle detection.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CyclicThrowable extends Throwable {

        /**
         * Required by {@link java.io.Serializable}.
         */
        private static final long serialVersionUID = 1L;

        /**
         * Returns this throwable as its own cause.
         *
         * @return this instance
         */
        @NotNull
        @Override
        public synchronized Throwable getCause() {
            return this;
        }
    }
}
