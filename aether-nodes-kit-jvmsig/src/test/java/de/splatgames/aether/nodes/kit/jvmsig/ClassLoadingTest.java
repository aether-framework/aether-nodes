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

package de.splatgames.aether.nodes.kit.jvmsig;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that descriptor-only compilation does not initialize JDK generic-signature parser classes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("slow")
class ClassLoadingTest {

    /**
     * Class-load lines forbidden on the descriptor-only path.
     */
    @NotNull
    private static final Pattern SIGNATURE_CLASS = Pattern.compile(
            "java\\.lang\\.classfile\\.(Signature|MethodSignature|ClassSignature)(\\$[^ ]*)?");

    @Test
    @DisplayName("descriptor path avoids generic-signature parser classes and the probe detects explicit parsing")
    void descriptorPathAvoidsSignatureParsers() {
        final ChildOutput descriptor = runChild(List.of());
        final ChildOutput signature = runChild(List.of("signature"));

        assertAll(
                () -> assertThat(descriptor.exitCode()).isZero(),
                () -> assertThat(descriptor.text()).contains("(Ljava/lang/String;[I)V"),
                () -> assertThat(descriptor.text()).contains("void (String, int[])"),
                () -> assertThat(SIGNATURE_CLASS.matcher(descriptor.text()).find()).isFalse(),
                () -> assertThat(signature.exitCode()).isZero(),
                () -> assertThat(signature.text()).contains("java.lang.classfile.MethodSignature"));
    }

    /**
     * Runs the class-loading child with a bounded wait and captures merged output.
     *
     * @param arguments child-main arguments
     * @return exit code and merged UTF-8 output
     * @throws AssertionError if the child does not stop within 60 seconds
     */
    @NotNull
    private static ChildOutput runChild(@NotNull final List<String> arguments) {
        final String executable = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")
                ? "java.exe" : "java";
        final List<String> command = new ArrayList<>();
        command.add(Path.of(System.getProperty("java.home"), "bin", executable).toString());
        command.add("-Xshare:off");
        command.add("-Xlog:class+load=info");
        command.add("-cp");
        command.add(System.getProperty("java.class.path"));
        command.add(ClassLoadingMain.class.getName());
        command.addAll(arguments);
        try {
            final Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
            final ByteArrayOutputStream output = new ByteArrayOutputStream();
            final AtomicReference<IOException> readFailure = new AtomicReference<>();
            final Thread reader = Thread.ofPlatform().name("jvmsig-class-load-output").start(() -> {
                try {
                    process.getInputStream().transferTo(output);
                } catch (final IOException exception) {
                    readFailure.set(exception);
                }
            });
            final boolean stopped = process.waitFor(60, TimeUnit.SECONDS);
            if (!stopped) {
                process.destroyForcibly();
                process.waitFor(60, TimeUnit.SECONDS);
                reader.join(60_000L);
                throw new AssertionError("class-loading child did not stop within 60 seconds");
            }
            reader.join(60_000L);
            if (reader.isAlive()) {
                throw new AssertionError("class-loading output reader did not stop");
            }
            if (readFailure.get() != null) {
                throw readFailure.get();
            }
            final String text = output.toString(StandardCharsets.UTF_8);
            return new ChildOutput(process.exitValue(), text);
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot run class-loading child", exception);
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError("interrupted while waiting for class-loading child", exception);
        }
    }

    /**
     * Carries one completed child process result.
     *
     * @param exitCode child exit code
     * @param text merged standard output and error
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ChildOutput(int exitCode, @NotNull String text) {
    }
}
