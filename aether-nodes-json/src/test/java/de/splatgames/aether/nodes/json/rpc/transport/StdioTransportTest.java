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

package de.splatgames.aether.nodes.json.rpc.transport;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies standard-I/O ownership and byte exactness in one isolated child JVM.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StdioTransportTest {

    /**
     * Seconds a child JVM gets to start, exchange one frame and exit before being treated as hung.
     */
    private static final long CHILD_JVM_SECONDS = 30L;

    @Test
    @DisplayName("claim redirects later prints, rejects a second claim, and echoes exact framed bytes")
    void claimsAndEchoesInChildJvm() throws Exception {
        final String executable = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")
                ? "java.exe" : "java";
        final List<String> command = new ArrayList<>();
        command.add(Path.of(System.getProperty("java.home"), "bin", executable).toString());
        command.add("-cp");
        command.add(System.getProperty("java.class.path"));
        command.add(StdioTransportChild.class.getName());
        final Process process = new ProcessBuilder(command).start();
        final ByteArrayOutputStream stdout = new ByteArrayOutputStream();
        final ByteArrayOutputStream stderr = new ByteArrayOutputStream();
        final AtomicReference<IOException> stdoutFailure = new AtomicReference<>();
        final AtomicReference<IOException> stderrFailure = new AtomicReference<>();
        final Thread stdoutReader = drain(
                "stdio-child-stdout", process.getInputStream(), stdout, stdoutFailure);
        final Thread stderrReader = drain(
                "stdio-child-stderr", process.getErrorStream(), stderr, stderrFailure);
        final byte[] frame = "Content-Length: 7\r\n\r\n{\"a\":1}".getBytes(StandardCharsets.US_ASCII);
        process.getOutputStream().write(frame);
        process.getOutputStream().close();

        final boolean stopped = process.waitFor(CHILD_JVM_SECONDS, TimeUnit.SECONDS);
        if (!stopped) {
            process.destroyForcibly();
            assertThat(process.waitFor(60, TimeUnit.SECONDS)).isTrue();
        }
        stdoutReader.join(60_000L);
        stderrReader.join(60_000L);
        if (stdoutReader.isAlive() || stderrReader.isAlive()) {
            process.destroyForcibly();
            stdoutReader.interrupt();
            stderrReader.interrupt();
            stdoutReader.join(60_000L);
            stderrReader.join(60_000L);
        }

        final String errorText = stderr.toString(StandardCharsets.UTF_8);
        final int print = errorText.indexOf("x");
        final int second = errorText.indexOf("second claim rejected");
        final int eof = errorText.indexOf("eof");
        assertAll(
                () -> assertThat(stopped)
                        .as("child JVM stopped within %s seconds", CHILD_JVM_SECONDS)
                        .isTrue(),
                () -> assertThat(process.exitValue()).isZero(),
                () -> assertThat(stdoutReader.isAlive()).isFalse(),
                () -> assertThat(stderrReader.isAlive()).isFalse(),
                () -> assertThat(stdoutFailure.get()).isNull(),
                () -> assertThat(stderrFailure.get()).isNull(),
                () -> assertThat(stdout.toByteArray()).containsExactly(frame),
                () -> assertThat(print).isGreaterThanOrEqualTo(0),
                () -> assertThat(second).isGreaterThan(print),
                () -> assertThat(eof).isGreaterThan(second));
    }

    /**
     * Starts one bounded-test pipe drainer.
     *
     * @param name the platform thread name
     * @param input the process pipe
     * @param output the destination buffer
     * @param failure destination for an I/O failure
     * @return the started platform thread
     */
    @NotNull
    private static Thread drain(@NotNull final String name,
            @NotNull final java.io.InputStream input,
            @NotNull final ByteArrayOutputStream output,
            @NotNull final AtomicReference<IOException> failure) {
        return Thread.ofPlatform().daemon().name(name).start(() -> {
            try {
                input.transferTo(output);
            } catch (final IOException exception) {
                failure.set(exception);
            }
        });
    }
}
