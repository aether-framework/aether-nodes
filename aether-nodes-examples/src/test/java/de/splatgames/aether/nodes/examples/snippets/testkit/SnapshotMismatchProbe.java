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

package de.splatgames.aether.nodes.examples.snippets.testkit;

import de.splatgames.aether.nodes.testkit.SnapshotMismatchError;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs mismatch cases in a fresh JVM whose snapshot mode is explicitly verify.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SnapshotMismatchProbe {

    /**
     * Time allowed for the owned verification subprocess to exit.
     */
    private static final long PROCESS_SECONDS = 10L;

    /**
     * Prevents construction of the probe container.
     */
    private SnapshotMismatchProbe() {
    }

    /**
     * Starts a fresh JVM with verify mode and requires its named mismatch case to throw the expected error.
     *
     * @param caseName case accepted by {@link #main(String[])}
     * @throws IOException if the child JVM cannot be started or read
     * @throws InterruptedException if the test thread is interrupted while waiting for the child
     */
    static void assertVerifyMismatch(@NotNull final String caseName) throws IOException, InterruptedException {
        Objects.requireNonNull(caseName, "caseName");
        final String javaHome = Objects.requireNonNull(System.getProperty("java.home"), "java.home");
        final String classPath = Objects.requireNonNull(System.getProperty("java.class.path"), "java.class.path");
        final Path launcher = Path.of(javaHome, "bin", "java");
        final Process process = new ProcessBuilder(
                launcher.toString(),
                "-Daether.expect=verify",
                "-cp",
                classPath,
                SnapshotMismatchProbe.class.getName(),
                caseName)
                .redirectErrorStream(true)
                .start();
        try {
            assertTrue(process.waitFor(PROCESS_SECONDS, TimeUnit.SECONDS), "verify subprocess did not exit");
            final String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertEquals(0, process.exitValue(), output);
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
                assertTrue(process.waitFor(PROCESS_SECONDS, TimeUnit.SECONDS), "verify subprocess did not stop");
            }
        }
    }

    /**
     * Runs one mismatch case and exits successfully only after it throws {@link SnapshotMismatchError}.
     *
     * @param arguments exactly one accepted mismatch-case name
     */
    public static void main(@NotNull final String[] arguments) {
        if (arguments.length != 1) {
            throw new IllegalArgumentException("expected one mismatch case");
        }
        try {
            switch (arguments[0]) {
                case "golden" -> GoldenSnippets.assertParserTree("FILE@0..6\n");
                case "inline" -> InlineSnapshotSnippets.assertTree("FILE@0..6\n");
                default -> throw new IllegalArgumentException("unknown mismatch case: " + arguments[0]);
            }
        } catch (final SnapshotMismatchError expected) {
            return;
        }
        throw new AssertionError("mismatch case did not throw SnapshotMismatchError: " + arguments[0]);
    }
}
