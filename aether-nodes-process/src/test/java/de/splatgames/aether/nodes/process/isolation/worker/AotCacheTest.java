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

package de.splatgames.aether.nodes.process.isolation.worker;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.jar.Attributes;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.zip.ZipEntry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies managed AOT planning, bounded warnings, training publication, and rejection handling.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AotCacheTest {

    /**
     * Temporary cache, class-path, and worker directories.
     */
    @TempDir
    Path temporaryDirectory;

    @Test
    @DisplayName("none is one shared disabled cache")
    void exposesSharedNoneCache() {
        assertAll(
                () -> assertThat(AotCache.none()).isSameAs(AotCache.none()),
                () -> assertThat(AotCache.none().isManaged()).isFalse(),
                () -> assertThat(AotCache.none().directory()).isNull(),
                () -> assertThat(AotCache.none().warnings()).isEmpty(),
                () -> assertThat(AotCache.none().toString()).isEqualTo("AotCache[none]"),
                () -> assertThat(AotCache.none().plan(spec(List.of())).jvmOptions()).isEmpty());
    }

    @Test
    @DisplayName("managed normalizes a default-file-system path without creating it")
    void configuresManagedCacheWithoutIo() {
        final Path requested = this.temporaryDirectory.resolve("a").resolve("..").resolve("cache");
        final AotCache cache = AotCache.managed(requested);
        final Path expected = requested.toAbsolutePath().normalize();

        assertAll(
                () -> assertThat(cache.isManaged()).isTrue(),
                () -> assertThat(cache.directory()).isEqualTo(expected),
                () -> assertThat(expected).doesNotExist(),
                () -> assertThat(cache.toString()).isEqualTo("AotCache[managed " + expected + ']'),
                () -> assertThatNullPointerException().isThrownBy(() -> AotCache.managed(null)));
    }

    @Test
    @DisplayName("managed rejects paths from a non-default file system")
    void rejectsNonDefaultFileSystem() throws Exception {
        final Path archive = this.temporaryDirectory.resolve("paths.zip");
        final URI uri = URI.create("jar:" + archive.toUri());
        try (FileSystem zip = FileSystems.newFileSystem(uri, Map.of("create", "true"))) {
            assertThatIllegalArgumentException().isThrownBy(() -> AotCache.managed(zip.getPath("cache")));
        }
    }

    @Test
    @DisplayName("debug workers silently bypass a managed cache")
    void bypassesCacheForDebugWorkers() throws Exception {
        final Path entry = nonEmptyDirectory("classes");
        final AotCache cache = AotCache.managed(this.temporaryDirectory.resolve("cache"));
        final WorkerSpec spec = WorkerSpec.java()
                .classPath(ClassPath.of(List.of(entry)))
                .debugPort(5_005)
                .aotCache(cache)
                .build();

        assertAll(
                () -> assertThat(cache.plan(spec).jvmOptions()).isEmpty(),
                () -> assertThat(cache.warnings()).isEmpty());
    }

    @Test
    @DisplayName("a non-empty class-path directory records one deduplicated warning")
    void rejectsNonEmptyClassPathDirectory() throws Exception {
        final Path entry = nonEmptyDirectory("classes");
        final Path cacheDirectory = this.temporaryDirectory.resolve("cache");
        final AotCache cache = AotCache.managed(cacheDirectory);
        final WorkerSpec spec = spec(List.of(entry));

        assertThat(cache.plan(spec).jvmOptions()).isEmpty();
        assertThat(cache.plan(spec).jvmOptions()).isEmpty();

        assertAll(
                () -> assertThat(cacheDirectory).doesNotExist(),
                () -> assertThat(cache.warnings().codeIds()).containsExactly("AN0797"),
                () -> assertThat(cache.warnings().get(0).message().toPlainString()).isEqualTo(
                        "the managed AOT cache " + cacheDirectory.toAbsolutePath().normalize()
                                + " could not be used: class path entry " + entry.toAbsolutePath().normalize()
                                + " is a directory with content; the JVM stores classes in an AOT cache only from "
                                + "jar files"));
    }

    @Test
    @DisplayName("a manifest class path records one warning and bypasses cache planning")
    void rejectsManifestClassPathEntries() throws Exception {
        final Path entry = manifestJar("application.jar", "dependency.jar");
        final Path cacheDirectory = this.temporaryDirectory.resolve("cache");
        final AotCache cache = AotCache.managed(cacheDirectory);

        assertThat(cache.plan(spec(List.of(entry))).jvmOptions()).isEmpty();

        assertAll(
                () -> assertThat(cacheDirectory).doesNotExist(),
                () -> assertThat(cache.warnings().codeIds()).containsExactly("AN0797"),
                () -> assertThat(cache.warnings().get(0).message().toPlainString()).isEqualTo(
                        "the managed AOT cache " + cacheDirectory.toAbsolutePath().normalize()
                                + " could not be used: class path entry " + entry.toAbsolutePath().normalize()
                                + " has a manifest Class-Path; the JVM may load entries not represented by the AOT "
                                + "cache key"));
    }

    @Test
    @DisplayName("warning retention stops at 64 distinct failures")
    void boundsWarnings() throws Exception {
        final AotCache cache = AotCache.managed(this.temporaryDirectory.resolve("cache"));
        for (int index = 0; index < 70; index++) {
            final Path entry = nonEmptyDirectory("classes-" + index);
            assertThat(cache.plan(spec(List.of(entry))).jvmOptions()).isEmpty();
        }

        assertThat(cache.warnings()).hasSize(64);
    }

    @Test
    @DisplayName("one key has at most one in-instance training launch and then uses the published file")
    void trainsPublishesAndUses() throws Exception {
        final Path entry = regularEntry("worker.jar", new byte[]{1, 2, 3});
        final Path cacheDirectory = this.temporaryDirectory.resolve("cache");
        final AotCache cache = AotCache.managed(cacheDirectory);
        final WorkerSpec spec = spec(List.of(entry));

        final AotSession training = cache.plan(spec);
        final Path temporary = trainingOutput(training);
        assertThat(cache.plan(spec).jvmOptions()).isEmpty();
        Files.write(temporary, new byte[]{9, 8, 7});
        final Path configuration = Path.of(temporary.toString() + ".config");
        Files.write(configuration, new byte[]{6});
        training.finish(this.temporaryDirectory, 0);
        final AotSession use = cache.plan(spec);

        assertAll(
                () -> assertThat(cacheDirectory).isDirectory(),
                () -> assertThat(temporary).doesNotExist(),
                () -> assertThat(configuration).doesNotExist(),
                () -> assertThat(use.jvmOptions()).hasSize(2),
                () -> assertThat(use.jvmOptions().get(0)).startsWith("-XX:AOTCache=" + cacheDirectory),
                () -> assertThat(use.jvmOptions().get(0)).endsWith(".aot"),
                () -> assertThat(use.jvmOptions().get(1))
                        .isEqualTo("-Xlog:aot*=warning:file=aot.log::filecount=0"),
                () -> assertThat(cache.warnings()).isEmpty());
    }

    @Test
    @DisplayName("three failed trainings disable one key and clean temporary artifacts")
    void disablesKeyAfterThreeFailedTrainings() throws Exception {
        final Path entry = regularEntry("worker.jar", new byte[]{1});
        final Path cacheDirectory = this.temporaryDirectory.resolve("cache");
        final AotCache cache = AotCache.managed(cacheDirectory);
        final WorkerSpec spec = spec(List.of(entry));
        Path finalFile = null;
        for (int attempt = 1; attempt <= 3; attempt++) {
            final AotSession training = cache.plan(spec);
            final Path temporary = trainingOutput(training);
            Files.write(temporary, new byte[]{1});
            final Path configuration = Path.of(temporary.toString() + ".config");
            Files.write(configuration, new byte[]{2});
            finalFile = stableOutput(temporary);
            training.finish(this.temporaryDirectory, 1);
            assertAll(
                    () -> assertThat(temporary).doesNotExist(),
                    () -> assertThat(configuration).doesNotExist());
        }
        final Path expectedFinal = finalFile;

        assertAll(
                () -> assertThat(cache.plan(spec).jvmOptions()).isEmpty(),
                () -> assertThat(cache.warnings()).hasSize(1),
                () -> assertThat(cache.warnings().get(0).message().toPlainString()).isEqualTo(
                        "the managed AOT cache " + expectedFinal
                                + " could not be used: training did not produce a cache after 3 attempts; "
                                + "the last training worker exited with code 1"));
    }

    @Test
    @DisplayName("an uncreatable cache directory disables later cache planning")
    void disablesCacheWhenDirectoryCannotBeCreated() throws Exception {
        final Path cacheDirectory = regularEntry("cache", new byte[]{1});
        final AotCache cache = AotCache.managed(cacheDirectory);
        final WorkerSpec spec = spec(List.of(regularEntry("worker.jar", new byte[]{2})));

        final AotSession first = cache.plan(spec);
        final AotSession later = cache.plan(spec);

        assertAll(
                () -> assertThat(first.jvmOptions()).isEmpty(),
                () -> assertThat(later.jvmOptions()).isEmpty(),
                () -> assertThat(cache.warnings().codeIds()).containsExactly("AN0797"),
                () -> assertThat(cache.warnings().get(0).message().toPlainString()).startsWith(
                        "the managed AOT cache " + cacheDirectory.toAbsolutePath().normalize()
                                + " could not be used: cannot create the cache directory: "));
    }

    @Test
    @DisplayName("three unfinished training workers disable one key with the cleanup detail")
    void disablesKeyAfterThreeUnfinishedTrainings() throws Exception {
        final Path entry = regularEntry("worker.jar", new byte[]{1});
        final AotCache cache = AotCache.managed(this.temporaryDirectory.resolve("cache"));
        final WorkerSpec spec = spec(List.of(entry));
        Path finalFile = null;
        for (int attempt = 1; attempt <= 3; attempt++) {
            final AotSession training = cache.plan(spec);
            final Path temporary = trainingOutput(training);
            finalFile = stableOutput(temporary);
            training.finish(this.temporaryDirectory, null);
        }
        final Path expectedFinal = finalFile;

        assertAll(
                () -> assertThat(cache.plan(spec).jvmOptions()).isEmpty(),
                () -> assertThat(cache.warnings()).hasSize(1),
                () -> assertThat(cache.warnings().get(0).message().toPlainString()).isEqualTo(
                        "the managed AOT cache " + expectedFinal
                                + " could not be used: training did not produce a cache after 3 attempts; "
                                + "the last training worker was still running at cleanup"));
    }

    @Test
    @DisplayName("abandoned training claims do not count as failed attempts")
    void doesNotCountAbandonedTraining() throws Exception {
        final Path entry = regularEntry("worker.jar", new byte[]{1});
        final AotCache cache = AotCache.managed(this.temporaryDirectory.resolve("cache"));
        final WorkerSpec spec = spec(List.of(entry));
        for (int attempt = 0; attempt < 4; attempt++) {
            cache.plan(spec).abandon();
        }
        final AotSession failed = cache.plan(spec);
        failed.finish(this.temporaryDirectory, 1);

        assertAll(
                () -> assertThat(cache.warnings()).isEmpty(),
                () -> assertThat(cache.plan(spec).jvmOptions()).hasSize(1));
    }

    @Test
    @DisplayName("a rejected cache records the first log message and disables the key")
    void recordsJvmCacheRejection() throws Exception {
        final Path entry = regularEntry("worker.jar", new byte[]{1});
        final AotCache cache = AotCache.managed(this.temporaryDirectory.resolve("cache"));
        final WorkerSpec spec = spec(List.of(entry));
        final AotSession training = cache.plan(spec);
        final Path temporary = trainingOutput(training);
        Files.write(temporary, new byte[]{1});
        training.finish(this.temporaryDirectory, 0);
        final AotSession use = cache.plan(spec);
        final Path workerDirectory = this.temporaryDirectory.resolve("worker");
        Files.createDirectories(workerDirectory);
        Files.writeString(workerDirectory.resolve("aot.log"),
                "[0.001s][error][aot] The AOT cache has a bad magic number: 0x7b4edae3\r\n"
                        + "[0.002s][error][aot] Unable to read the file header.\n",
                StandardCharsets.UTF_8);

        use.finish(workerDirectory, 0);
        use.finish(workerDirectory, 0);

        assertAll(
                () -> assertThat(cache.warnings()).hasSize(1),
                () -> assertThat(cache.warnings().get(0).message().toPlainString())
                        .contains("the JVM rejected it: The AOT cache has a bad magic number: 0x7b4edae3; "
                                + "delete the file to rebuild it"),
                () -> assertThat(cache.plan(spec).jvmOptions()).isEmpty());
    }

    @Test
    @DisplayName("a rejection detail never splits a surrogate pair at the 512-unit boundary")
    void truncatesRejectionDetailAtSurrogateBoundary() throws Exception {
        final Path entry = regularEntry("worker.jar", new byte[]{1});
        final AotCache cache = AotCache.managed(this.temporaryDirectory.resolve("cache"));
        final WorkerSpec spec = spec(List.of(entry));
        final AotSession training = cache.plan(spec);
        final Path temporary = trainingOutput(training);
        Files.write(temporary, new byte[]{1});
        training.finish(this.temporaryDirectory, 0);
        final AotSession use = cache.plan(spec);
        final Path workerDirectory = this.temporaryDirectory.resolve("worker");
        final String message = "x".repeat(511) + "😀z";
        Files.createDirectories(workerDirectory);
        Files.writeString(
                workerDirectory.resolve("aot.log"),
                "[0.001s][error][aot] " + message + '\n',
                StandardCharsets.UTF_8);

        use.finish(workerDirectory, 0);

        assertThat(cache.warnings().get(0).message().toPlainString()).isEqualTo(
                "the managed AOT cache " + stableOutput(temporary) + " could not be used: the JVM rejected it: "
                        + "x".repeat(511) + "; delete the file to rebuild it");
    }

    @Test
    @DisplayName("rejection evidence for a deleted cache leaves the key eligible for retraining")
    void retrainsWhenRejectedFileWasDeleted() throws Exception {
        final Path entry = regularEntry("worker.jar", new byte[]{1});
        final AotCache cache = AotCache.managed(this.temporaryDirectory.resolve("cache"));
        final WorkerSpec spec = spec(List.of(entry));
        final AotSession training = cache.plan(spec);
        final Path temporary = trainingOutput(training);
        final Path finalFile = stableOutput(temporary);
        Files.write(temporary, new byte[]{1});
        training.finish(this.temporaryDirectory, 0);
        final AotSession use = cache.plan(spec);
        Files.delete(finalFile);
        final Path workerDirectory = this.temporaryDirectory.resolve("worker");
        Files.createDirectories(workerDirectory);
        Files.writeString(workerDirectory.resolve("aot.log"), "[error][aot] Unable to use AOT cache\r");

        use.finish(workerDirectory, 0);

        assertAll(
                () -> assertThat(cache.warnings()).isEmpty(),
                () -> assertThat(cache.plan(spec).jvmOptions()).hasSize(1));
    }

    @Test
    @DisplayName("rejection evidence after the 65536 byte log prefix is ignored")
    void boundsRejectionLogRead() throws Exception {
        final Path entry = regularEntry("worker.jar", new byte[]{1});
        final AotCache cache = AotCache.managed(this.temporaryDirectory.resolve("cache"));
        final WorkerSpec spec = spec(List.of(entry));
        final AotSession training = cache.plan(spec);
        final Path temporary = trainingOutput(training);
        Files.write(temporary, new byte[]{1});
        training.finish(this.temporaryDirectory, 0);
        final AotSession use = cache.plan(spec);
        final Path workerDirectory = this.temporaryDirectory.resolve("worker");
        Files.createDirectories(workerDirectory);
        Files.writeString(workerDirectory.resolve("aot.log"),
                "x".repeat(65_536) + "[error][aot] Unable to use AOT cache\n", StandardCharsets.UTF_8);

        use.finish(workerDirectory, 0);

        assertThat(cache.warnings()).isEmpty();
    }

    /**
     * Creates one worker spec over exact class-path entries.
     *
     * @param entries ordered entries
     * @return immutable worker spec
     */
    @NotNull
    private static WorkerSpec spec(@NotNull final List<Path> entries) {
        return WorkerSpec.java().classPath(ClassPath.of(entries)).build();
    }

    /**
     * Creates a one-file directory that cannot be used for training.
     *
     * @param name directory name
     * @return created directory
     * @throws Exception if the fixture cannot be written
     */
    @NotNull
    private Path nonEmptyDirectory(@NotNull final String name) throws Exception {
        final Path directory = this.temporaryDirectory.resolve(name);
        Files.createDirectories(directory);
        Files.write(directory.resolve("C.class"), new byte[]{1});
        return directory;
    }

    /**
     * Creates one archive whose manifest causes the Java launcher to resolve an indirect class-path entry.
     *
     * @param name archive file name
     * @param dependency manifest class-path value
     * @return created archive
     * @throws Exception if the archive cannot be written
     */
    @NotNull
    private Path manifestJar(@NotNull final String name, @NotNull final String dependency) throws Exception {
        final Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().put(Attributes.Name.CLASS_PATH, dependency);
        final Path entry = this.temporaryDirectory.resolve(name);
        try (JarOutputStream output = new JarOutputStream(Files.newOutputStream(entry), manifest)) {
            output.putNextEntry(new ZipEntry("marker"));
            output.write(0);
            output.closeEntry();
        }
        return entry;
    }

    /**
     * Creates one regular class-path fixture.
     *
     * @param name file name
     * @param bytes exact content
     * @return created file
     * @throws Exception if the fixture cannot be written
     */
    @NotNull
    private Path regularEntry(@NotNull final String name, @NotNull final byte[] bytes) throws Exception {
        final Path entry = this.temporaryDirectory.resolve(name);
        Files.write(entry, bytes);
        return entry;
    }

    /**
     * Extracts the training output path from a one-option training session.
     *
     * @param session training session
     * @return temporary output path
     */
    @NotNull
    private static Path trainingOutput(@NotNull final AotSession session) {
        assertThat(session.jvmOptions()).singleElement().asString().startsWith("-XX:AOTCacheOutput=");
        final String option = session.jvmOptions().getFirst();
        return Path.of(option.substring("-XX:AOTCacheOutput=".length()));
    }

    /**
     * Derives the stable output path from a unique training output.
     *
     * @param temporary training output
     * @return sibling stable output
     */
    @NotNull
    private static Path stableOutput(@NotNull final Path temporary) {
        final String name = temporary.getFileName().toString();
        final int suffix = name.indexOf('.');
        return temporary.resolveSibling(name.substring(0, suffix) + ".aot");
    }
}
