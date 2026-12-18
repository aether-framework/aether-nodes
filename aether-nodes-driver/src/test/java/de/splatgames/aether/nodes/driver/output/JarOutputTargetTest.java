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

package de.splatgames.aether.nodes.driver.output;

import de.splatgames.aether.nodes.driver.cache.Digest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies finish-only archive publication, reproducible bytes, timestamps, compression, and collisions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JarOutputTargetTest {

    @Test
    @DisplayName("commits buffer entries and finish alone publishes the jar")
    void writesOnlyAtFinish(@NotNull @TempDir final Path directory) throws IOException {
        final Path jar = directory.resolve("out/app.jar");
        try (OutputTarget target = OutputTarget.jar(jar, JarOptions.reproducible(Map.of()));
                OutputTarget.Transaction transaction = target.begin("job")) {
            transaction.write(OutputPath.of("a.txt"), new byte[]{'A'});
            transaction.commit();
            assertThat(jar).doesNotExist();
            target.finish();
        }
        assertThat(jar).exists();
    }

    @Test
    @DisplayName("close without finish never publishes a partial jar")
    void closeDoesNotWrite(@NotNull @TempDir final Path directory) {
        final Path jar = directory.resolve("app.jar");
        try (OutputTarget target = OutputTarget.jar(jar, JarOptions.reproducible(Map.of()));
                OutputTarget.Transaction transaction = target.begin("job")) {
            transaction.write(OutputPath.of("a"), new byte[]{1});
            transaction.commit();
        }
        assertThat(jar).doesNotExist();
    }

    @Test
    @DisplayName("duplicate entries are rejected at commit before archive writing")
    void rejectsDuplicateEntry(@NotNull @TempDir final Path directory) {
        final OutputTarget target = OutputTarget.jar(
                directory.resolve("app.jar"), JarOptions.reproducible(Map.of()));
        try (OutputTarget.Transaction first = target.begin("a")) {
            first.write(OutputPath.of("x.class"), new byte[]{1});
            first.commit();
        }
        final CommitReport report;
        try (OutputTarget.Transaction second = target.begin("b")) {
            second.write(OutputPath.of("x.class"), new byte[]{2});
            report = second.commit();
        }
        target.close();
        assertThat(messages(report)).containsExactly("jobs `a` and `b` both produce x.class");
    }

    @Test
    @DisplayName("case variants of the generated manifest path are reserved")
    void reservesManifestEntry(@NotNull @TempDir final Path directory) {
        final OutputTarget target = OutputTarget.jar(
                directory.resolve("app.jar"), JarOptions.reproducible(Map.of()));
        final CommitReport report;
        try (OutputTarget.Transaction transaction = target.begin("job")) {
            transaction.write(OutputPath.of("meta-inf/manifest.mf"), new byte[]{1});
            report = transaction.commit();
        }
        target.close();
        assertThat(messages(report)).containsExactly(
                "invalid output path `meta-inf/manifest.mf`: META-INF/MANIFEST.MF is written from the jar options");
    }

    @Test
    @DisplayName("generated manifest claims reject files, descendants, and case-variant directories")
    void rejectsManifestStructuralAndDirectoryCaseConflicts(@NotNull @TempDir final Path directory) {
        assertAll(
                () -> assertThat(commitMessage(directory, "META-INF"))
                        .isEqualTo("invalid output path `META-INF`: META-INF/MANIFEST.MF needs META-INF "
                                + "to be a directory"),
                () -> assertThat(commitMessage(directory, "META-INF/MANIFEST.MF/x"))
                        .isEqualTo("invalid output path `META-INF/MANIFEST.MF/x`: META-INF/MANIFEST.MF/x needs "
                                + "META-INF/MANIFEST.MF to be a directory"),
                () -> assertThat(commitMessage(directory, "meta-inf/Other"))
                        .isEqualTo("outputs META-INF/MANIFEST.MF and meta-inf/Other conflict by letter case"));
    }

    @Test
    @DisplayName("the stored golden jar has the pinned byte count and SHA-256")
    void matchesStoredGolden(@NotNull @TempDir final Path directory) throws IOException {
        final Path jar = directory.resolve("golden.jar");
        final JarOptions options = JarOptions.reproducible(Map.of())
                .withTimestamp(Instant.parse("2000-01-01T00:00:00Z"))
                .withCompression(false);
        try (OutputTarget target = OutputTarget.jar(jar, options)) {
            try (OutputTarget.Transaction transaction = target.begin("b")) {
                transaction.write(OutputPath.of("b/B.class"), new byte[]{'B'});
                transaction.commit();
            }
            try (OutputTarget.Transaction transaction = target.begin("a")) {
                transaction.write(OutputPath.of("a.txt"), new byte[]{'A'});
                transaction.commit();
            }
            target.finish();
        }

        final byte[] bytes = Files.readAllBytes(jar);
        assertAll(
                () -> assertThat(bytes).hasSize(345),
                () -> assertThat(Digest.of(bytes).toHex())
                        .isEqualTo("9355f39f08ec2eed18d9f705e6e67619a3fdcb1d0e01fb0a9528d63367471396"));
    }

    @Test
    @DisplayName("jar bytes are independent of the JVM default time zone")
    void ignoresDefaultTimeZone(@NotNull @TempDir final Path directory) throws IOException {
        final TimeZone original = TimeZone.getDefault();
        final List<byte[]> jars = new ArrayList<>();
        try {
            for (final String zone : List.of("UTC", "America/New_York", "Asia/Tokyo")) {
                TimeZone.setDefault(TimeZone.getTimeZone(zone));
                final Path jar = directory.resolve(zone.replace('/', '-') + ".jar");
                writeSingleJar(jar, JarOptions.reproducible(Map.of()).withCompression(false), OutputKind.OTHER);
                jars.add(Files.readAllBytes(jar));
            }
        } finally {
            TimeZone.setDefault(original);
        }
        assertAll(
                () -> assertThat(jars.get(1)).containsExactly(jars.get(0)),
                () -> assertThat(jars.get(2)).containsExactly(jars.get(0)));
    }

    @Test
    @DisplayName("entry timestamps are clamped UTC local times with no extra fields")
    void writesNormalizedTimestamps(@NotNull @TempDir final Path directory) throws IOException {
        final Path jar = directory.resolve("timestamp.jar");
        final JarOptions options = JarOptions.reproducible(Map.of("SOURCE_DATE_EPOCH", "946684801"))
                .withCompression(false);
        writeSingleJar(jar, options, OutputKind.OTHER);
        final LocalDateTime expected = LocalDateTime.ofInstant(
                Instant.parse("2000-01-01T00:00:00Z"), ZoneOffset.UTC);
        try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(jar))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                final ZipEntry current = entry;
                assertAll(
                        () -> assertThat(current.getTimeLocal()).isEqualTo(expected),
                        () -> assertThat(current.getExtra() == null || current.getExtra().length == 0).isTrue());
                zip.readAllBytes();
            }
        }
    }

    @Test
    @DisplayName("compression options select STORED and DEFLATED methods")
    void selectsCompressionMethod(@NotNull @TempDir final Path directory) throws IOException {
        final Path stored = directory.resolve("stored.jar");
        final Path deflated = directory.resolve("deflated.jar");
        writeSingleJar(stored, JarOptions.reproducible(Map.of()).withCompression(false), OutputKind.OTHER);
        writeSingleJar(deflated, JarOptions.reproducible(Map.of()).withCompression(true), OutputKind.OTHER);
        assertAll(
                () -> assertThat(methods(stored)).containsOnly(ZipEntry.STORED),
                () -> assertThat(methods(deflated)).containsOnly(ZipEntry.DEFLATED));
    }

    @Test
    @DisplayName("an identical jar is left unchanged with its modification time intact")
    void retainsUnchangedJar(@NotNull @TempDir final Path directory) throws IOException {
        final Path jar = directory.resolve("app.jar");
        final JarOptions options = JarOptions.reproducible(Map.of()).withCompression(false);
        writeSingleJar(jar, options, OutputKind.CLASS);
        final FileTime old = FileTime.fromMillis(123_456_000L);
        Files.setLastModifiedTime(jar, old);
        writeSingleJar(jar, options, OutputKind.CLASS);
        assertThat(Files.getLastModifiedTime(jar)).isEqualTo(old);
    }

    @Test
    @DisplayName("output kinds do not affect jar bytes")
    void ignoresKindsInBytes(@NotNull @TempDir final Path directory) throws IOException {
        final JarOptions options = JarOptions.reproducible(Map.of()).withCompression(false);
        final Path first = directory.resolve("first.jar");
        final Path second = directory.resolve("second.jar");
        writeSingleJar(first, options, OutputKind.CLASS);
        writeSingleJar(second, options, OutputKind.EXECUTABLE);
        assertThat(Files.readAllBytes(second)).containsExactly(Files.readAllBytes(first));
    }

    /**
     * Commits one path and returns its single collision diagnostic.
     *
     * @param directory temporary archive directory
     * @param value candidate output path
     * @return collision diagnostic text
     */
    @NotNull
    private static String commitMessage(@NotNull final Path directory, @NotNull final String value) {
        final OutputTarget target = OutputTarget.jar(
                directory.resolve(value.replace('/', '-') + ".jar"), JarOptions.reproducible(Map.of()));
        final CommitReport report;
        try (OutputTarget.Transaction transaction = target.begin("job")) {
            transaction.write(OutputPath.of(value), new byte[]{1});
            report = transaction.commit();
        }
        target.close();
        return messages(report).getFirst();
    }

    /**
     * Writes one deterministic single-entry jar.
     *
     * @param jar archive path
     * @param options jar options
     * @param kind entry kind
     */
    private static void writeSingleJar(@NotNull final Path jar,
            @NotNull final JarOptions options,
            @NotNull final OutputKind kind) {
        try (OutputTarget target = OutputTarget.jar(jar, options);
                OutputTarget.Transaction transaction = target.begin("job")) {
            final OutputPath path = OutputPath.of("a.txt");
            transaction.write(path, new byte[]{'A'});
            transaction.kind(path, kind);
            transaction.commit();
            target.finish();
        }
    }

    /**
     * Reads every ZIP method from an archive.
     *
     * @param jar archive path
     * @return methods in entry order
     */
    @NotNull
    private static List<Integer> methods(@NotNull final Path jar) {
        final List<Integer> result = new ArrayList<>();
        try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(jar))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                result.add(entry.getMethod());
                zip.readAllBytes();
            }
        } catch (final IOException failure) {
            throw new AssertionError(failure);
        }
        return result;
    }

    /**
     * Returns commit diagnostic messages.
     *
     * @param report commit report
     * @return ordered messages
     */
    @NotNull
    private static List<String> messages(@NotNull final CommitReport report) {
        return report.problems().all().stream().map(diagnostic -> diagnostic.message().toPlainString()).toList();
    }
}
