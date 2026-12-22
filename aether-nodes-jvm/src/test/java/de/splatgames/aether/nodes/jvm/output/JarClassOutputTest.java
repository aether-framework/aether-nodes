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

import de.splatgames.aether.nodes.jvm.EmittedClass;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.TimeZone;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.jar.JarFile;
import java.util.jar.JarInputStream;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatIOException;
import static org.assertj.core.api.Assertions.assertThatNoException;

/**
 * Verifies deterministic jar publication, golden bytes, entry conflicts, timestamps, and concurrency.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JarClassOutputTest {

    @Test
    @DisplayName("matches the shared stored jar golden fixture")
    void matchesSharedGolden(@TempDir @NotNull final Path directory) throws Exception {
        final Path jar = directory.resolve("golden.jar");
        final JarSpec spec = JarSpec.reproducible()
                .withTimestamp(Instant.parse("2000-01-01T00:00:00Z"))
                .withCompression(false)
                .withResource("b/B.class", new byte[]{'B'})
                .withResource("a.txt", new byte[]{'A'});

        try (ClassOutput output = ClassOutput.jar(jar, spec)) {
            // Closing an empty class stream publishes configured resources.
        }

        final byte[] bytes = Files.readAllBytes(jar);
        assertThat(bytes).hasSize(345);
        assertThat(sha256(bytes))
                .isEqualTo("9355f39f08ec2eed18d9f705e6e67619a3fdcb1d0e01fb0a9528d63367471396");
    }

    @Test
    @DisplayName("matches the default-timestamp stored jar golden fixture")
    void matchesDefaultTimestampGolden(@TempDir @NotNull final Path directory) throws Exception {
        final Path jar = directory.resolve("golden.jar");
        final JarSpec spec = JarSpec.reproducible()
                .withCompression(false)
                .withResource("b/B.class", new byte[]{'B'})
                .withResource("a.txt", new byte[]{'A'});

        try (ClassOutput output = ClassOutput.jar(jar, spec)) {
            // Closing publishes the deterministic empty-class archive.
        }

        final byte[] bytes = Files.readAllBytes(jar);
        assertThat(bytes).hasSize(345);
        assertThat(sha256(bytes))
                .isEqualTo("3b3f6708878252ebf437fe8af3f5c86e48335f754d563646705e8c80f132259f");
    }

    @Test
    @DisplayName("writes the manifest first and every other entry in natural String order")
    void ordersManifestResourcesAndClasses(@TempDir @NotNull final Path directory) throws IOException {
        final Path jar = directory.resolve("ordered.jar");
        final EmittedClass upper = TestClasses.named("A");
        final EmittedClass lower = TestClasses.named("a/B");
        final JarSpec spec = JarSpec.reproducible()
                .withResource("META-INF/services/x", new byte[]{1})
                .withResource("z.txt", new byte[]{2});
        try (ClassOutput output = ClassOutput.jar(jar, spec)) {
            output.write(lower);
            output.write(upper);
        }

        assertThat(entryNames(jar)).containsExactly(
                "META-INF/MANIFEST.MF", "A.class", "META-INF/services/x", "a/B.class", "z.txt");
        assertThat(entryBytes(jar, "A.class")).containsExactly(upper.bytes());
        assertThat(entryBytes(jar, "a/B.class")).containsExactly(lower.bytes());
    }

    @Test
    @DisplayName("JarFile and JarInputStream read the generated manifest and main attribute")
    void readersSeeGeneratedManifest(@TempDir @NotNull final Path directory) throws IOException {
        final Path jar = directory.resolve("manifest.jar");
        final JarSpec spec = JarSpec.reproducible()
                .withManifestAttribute("Main-Class", "example.Main");
        try (ClassOutput output = ClassOutput.jar(jar, spec)) {
            output.write(TestClasses.named("example/Main"));
        }

        try (JarFile file = new JarFile(jar.toFile())) {
            assertThat(file.getManifest()).isNotNull();
            assertThat(file.getManifest().getMainAttributes().getValue("Main-Class"))
                    .isEqualTo("example.Main");
        }
        try (JarInputStream input = new JarInputStream(Files.newInputStream(jar))) {
            assertThat(input.getManifest()).isNotNull();
            assertThat(input.getManifest().getMainAttributes().getValue("Main-Class"))
                    .isEqualTo("example.Main");
            assertThat(input.getNextJarEntry().getName()).isEqualTo("example/Main.class");
        }
    }

    @Test
    @DisplayName("STORED and DEFLATED methods both round-trip class bytes")
    void supportsStoredAndDeflated(@TempDir @NotNull final Path directory) throws IOException {
        final EmittedClass emitted = TestClasses.named("A");
        final Path stored = directory.resolve("stored.jar");
        final Path deflated = directory.resolve("deflated.jar");
        try (ClassOutput output = ClassOutput.jar(stored, JarSpec.reproducible().withCompression(false))) {
            output.write(emitted);
        }
        try (ClassOutput output = ClassOutput.jar(deflated, JarSpec.reproducible())) {
            output.write(emitted);
        }

        try (JarFile file = new JarFile(stored.toFile())) {
            assertThat(file.getJarEntry("A.class").getMethod()).isEqualTo(ZipEntry.STORED);
            assertThat(file.getInputStream(file.getJarEntry("A.class")).readAllBytes())
                    .containsExactly(emitted.bytes());
        }
        try (JarFile file = new JarFile(deflated.toFile())) {
            assertThat(file.getJarEntry("A.class").getMethod()).isEqualTo(ZipEntry.DEFLATED);
            assertThat(file.getInputStream(file.getJarEntry("A.class")).readAllBytes())
                    .containsExactly(emitted.bytes());
        }
    }

    @Test
    @DisplayName("rejects unsafe class paths during write rather than during close")
    void rejectsUnsafePathsAtWrite(@TempDir @NotNull final Path directory) throws IOException {
        final Path jar = directory.resolve("unsafe.jar");
        try (ClassOutput output = ClassOutput.jar(jar, JarSpec.reproducible())) {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> output.write(TestClasses.named("a\\B")))
                    .withMessage("class file path \"a\\B.class\" is invalid: backslash");
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> output.write(TestClasses.named("a\0B")))
                    .withMessage("class file path \"a\0B.class\" is invalid: NUL character");
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> output.write(TestClasses.named("a\ud800B")))
                    .withMessage("class file path \"a\ud800B.class\" is invalid: unpaired surrogate");
            output.write(TestClasses.named("Valid"));
        }
        assertThat(entryNames(jar)).containsExactly("META-INF/MANIFEST.MF", "Valid.class");
    }

    @Test
    @DisplayName("accepts 65461 UTF-8 entry-name bytes and rejects 65462 bytes at write")
    void enforcesEntryNameByteLimit(@TempDir @NotNull final Path directory) throws IOException {
        final Path jar = directory.resolve("limit.jar");
        final EmittedClass accepted = TestClasses.named("a".repeat(65_455));
        final EmittedClass rejectedAscii = TestClasses.named("a".repeat(65_456));
        final EmittedClass rejectedMultibyte = TestClasses.named("é".repeat(32_728));
        try (ClassOutput output = ClassOutput.jar(jar, JarSpec.reproducible().withCompression(false))) {
            output.write(accepted);
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> output.write(rejectedAscii))
                    .withMessageEndingWith("...\" is invalid: more than 65461 UTF-8 bytes");
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> output.write(rejectedMultibyte))
                    .withMessageEndingWith("...\" is invalid: more than 65461 UTF-8 bytes");
        }

        assertThat(entryNames(jar)).containsExactly("META-INF/MANIFEST.MF", accepted.classFilePath());
    }

    @Test
    @DisplayName("rejects duplicate and letter-case path conflicts")
    void rejectsClassConflicts(@TempDir @NotNull final Path directory) throws IOException {
        try (ClassOutput duplicate = ClassOutput.jar(directory.resolve("duplicate.jar"), JarSpec.reproducible())) {
            duplicate.write(TestClasses.named("a/B"));
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> duplicate.write(TestClasses.named("a/B")))
                    .withMessage("path \"a/B.class\" was already written");
        }
        try (ClassOutput fileCase = ClassOutput.jar(directory.resolve("file-case.jar"), JarSpec.reproducible())) {
            fileCase.write(TestClasses.named("a/B"));
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> fileCase.write(TestClasses.named("a/b")))
                    .withMessage("path \"a/b.class\" conflicts by letter case with \"a/B.class\"");
        }
        try (ClassOutput directoryCase = ClassOutput.jar(
                directory.resolve("directory-case.jar"), JarSpec.reproducible())) {
            directoryCase.write(TestClasses.named("Foo/X"));
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> directoryCase.write(TestClasses.named("foo/Y")))
                    .withMessage("path \"foo/Y.class\" conflicts by letter case with \"Foo/X.class\""
                            + " in directory \"Foo\"");
        }
    }

    @Test
    @DisplayName("configured resources participate in duplicate and structural class conflicts")
    void resourcesConflictWithClasses(@TempDir @NotNull final Path directory) throws IOException {
        final JarSpec duplicateSpec = JarSpec.reproducible().withResource("a/B.class", new byte[]{1});
        try (ClassOutput output = ClassOutput.jar(directory.resolve("duplicate.jar"), duplicateSpec)) {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> output.write(TestClasses.named("a/B")))
                    .withMessage("path \"a/B.class\" was already written");
        }
        final JarSpec directorySpec = JarSpec.reproducible()
                .withResource("a/B.class/r.txt", new byte[]{1});
        try (ClassOutput output = ClassOutput.jar(directory.resolve("directory.jar"), directorySpec)) {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> output.write(TestClasses.named("a/B")))
                    .withMessage("path \"a/B.class\" is a directory of \"a/B.class/r.txt\"");
        }
        final Path distinctJar = directory.resolve("distinct.jar");
        final JarSpec distinctSpec = JarSpec.reproducible().withResource("x/y.txt", new byte[]{1});
        try (ClassOutput output = ClassOutput.jar(distinctJar, distinctSpec)) {
            output.write(TestClasses.named("x"));
        }
        assertThat(entryNames(distinctJar))
                .containsExactly("META-INF/MANIFEST.MF", "x.class", "x/y.txt");
    }

    @Test
    @DisplayName("a class adjacent to the manifest path remains valid")
    void acceptsManifestNamedClass(@TempDir @NotNull final Path directory) throws IOException {
        final Path jar = directory.resolve("manifest-class.jar");
        try (ClassOutput output = ClassOutput.jar(jar, JarSpec.reproducible())) {
            output.write(TestClasses.named("META-INF/MANIFEST"));
        }
        assertThat(entryNames(jar))
                .containsExactly("META-INF/MANIFEST.MF", "META-INF/MANIFEST.class");
    }

    @Test
    @DisplayName("class write order does not affect jar bytes")
    void classWriteOrderDoesNotAffectBytes(@TempDir @NotNull final Path directory) throws IOException {
        final EmittedClass first = TestClasses.named("a/A");
        final EmittedClass second = TestClasses.named("b/B");
        final Path left = directory.resolve("left.jar");
        final Path right = directory.resolve("right.jar");
        try (ClassOutput output = ClassOutput.jar(left, JarSpec.reproducible())) {
            output.write(second);
            output.write(first);
        }
        try (ClassOutput output = ClassOutput.jar(right, JarSpec.reproducible())) {
            output.write(first);
            output.write(second);
        }

        assertThat(left).hasSameBinaryContentAs(right);
    }

    @Test
    @DisplayName("close with no classes creates missing parents and a manifest-only jar")
    void closesEmptyOutput(@TempDir @NotNull final Path directory) throws IOException {
        final Path jar = directory.resolve("missing/parents/empty.jar");
        final ClassOutput output = ClassOutput.jar(jar, JarSpec.reproducible());
        output.close();

        assertThat(entryNames(jar)).containsExactly("META-INF/MANIFEST.MF");
        assertThatNoException().isThrownBy(output::close);
        assertThatIllegalStateException()
                .isThrownBy(() -> output.write(TestClasses.named("A")))
                .withMessage("class output is closed");
    }

    @Test
    @DisplayName("an existing directory jar target fails once without a temporary file")
    void directoryTargetFailsOnce(@TempDir @NotNull final Path directory) throws IOException {
        final Path target = directory.resolve("target.jar");
        Files.createDirectory(target);
        final ClassOutput output = ClassOutput.jar(target, JarSpec.reproducible());
        output.write(TestClasses.named("A"));

        assertThatIOException().isThrownBy(output::close);
        assertThat(target).isDirectory();
        assertThat(temporaryFiles(directory)).isEmpty();
        assertThatNoException().isThrownBy(output::close);
        assertThatIllegalStateException()
                .isThrownBy(() -> output.write(TestClasses.named("B")))
                .withMessage("class output is closed");
    }

    @Test
    @DisplayName("a failed final move removes the temporary jar file")
    void overlongFileNameLeavesNoTemporary(@TempDir @NotNull final Path directory) throws IOException {
        final Path target = directory.resolve("a".repeat(300) + ".jar");
        final ClassOutput output = ClassOutput.jar(target, JarSpec.reproducible());

        assertThatIOException().isThrownBy(output::close);
        assertThat(temporaryFiles(directory)).isEmpty();
        assertThatNoException().isThrownBy(output::close);
    }

    @Test
    @DisplayName("an identical second publication retains the old modification time")
    void identicalJarKeepsModificationTime(@TempDir @NotNull final Path directory) throws IOException {
        final Path jar = directory.resolve("same.jar");
        final EmittedClass emitted = TestClasses.named("A");
        try (ClassOutput output = ClassOutput.jar(jar, JarSpec.reproducible())) {
            output.write(emitted);
        }
        final FileTime oldTime = FileTime.fromMillis(123_456_000L);
        Files.setLastModifiedTime(jar, oldTime);
        try (ClassOutput output = ClassOutput.jar(jar, JarSpec.reproducible())) {
            output.write(emitted);
        }

        assertThat(Files.getLastModifiedTime(jar)).isEqualTo(oldTime);
    }

    @Test
    @DisplayName("a different timestamp replaces an existing jar")
    void differentTimestampReplacesJar(@TempDir @NotNull final Path directory) throws IOException {
        final Path jar = directory.resolve("changed.jar");
        final EmittedClass emitted = TestClasses.named("A");
        try (ClassOutput output = ClassOutput.jar(jar, JarSpec.reproducible())) {
            output.write(emitted);
        }
        final byte[] before = Files.readAllBytes(jar);
        try (ClassOutput output = ClassOutput.jar(jar, JarSpec.reproducible()
                .withTimestamp(Instant.parse("2000-01-01T00:00:00Z")))) {
            output.write(emitted);
        }

        assertThat(Files.readAllBytes(jar)).isNotEqualTo(before);
    }

    @Test
    @DisplayName("normalized timestamps appear as UTC local DOS times without extra fields")
    void writesNormalizedTimestamps(@TempDir @NotNull final Path directory) throws IOException {
        assertEntryTimestamp(directory.resolve("minimum.jar"), Instant.EPOCH,
                LocalDateTime.of(1980, 1, 1, 0, 0, 2));
        assertEntryTimestamp(directory.resolve("floor.jar"), Instant.parse("2000-01-01T00:00:01Z"),
                LocalDateTime.of(2000, 1, 1, 0, 0));
        assertEntryTimestamp(directory.resolve("maximum.jar"), Instant.MAX,
                LocalDateTime.of(2099, 12, 31, 23, 59, 58));
    }

    @Test
    @DisplayName("jar bytes are independent of the process default time zone")
    void ignoresDefaultTimeZone(@TempDir @NotNull final Path directory) throws IOException {
        final TimeZone original = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
            final byte[] utcStored = writeFixedJar(directory.resolve("utc-stored.jar"), false);
            final byte[] utcDeflated = writeFixedJar(directory.resolve("utc-deflated.jar"), true);
            TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
            final byte[] newYorkStored = writeFixedJar(directory.resolve("new-york-stored.jar"), false);
            final byte[] newYorkDeflated = writeFixedJar(directory.resolve("new-york-deflated.jar"), true);
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"));
            final byte[] tokyoStored = writeFixedJar(directory.resolve("tokyo-stored.jar"), false);
            final byte[] tokyoDeflated = writeFixedJar(directory.resolve("tokyo-deflated.jar"), true);

            assertThat(utcStored).containsExactly(newYorkStored).containsExactly(tokyoStored);
            assertThat(utcDeflated).containsExactly(newYorkDeflated).containsExactly(tokyoDeflated);
        } finally {
            TimeZone.setDefault(original);
        }
    }

    @Test
    @DisplayName("a final jar symbolic link is replaced without changing its target")
    void replacesFinalSymbolicLink(@TempDir @NotNull final Path directory) throws IOException {
        final Path jar = directory.resolve("output.jar");
        final Path external = directory.resolve("external.jar");
        Files.write(external, new byte[]{9, 9});
        createSymbolicLinkOrSkip(jar, external);

        try (ClassOutput output = ClassOutput.jar(jar, JarSpec.reproducible())) {
            output.write(TestClasses.named("A"));
        }

        assertThat(Files.isSymbolicLink(jar)).isFalse();
        assertThat(Files.isRegularFile(jar, LinkOption.NOFOLLOW_LINKS)).isTrue();
        assertThat(external).hasBinaryContent(new byte[]{9, 9});
        assertThat(entryNames(jar)).containsExactly("META-INF/MANIFEST.MF", "A.class");
    }

    @Test
    @DisplayName("eight concurrent writers produce the same bytes as sequential writes")
    void concurrentWritesMatchSequential(@TempDir @NotNull final Path directory) throws Exception {
        final int threadCount = 8;
        final int classesPerThread = 50;
        final List<EmittedClass> classes = new ArrayList<>(threadCount * classesPerThread);
        for (int index = 0; index < threadCount * classesPerThread; index++) {
            classes.add(TestClasses.named("parallel/C" + index));
        }
        final Path concurrentJar = directory.resolve("concurrent.jar");
        final ClassOutput concurrent = ClassOutput.jar(concurrentJar, JarSpec.reproducible());
        final CountDownLatch start = new CountDownLatch(1);
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final List<Thread> threads = new ArrayList<>();
        for (int threadIndex = 0; threadIndex < threadCount; threadIndex++) {
            final int startIndex = threadIndex * classesPerThread;
            final Thread thread = new Thread(() -> {
                try {
                    if (!start.await(60, TimeUnit.SECONDS)) {
                        throw new AssertionError("concurrent jar start latch timed out");
                    }
                    for (int classIndex = startIndex; classIndex < startIndex + classesPerThread; classIndex++) {
                        concurrent.write(classes.get(classIndex));
                    }
                } catch (final Throwable thrown) {
                    failure.compareAndSet(null, thrown);
                }
            });
            threads.add(thread);
            thread.start();
        }

        start.countDown();
        for (final Thread thread : threads) {
            thread.join(60_000L);
            assertThat(thread.isAlive()).as("jar writer thread ended within two seconds").isFalse();
        }
        concurrent.close();
        assertThat(failure.get()).isNull();

        final Path sequentialJar = directory.resolve("sequential.jar");
        try (ClassOutput sequential = ClassOutput.jar(sequentialJar, JarSpec.reproducible())) {
            for (final EmittedClass emitted : classes) {
                sequential.write(emitted);
            }
        }
        assertThat(concurrentJar).hasSameBinaryContentAs(sequentialJar);
        assertThat(entryNames(concurrentJar)).hasSize(401);
    }

    /**
     * Calculates the lowercase SHA-256 hexadecimal digest of supplied bytes.
     *
     * @param bytes bytes to hash
     * @return 64-character lowercase digest
     * @throws NoSuchAlgorithmException if the required JDK digest is unavailable
     */
    @NotNull
    private static String sha256(@NotNull final byte[] bytes) throws NoSuchAlgorithmException {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    /**
     * Lists jar entries in physical archive order.
     *
     * @param jar jar file
     * @return entry-name list
     * @throws IOException if the jar cannot be read
     */
    @NotNull
    private static List<String> entryNames(@NotNull final Path jar) throws IOException {
        try (ZipInputStream input = new ZipInputStream(Files.newInputStream(jar))) {
            final List<String> names = new ArrayList<>();
            ZipEntry entry = input.getNextEntry();
            while (entry != null) {
                names.add(entry.getName());
                input.readAllBytes();
                entry = input.getNextEntry();
            }
            return names;
        }
    }

    /**
     * Reads one named jar entry completely.
     *
     * @param jar jar file
     * @param name exact entry name
     * @return complete entry bytes
     * @throws IOException if the jar or entry cannot be read
     */
    private static byte @NotNull [] entryBytes(@NotNull final Path jar, @NotNull final String name) throws IOException {
        try (JarFile file = new JarFile(jar.toFile())) {
            final ZipEntry entry = file.getEntry(name);
            if (entry == null) {
                throw new IOException("missing jar entry " + name);
            }
            try (InputStream input = file.getInputStream(entry)) {
                return input.readAllBytes();
            }
        }
    }

    /**
     * Writes one archive and checks every entry timestamp and extra field.
     *
     * @param jar target jar
     * @param requested requested timestamp
     * @param expected expected normalized local timestamp
     * @throws IOException if writing or reading fails
     */
    private static void assertEntryTimestamp(@NotNull final Path jar,
            @NotNull final Instant requested,
            @NotNull final LocalDateTime expected) throws IOException {
        try (ClassOutput output = ClassOutput.jar(jar, JarSpec.reproducible()
                .withCompression(false).withTimestamp(requested))) {
            output.write(TestClasses.named("A"));
        }
        try (ZipInputStream input = new ZipInputStream(Files.newInputStream(jar))) {
            ZipEntry entry = input.getNextEntry();
            while (entry != null) {
                assertThat(entry.getTimeLocal()).isEqualTo(expected);
                assertThat(entry.getExtra()).isNullOrEmpty();
                input.readAllBytes();
                entry = input.getNextEntry();
            }
        }
    }

    /**
     * Writes a fixed resource and two classes with selected compression.
     *
     * @param jar target jar
     * @param compressed whether to use DEFLATED entries
     * @return complete jar bytes
     * @throws IOException if writing or reading fails
     */
    private static byte @NotNull [] writeFixedJar(@NotNull final Path jar,
            final boolean compressed) throws IOException {
        final JarSpec spec = JarSpec.reproducible()
                .withTimestamp(Instant.parse("2000-01-01T00:00:00Z"))
                .withCompression(compressed)
                .withResource("resource.txt", new byte[]{1, 2, 3});
        try (ClassOutput output = ClassOutput.jar(jar, spec)) {
            output.write(TestClasses.named("a/A"));
            output.write(TestClasses.named("b/B"));
        }
        return Files.readAllBytes(jar);
    }

    /**
     * Lists class-output temporary files in one existing directory.
     *
     * @param directory directory to inspect
     * @return matching paths
     * @throws IOException if listing fails
     */
    @NotNull
    private static List<Path> temporaryFiles(@NotNull final Path directory) throws IOException {
        try (Stream<Path> paths = Files.list(directory)) {
            return paths.filter(path -> path.getFileName().toString().startsWith(".aether-nodes-"))
                    .toList();
        }
    }

    /**
     * Creates a symbolic link or aborts the test when the provider does not support links.
     *
     * @param link link path
     * @param target link target
     * @return created link
     */
    @NotNull
    private static Path createSymbolicLinkOrSkip(@NotNull final Path link,
            @NotNull final Path target) {
        try {
            return Files.createSymbolicLink(link, target);
        } catch (final UnsupportedOperationException | FileSystemException exception) {
            Assumptions.assumeTrue(false, () -> "symbolic links are unavailable: " + exception.getMessage());
            return link;
        } catch (final IOException exception) {
            throw new AssertionError("could not create symbolic link", exception);
        }
    }
}
