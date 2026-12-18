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

package de.splatgames.aether.nodes.jvm.output;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies reproducible jar bytes across child JVM process and environment time zones.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JarTimeZoneTest {

    /**
     * Whole-life bound for each child JVM.
     */
    private static final long CHILD_JVM_SECONDS = 30L;

    /**
     * Short bound after forcibly destroying a timed-out child.
     */
    private static final long DESTROY_SECONDS = 2L;

    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("stored and deflated jar bytes match across three child JVM time zones")
    void childJvmTimeZonesProduceIdenticalBytes(@TempDir @NotNull final Path directory) throws Exception {
        final List<String> zones = List.of("UTC", "America/New_York", "Asia/Tokyo");
        final List<byte[]> stored = new ArrayList<>();
        final List<byte[]> deflated = new ArrayList<>();
        for (final String zone : zones) {
            final Path childDirectory = directory.resolve(zone.replace('/', '_'));
            final Path output = directory.resolve(zone.replace('/', '_') + ".out");
            runChild(zone, childDirectory, output);
            final Path storedJar = childDirectory.resolve("stored.jar");
            final Path deflatedJar = childDirectory.resolve("deflated.jar");
            stored.add(Files.readAllBytes(storedJar));
            deflated.add(Files.readAllBytes(deflatedJar));
            assertManifestFirst(storedJar);
            assertManifestFirst(deflatedJar);
        }

        assertThat(stored.get(0)).containsExactly(stored.get(1)).containsExactly(stored.get(2));
        assertThat(deflated.get(0)).containsExactly(deflated.get(1)).containsExactly(deflated.get(2));
    }

    /**
     * Starts one child with both the JVM property and process environment time zone set.
     *
     * @param zone IANA time-zone id
     * @param directory child output directory
     * @param output redirected child output file
     * @throws IOException if the child cannot start or output cannot be read
     * @throws InterruptedException if the test thread is interrupted while waiting
     */
    private static void runChild(@NotNull final String zone,
            @NotNull final Path directory,
            @NotNull final Path output) throws IOException, InterruptedException {
        final Path java = Path.of(System.getProperty("java.home"), "bin", "java");
        final ProcessBuilder builder = new ProcessBuilder(
                java.toString(),
                "-cp", System.getProperty("java.class.path"),
                "-Duser.timezone=" + zone,
                Child.class.getName(),
                directory.toString());
        builder.environment().put("TZ", zone);
        builder.redirectErrorStream(true);
        builder.redirectOutput(output.toFile());
        final Process process = builder.start();
        final boolean finished = process.waitFor(CHILD_JVM_SECONDS, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            assertThat(process.waitFor(DESTROY_SECONDS, TimeUnit.SECONDS))
                    .as("timed-out child exits after forced destruction")
                    .isTrue();
        }
        assertThat(finished)
                .as("child JVM for %s finished within %s seconds; output:%n%s",
                        zone, CHILD_JVM_SECONDS, Files.readString(output))
                .isTrue();
        assertThat(process.exitValue())
                .as("child JVM for %s exited successfully; output:%n%s", zone, Files.readString(output))
                .isZero();
    }

    /**
     * Checks the first physical ZIP entry without allowing JarInputStream to consume the manifest.
     *
     * @param jar jar file to inspect
     * @throws IOException if the jar cannot be read
     */
    private static void assertManifestFirst(@NotNull final Path jar) throws IOException {
        try (ZipInputStream input = new ZipInputStream(Files.newInputStream(jar))) {
            assertThat(input.getNextEntry().getName()).isEqualTo("META-INF/MANIFEST.MF");
        }
    }

    /**
     * Writes fixed STORED and DEFLATED fixtures in an isolated child JVM.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Child {

        /**
         * Prevents construction of the child entry-point container.
         */
        private Child() {
        }

        /**
         * Writes both archive variants beneath the supplied directory.
         *
         * @param args one output-directory argument
         * @throws IOException if archive publication fails
         */
        public static void main(@NotNull final String[] args) throws IOException {
            final Path directory = Path.of(args[0]);
            write(directory.resolve("stored.jar"), false);
            write(directory.resolve("deflated.jar"), true);
        }

        /**
         * Writes one fixed archive variant.
         *
         * @param jar target jar
         * @param compressed whether entries are DEFLATED
         * @throws IOException if archive publication fails
         */
        private static void write(@NotNull final Path jar, final boolean compressed) throws IOException {
            final JarSpec spec = JarSpec.reproducible()
                    .withTimestamp(Instant.parse("2000-01-01T00:00:00Z"))
                    .withCompression(compressed)
                    .withResource("resource.txt", new byte[]{1, 2, 3});
            try (ClassOutput output = ClassOutput.jar(jar, spec)) {
                output.write(TestClasses.named("a/A"));
                output.write(TestClasses.named("b/B"));
            }
        }
    }
}
