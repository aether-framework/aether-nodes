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
import de.splatgames.aether.nodes.driver.internal.AtomicFiles;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFilePermission;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies atomic directory commits, write-if-changed, journals, safe stale cleanup, and concurrency.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DirectoryOutputTargetTest {

    @Test
    @DisplayName("a commit writes sorted paths, digests, kinds, and a deterministic manifest")
    void commitsOutputs(@NotNull @TempDir final Path directory) throws IOException {
        final Path out = directory.resolve("out");
        final OutputPath a = OutputPath.of("a.txt");
        final OutputPath b = OutputPath.of("b/B.class");
        final CommitReport report;
        try (OutputTarget target = OutputTarget.directory(out);
                OutputTarget.Transaction transaction = target.begin("src:a.calc")) {
            transaction.write(b, new byte[]{'B'});
            transaction.kind(b, OutputKind.CLASS);
            transaction.write(a, new byte[]{'A'});
            report = transaction.commit();
            target.finish();
        }

        assertAll(
                () -> assertThat(report.written()).containsExactly(a, b),
                () -> assertThat(report.unchanged()).isEmpty(),
                () -> assertThat(report.digests()).containsEntry(a, Digest.of(new byte[]{'A'})),
                () -> assertThat(Files.readAllBytes(out.resolve("a.txt"))).containsExactly('A'),
                () -> assertThat(Files.readString(out.resolve(".aether-nodes/outputs.json")))
                        .contains("\"job\":\"src:a.calc\"")
                        .contains("\"kind\":\"class\""),
                () -> assertNoTemps(out));
    }

    @Test
    @DisplayName("an output blocked by a directory reports AN0835 and leaves no temporary file")
    void reportsDirectoryAtTarget(@NotNull @TempDir final Path directory) throws IOException {
        final Path out = Files.createDirectory(directory.resolve("out"));
        Files.createDirectory(out.resolve("x.class"));

        final CommitReport report = commit(out, "job", "x.class", new byte[]{1}, OutputKind.CLASS);

        assertAll(
                () -> assertThat(messages(report.problems())).containsExactly(
                        "cannot write output x.class: Is a directory"),
                () -> assertThat(report.written()).isEmpty(),
                () -> assertNoTemps(out));
    }

    @Test
    @DisplayName("an output whose parent is a file reports AN0835")
    void reportsFileAtParent(@NotNull @TempDir final Path directory) throws IOException {
        final Path out = Files.createDirectory(directory.resolve("out"));
        Files.writeString(out.resolve("a"), "block");

        final CommitReport report = commit(out, "job", "a/b", new byte[]{1}, OutputKind.OTHER);

        assertThat(messages(report.problems())).containsExactly(
                "cannot write output a/b: Not a directory");
    }

    @Test
    @DisplayName("a journal append failure reports the metadata path and does not write the output")
    void reportsJournalFailure(@NotNull @TempDir final Path directory) throws IOException {
        final Path out = Files.createDirectory(directory.resolve("out"));
        Files.writeString(out.resolve(".aether-nodes"), "block");

        final CommitReport report = commit(out, "job", "a.class", new byte[]{1}, OutputKind.CLASS);

        assertAll(
                () -> assertThat(messages(report.problems())).containsExactly(
                        "cannot write output .aether-nodes/outputs.journal: "
                                + "a file exists where a directory is needed"),
                () -> assertThat(report.written()).isEmpty(),
                () -> assertThat(out.resolve("a.class")).doesNotExist());
    }

    @Test
    @DisplayName("identical content is unchanged and retains its modification time")
    void retainsUnchangedFile(@NotNull @TempDir final Path directory) throws IOException {
        final Path out = directory.resolve("out");
        commitAndFinish(out, "job", "a", new byte[]{1}, OutputKind.OTHER);
        final Path file = out.resolve("a");
        final FileTime old = FileTime.fromMillis(123_456_000L);
        Files.setLastModifiedTime(file, old);

        final CommitReport report;
        try (OutputTarget target = OutputTarget.directory(out);
                OutputTarget.Transaction transaction = target.begin("job")) {
            transaction.write(OutputPath.of("a"), new byte[]{1});
            report = transaction.commit();
            target.finish();
        }

        assertAll(
                () -> assertThat(report.written()).isEmpty(),
                () -> assertThat(report.unchanged()).containsExactly(OutputPath.of("a")),
                () -> assertThat(Files.getLastModifiedTime(file)).isEqualTo(old));
    }

    @Test
    @DisplayName("a maximum-length file name commits because temporary names are fixed length")
    void commitsMaximumLengthName(@NotNull @TempDir final Path directory) throws IOException {
        final String name = "x".repeat(249) + ".class";
        final Path out = directory.resolve("out");
        final CommitReport report = commitAndFinish(out, "job", name, new byte[]{1}, OutputKind.CLASS);
        assertAll(
                () -> assertThat(report.isSuccess()).isTrue(),
                () -> assertThat(Files.readAllBytes(out.resolve(name))).containsExactly(1),
                () -> assertNoTemps(out));
    }

    @Test
    @Tag("posix")
    @DisplayName("POSIX commit sets owner execute only for EXECUTABLE outputs")
    void setsExecutablePermission(@NotNull @TempDir final Path directory) throws IOException {
        Assumptions.assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"),
                "the default file system has no POSIX permission view");
        final Path out = directory.resolve("out");
        try (OutputTarget target = OutputTarget.directory(out);
                OutputTarget.Transaction transaction = target.begin("job")) {
            final OutputPath executable = OutputPath.of("run");
            final OutputPath classFile = OutputPath.of("Class.class");
            transaction.write(executable, new byte[]{1});
            transaction.kind(executable, OutputKind.EXECUTABLE);
            transaction.write(classFile, new byte[]{1});
            transaction.kind(classFile, OutputKind.CLASS);
            transaction.commit();
            target.finish();
        }

        assertAll(
                () -> assertThat(Files.getPosixFilePermissions(out.resolve("run")))
                        .contains(PosixFilePermission.OWNER_EXECUTE),
                () -> assertThat(Files.getPosixFilePermissions(out.resolve("Class.class")))
                        .doesNotContain(PosixFilePermission.OWNER_EXECUTE));
    }

    @Test
    @Tag("posix")
    @DisplayName("owner execute can be added to an empty POSIX permission set")
    void addsExecuteToPermissionlessFile(@NotNull @TempDir final Path directory) throws IOException {
        Assumptions.assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"),
                "the default file system has no POSIX permission view");
        final Path file = Files.write(directory.resolve("run"), new byte[]{1});
        Files.setPosixFilePermissions(file, Set.of());

        AtomicFiles.addOwnerExecute(file);

        assertThat(Files.getPosixFilePermissions(file))
                .containsExactly(PosixFilePermission.OWNER_EXECUTE);
    }

    @Test
    @Tag("posix")
    @DisplayName("POSIX unchanged executable content repairs a missing owner execute bit")
    void repairsExecutablePermission(@NotNull @TempDir final Path directory) throws IOException {
        Assumptions.assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"),
                "the default file system has no POSIX permission view");
        final Path out = directory.resolve("out");
        commitAndFinish(out, "job", "run", new byte[]{1}, OutputKind.EXECUTABLE);
        final Path run = out.resolve("run");
        final Set<PosixFilePermission> permissions = Files.getPosixFilePermissions(run);
        permissions.remove(PosixFilePermission.OWNER_EXECUTE);
        Files.setPosixFilePermissions(run, permissions);

        final CommitReport report = commitAndFinish(out, "job", "run", new byte[]{1}, OutputKind.EXECUTABLE);

        assertAll(
                () -> assertThat(report.unchanged()).containsExactly(OutputPath.of("run")),
                () -> assertThat(Files.getPosixFilePermissions(run))
                        .contains(PosixFilePermission.OWNER_EXECUTE));
    }

    @Test
    @DisplayName("finish removes only stale recorded files and retains unrelated files")
    void removesStaleOutputs(@NotNull @TempDir final Path directory) throws IOException {
        final Path out = directory.resolve("out");
        try (OutputTarget target = OutputTarget.directory(out)) {
            try (OutputTarget.Transaction transaction = target.begin("first")) {
                transaction.write(OutputPath.of("a.class"), new byte[]{1});
                transaction.write(OutputPath.of("b.class"), new byte[]{2});
                transaction.commit();
            }
            target.finish();
        }
        Files.writeString(out.resolve("README"), "keep");

        final CleanupReport cleanup;
        try (OutputTarget target = OutputTarget.directory(out)) {
            try (OutputTarget.Transaction transaction = target.begin("second")) {
                transaction.write(OutputPath.of("a.class"), new byte[]{1});
                transaction.commit();
            }
            cleanup = target.finish();
        }

        assertAll(
                () -> assertThat(cleanup.removed()).containsExactly(OutputPath.of("b.class")),
                () -> assertThat(out.resolve("b.class")).doesNotExist(),
                () -> assertThat(out.resolve("README")).exists());
    }

    @Test
    @DisplayName("a failed stale deletion stays journaled and is retried by the next build")
    void retriesStaleOutputAfterFailedDeletion(@NotNull @TempDir final Path directory) throws IOException {
        final Path out = directory.resolve("out");
        try (OutputTarget target = OutputTarget.directory(out)) {
            try (OutputTarget.Transaction transaction = target.begin("first-a")) {
                transaction.write(OutputPath.of("a.class"), new byte[]{1});
                transaction.commit();
            }
            try (OutputTarget.Transaction transaction = target.begin("first-b")) {
                transaction.write(OutputPath.of("sub/b.class"), new byte[]{2});
                transaction.commit();
            }
            target.finish();
        }
        Files.delete(out.resolve("sub/b.class"));
        Files.createDirectory(out.resolve("sub/b.class"));

        final CleanupReport failedCleanup;
        try (OutputTarget target = OutputTarget.directory(out);
                OutputTarget.Transaction transaction = target.begin("second")) {
            transaction.write(OutputPath.of("a.class"), new byte[]{1});
            transaction.commit();
            failedCleanup = target.finish();
        }
        Files.delete(out.resolve("sub/b.class"));
        Files.write(out.resolve("sub/b.class"), new byte[]{2});

        final CleanupReport retryCleanup;
        try (OutputTarget target = OutputTarget.directory(out);
                OutputTarget.Transaction transaction = target.begin("third")) {
            transaction.write(OutputPath.of("a.class"), new byte[]{1});
            transaction.commit();
            retryCleanup = target.finish();
        }

        assertAll(
                () -> assertThat(messages(failedCleanup.problems())).containsExactly(
                        "cannot remove stale output sub/b.class: it is a directory"),
                () -> assertThat(retryCleanup.removed()).containsExactly(OutputPath.of("sub/b.class")),
                () -> assertThat(out.resolve("sub/b.class")).doesNotExist());
    }

    @Test
    @DisplayName("finish removes earlier output whose current transaction was closed without commit")
    void removesOutputOfDiscardedTransaction(@NotNull @TempDir final Path directory) throws IOException {
        final Path out = directory.resolve("out");
        commitAndFinish(out, "first", "failed.class", new byte[]{1}, OutputKind.CLASS);

        final CleanupReport cleanup;
        try (OutputTarget target = OutputTarget.directory(out)) {
            try (OutputTarget.Transaction transaction = target.begin("second")) {
                transaction.write(OutputPath.of("failed.class"), new byte[]{2});
            }
            cleanup = target.finish();
        }

        assertAll(
                () -> assertThat(cleanup.removed()).containsExactly(OutputPath.of("failed.class")),
                () -> assertThat(out.resolve("failed.class")).doesNotExist());
    }

    @Test
    @DisplayName("stale cleanup protects a committed path with the same portable case fold")
    void protectsCaseVariant(@NotNull @TempDir final Path directory) throws IOException {
        final Path out = directory.resolve("out");
        commitAndFinish(out, "first", "Foo.class", new byte[]{1}, OutputKind.CLASS);

        final CleanupReport cleanup;
        try (OutputTarget target = OutputTarget.directory(out)) {
            try (OutputTarget.Transaction transaction = target.begin("second")) {
                transaction.write(OutputPath.of("foo.class"), new byte[]{2});
                transaction.commit();
            }
            cleanup = target.finish();
        }

        assertAll(
                () -> assertThat(cleanup.removed()).isEmpty(),
                () -> assertThat(out.resolve("Foo.class")).exists(),
                () -> assertThat(out.resolve("foo.class")).exists());

        // On a file system that ignores case both names are one file, which is removed once.
        final List<OutputPath> expected = Files.isSameFile(out.resolve("Foo.class"), out.resolve("foo.class"))
                ? List.of(OutputPath.of("Foo.class"))
                : List.of(OutputPath.of("Foo.class"), OutputPath.of("foo.class"));
        final CleanupReport retryCleanup;
        try (OutputTarget target = OutputTarget.directory(out)) {
            retryCleanup = target.finish();
        }

        assertAll(
                () -> assertThat(retryCleanup.removed()).containsExactlyElementsOf(expected),
                () -> assertThat(out.resolve("Foo.class")).doesNotExist(),
                () -> assertThat(out.resolve("foo.class")).doesNotExist());
    }

    @Test
    @DisplayName("a journal from a build closed without finish is cleaned by the next build")
    void cleansInterruptedRunFromJournal(@NotNull @TempDir final Path directory) throws IOException {
        final Path out = directory.resolve("out");
        final OutputTarget interrupted = OutputTarget.directory(out);
        try (OutputTarget.Transaction transaction = interrupted.begin("first")) {
            transaction.write(OutputPath.of("n.class"), new byte[]{1});
            transaction.commit();
        }
        interrupted.close();
        Files.write(out.resolve(".aether-nodes/outputs.journal"), new byte[]{'\"', (byte) 0xc3},
                StandardOpenOption.APPEND);

        final CleanupReport cleanup;
        try (OutputTarget target = OutputTarget.directory(out)) {
            cleanup = target.finish();
        }

        assertAll(
                () -> assertThat(cleanup.removed()).containsExactly(OutputPath.of("n.class")),
                () -> assertThat(out.resolve("n.class")).doesNotExist(),
                () -> assertThat(out.resolve(".aether-nodes/outputs.journal")).doesNotExist());
    }

    @Test
    @DisplayName("finish replaces an unreadable journal with recovered metadata")
    void recoversUnreadableJournal(@NotNull @TempDir final Path directory) throws IOException {
        final Path journal = Files.createDirectories(directory.resolve("out/.aether-nodes/outputs.journal"));

        final CleanupReport cleanup;
        try (OutputTarget target = OutputTarget.directory(directory.resolve("out"))) {
            cleanup = target.finish();
        }

        assertAll(
                () -> assertThat(messages(cleanup.problems())).containsExactly(
                        "output manifest .aether-nodes/outputs.journal is unreadable"),
                () -> assertThat(journal).doesNotExist());
    }

    @Test
    @DisplayName("a tampered traversal path invalidates the manifest and never deletes outside the root")
    void rejectsTamperedManifest(@NotNull @TempDir final Path directory) throws IOException {
        final Path out = Files.createDirectories(directory.resolve("out/.aether-nodes"));
        final Path victim = directory.resolve("victim");
        Files.writeString(victim, "safe");
        Files.writeString(out.resolve("outputs.json"),
                "{\"version\":1,\"outputs\":{\"../victim\":{}}}\n", StandardCharsets.UTF_8);

        final CleanupReport cleanup;
        try (OutputTarget target = OutputTarget.directory(directory.resolve("out"))) {
            cleanup = target.finish();
        }

        assertAll(
                () -> assertThat(messages(cleanup.problems())).containsExactly(
                        "output manifest .aether-nodes/outputs.json is unreadable"),
                () -> assertThat(victim).exists());
    }

    @Test
    @DisplayName("stale cleanup refuses to traverse a parent symbolic link")
    void protectsSymlinkParent(@NotNull @TempDir final Path directory) throws IOException {
        final Path out = Files.createDirectories(directory.resolve("out/.aether-nodes"));
        final Path outside = Files.createDirectory(directory.resolve("outside"));
        Files.writeString(outside.resolve("x"), "safe");
        assumeSymlink(directory.resolve("out/a"), outside);
        Files.writeString(out.resolve("outputs.json"),
                "{\"version\":1,\"outputs\":{\"a/x\":{}}}\n", StandardCharsets.UTF_8);

        final CleanupReport cleanup;
        try (OutputTarget target = OutputTarget.directory(directory.resolve("out"))) {
            cleanup = target.finish();
        }

        assertAll(
                () -> assertThat(messages(cleanup.problems())).containsExactly(
                        "cannot remove stale output a/x: a parent directory is a symbolic link"),
                () -> assertThat(outside.resolve("x")).exists());
    }

    @Test
    @Tag("windows")
    @EnabledOnOs(OS.WINDOWS)
    @DisplayName("Windows stale cleanup reports an invalid recorded path without throwing")
    void reportsInvalidWindowsStalePath(@NotNull @TempDir final Path directory) throws IOException {
        final Path metadata = Files.createDirectories(directory.resolve("out/.aether-nodes"));
        Files.writeString(metadata.resolve("outputs.json"),
                "{\"version\":1,\"outputs\":{\"a:b\":{}}}\n", StandardCharsets.UTF_8);

        final CleanupReport cleanup;
        try (OutputTarget target = OutputTarget.directory(directory.resolve("out"))) {
            cleanup = target.finish();
        }

        assertThat(messages(cleanup.problems())).containsExactly(
                "cannot remove stale output a:b: the path is not valid on this file system");
    }

    @Test
    @Tag("windows")
    @EnabledOnOs(OS.WINDOWS)
    @DisplayName("on Windows a drive-relative output name neither writes nor deletes outside the output directory")
    void refusesDriveRelativeOutputs(@NotNull @TempDir final Path directory) throws IOException {
        final Path out = directory.resolve("out");
        final Path metadata = Files.createDirectories(out.resolve(".aether-nodes"));
        final Path outside = outsideFile();
        try {
            final String name = driveRelative(outside);
            final CommitReport report = commit(out, "job", name, new byte[]{1}, OutputKind.OTHER);
            final boolean journalWritten = Files.exists(metadata.resolve("outputs.journal"));
            Files.writeString(metadata.resolve("outputs.json"),
                    "{\"version\":1,\"outputs\":{\"" + name + "\":{}}}\n", StandardCharsets.UTF_8);
            final CleanupReport cleanup;
            try (OutputTarget target = OutputTarget.directory(out)) {
                cleanup = target.finish();
            }
            assertAll(
                    () -> assertThat(messages(report.problems())).containsExactly(
                            "cannot write output " + name + ": the path is not valid on this file system"),
                    () -> assertThat(report.written()).isEmpty(),
                    () -> assertThat(journalWritten).isFalse(),
                    () -> assertThat(messages(cleanup.problems())).containsExactly(
                            "cannot remove stale output " + name + ": the path is not valid on this file system"),
                    () -> assertThat(cleanup.removed()).isEmpty(),
                    () -> assertThat(outside).hasContent("safe"));
        } finally {
            Files.deleteIfExists(outside);
        }
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    @DisplayName("on Linux a colon after one letter is an ordinary output name that is written and cleaned up")
    void keepsColonNamesOnLinux(@NotNull @TempDir final Path directory) throws IOException {
        final Path out = directory.resolve("out");
        final CommitReport report;
        try (OutputTarget target = OutputTarget.directory(out);
                OutputTarget.Transaction transaction = target.begin("job")) {
            transaction.write(OutputPath.of("a:b"), new byte[]{1});
            report = transaction.commit();
            target.finish();
        }
        final boolean written = Files.exists(out.resolve("a:b"));
        final CleanupReport cleanup;
        try (OutputTarget target = OutputTarget.directory(out)) {
            cleanup = target.finish();
        }
        assertAll(
                () -> assertThat(report.written()).containsExactly(OutputPath.of("a:b")),
                () -> assertThat(written).isTrue(),
                () -> assertThat(cleanup.removed()).containsExactly(OutputPath.of("a:b")),
                () -> assertThat(out.resolve("a:b")).doesNotExist());
    }

    @Test
    @DisplayName("finish with no commits and no previous metadata creates no private directory")
    void emptyFinishCreatesNothing(@NotNull @TempDir final Path directory) {
        final Path out = directory.resolve("out");
        try (OutputTarget target = OutputTarget.directory(out)) {
            target.finish();
        }
        assertThat(out.resolve(".aether-nodes")).doesNotExist();
    }

    @Test
    @DisplayName("manifest bytes do not depend on commit order")
    void manifestIsDeterministic(@NotNull @TempDir final Path directory) throws IOException {
        final Path first = directory.resolve("first");
        final Path second = directory.resolve("second");
        commitTwo(first, true);
        commitTwo(second, false);
        assertThat(Files.readAllBytes(first.resolve(".aether-nodes/outputs.json")))
                .containsExactly(Files.readAllBytes(second.resolve(".aether-nodes/outputs.json")));
    }

    @Test
    @Timeout(60)
    @DisplayName("concurrent distinct commits serialize to complete output and manifest state")
    void serializesConcurrentCommits(@NotNull @TempDir final Path directory) throws InterruptedException {
        final Path out = directory.resolve("out");
        final OutputTarget target = OutputTarget.directory(out);
        final int threadCount = 8;
        final int perThread = 50;
        final CountDownLatch start = new CountDownLatch(1);
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final List<Thread> threads = new ArrayList<>();
        for (int threadIndex = 0; threadIndex < threadCount; threadIndex++) {
            final int id = threadIndex;
            final Thread thread = Thread.ofPlatform().unstarted(() -> {
                try {
                    if (!start.await(60, TimeUnit.SECONDS)) {
                        throw new AssertionError("start latch timed out");
                    }
                    for (int index = 0; index < perThread; index++) {
                        try (OutputTarget.Transaction transaction = target.begin("job-" + id)) {
                            transaction.write(OutputPath.of(id + "/" + index), new byte[]{(byte) id});
                            final CommitReport report = transaction.commit();
                            if (!report.isSuccess()) {
                                throw new AssertionError(report.problems().toString());
                            }
                        }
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
            assertThat(thread.isAlive()).as("worker ended before timeout").isFalse();
        }
        if (failure.get() != null) {
            throw new AssertionError(failure.get());
        }
        target.finish();
        target.close();
        try (java.util.stream.Stream<Path> paths = Files.walk(out)) {
            assertThat(paths.filter(Files::isRegularFile)).hasSize(threadCount * perThread + 1);
        } catch (final IOException failureValue) {
            throw new AssertionError(failureValue);
        }
    }

    @Test
    @Timeout(60)
    @DisplayName("concurrent overlapping commits produce exactly one duplicate per path")
    void serializesOverlappingCommits(@NotNull @TempDir final Path directory) throws InterruptedException, IOException {
        final Path out = directory.resolve("out");
        final OutputTarget target = OutputTarget.directory(out);
        final int pathCount = 50;
        final CommitReport[][] reports = new CommitReport[2][pathCount];
        final CountDownLatch start = new CountDownLatch(1);
        final CountDownLatch done = new CountDownLatch(2);
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final List<Thread> threads = new ArrayList<>();
        for (int threadIndex = 0; threadIndex < 2; threadIndex++) {
            final int id = threadIndex;
            final Thread thread = Thread.ofPlatform().unstarted(() -> {
                try {
                    if (!start.await(60, TimeUnit.SECONDS)) {
                        throw new AssertionError("start latch timed out");
                    }
                    for (int index = 0; index < pathCount; index++) {
                        try (OutputTarget.Transaction transaction = target.begin("job-" + id)) {
                            transaction.write(OutputPath.of("shared/" + index), new byte[]{(byte) id});
                            reports[id][index] = transaction.commit();
                        }
                    }
                } catch (final Throwable thrown) {
                    failure.compareAndSet(null, thrown);
                } finally {
                    done.countDown();
                }
            });
            threads.add(thread);
            thread.start();
        }
        start.countDown();
        assertThat(done.await(60, TimeUnit.SECONDS)).as("all workers ended before timeout").isTrue();
        for (final Thread thread : threads) {
            thread.join(100L);
            assertThat(thread.isAlive()).as("worker ended before timeout").isFalse();
        }
        if (failure.get() != null) {
            throw new AssertionError(failure.get());
        }
        target.finish();
        target.close();

        int duplicateCount = 0;
        for (int index = 0; index < pathCount; index++) {
            final boolean zeroWon = reports[0][index].isSuccess();
            final boolean oneWon = reports[1][index].isSuccess();
            assertThat(zeroWon).isNotEqualTo(oneWon);
            final int winner = zeroWon ? 0 : 1;
            final int loser = 1 - winner;
            final List<String> problems = messages(reports[loser][index].problems());
            assertThat(problems).containsExactly(
                    "jobs `job-" + winner + "` and `job-" + loser + "` both produce shared/" + index);
            duplicateCount += problems.size();
            assertThat(Files.readAllBytes(out.resolve("shared/" + index))).containsExactly((byte) winner);
        }
        assertThat(duplicateCount).isEqualTo(pathCount);
    }

    /**
     * Creates a file outside every output directory and names it relative to the current directory of its drive.
     *
     * @return file that must survive
     * @throws IOException if the file cannot be created
     */
    @NotNull
    private static Path outsideFile() throws IOException {
        final Path folder = Files.createDirectories(Path.of("target").toAbsolutePath());
        return Files.writeString(Files.createTempFile(folder, "outside-", ".class"), "safe", StandardCharsets.UTF_8);
    }

    /**
     * Returns the drive-relative Windows name of an outside file.
     *
     * @param outside file created by {@link #outsideFile()}
     * @return name such as {@code D:target/outside-1.class}
     */
    @NotNull
    private static String driveRelative(@NotNull final Path outside) {
        return outside.toString().substring(0, 2) + "target/" + outside.getFileName();
    }

    /**
     * Commits one path without finishing so tests can inspect the report or interrupted state.
     *
     * @param out output root
     * @param job job id
     * @param path output path text
     * @param bytes output bytes
     * @param kind output kind
     * @return commit report
     */
    @NotNull
    private static CommitReport commit(@NotNull final Path out,
            @NotNull final String job,
            @NotNull final String path,
            @NotNull final byte @NotNull [] bytes,
            @NotNull final OutputKind kind) {
        final OutputTarget target = OutputTarget.directory(out);
        try (OutputTarget.Transaction transaction = target.begin(job)) {
            final OutputPath outputPath = OutputPath.of(path);
            transaction.write(outputPath, bytes);
            transaction.kind(outputPath, kind);
            final CommitReport report = transaction.commit();
            target.close();
            return report;
        }
    }

    /**
     * Commits and finishes one path.
     *
     * @param out output root
     * @param job job id
     * @param path output path text
     * @param bytes output bytes
     * @param kind output kind
     * @return commit report
     */
    @NotNull
    private static CommitReport commitAndFinish(@NotNull final Path out,
            @NotNull final String job,
            @NotNull final String path,
            @NotNull final byte @NotNull [] bytes,
            @NotNull final OutputKind kind) {
        try (OutputTarget target = OutputTarget.directory(out);
                OutputTarget.Transaction transaction = target.begin(job)) {
            final OutputPath outputPath = OutputPath.of(path);
            transaction.write(outputPath, bytes);
            transaction.kind(outputPath, kind);
            final CommitReport report = transaction.commit();
            target.finish();
            return report;
        }
    }

    /**
     * Writes the same two path/job pairs in either transaction order.
     *
     * @param out output root
     * @param forward whether path {@code a} commits first
     */
    private static void commitTwo(@NotNull final Path out, final boolean forward) {
        try (OutputTarget target = OutputTarget.directory(out)) {
            final String[] paths = forward ? new String[]{"a", "b"} : new String[]{"b", "a"};
            for (final String path : paths) {
                try (OutputTarget.Transaction transaction = target.begin("job-" + path)) {
                    transaction.write(OutputPath.of(path), new byte[]{(byte) path.charAt(0)});
                    transaction.commit();
                }
            }
            target.finish();
        }
    }

    /**
     * Returns plain diagnostic messages.
     *
     * @param diagnostics diagnostics to render
     * @return ordered messages
     */
    @NotNull
    private static List<String> messages(
            @NotNull final de.splatgames.aether.nodes.diagnostic.DiagnosticList diagnostics) {
        return diagnostics.all().stream().map(diagnostic -> diagnostic.message().toPlainString()).toList();
    }

    /**
     * Asserts that no fixed-prefix temporary file remains anywhere below a target.
     *
     * @param root output root
     */
    private static void assertNoTemps(@NotNull final Path root) {
        try (java.util.stream.Stream<Path> paths = Files.walk(root)) {
            assertThat(paths.map(path -> path.getFileName().toString()))
                    .noneMatch(name -> name.startsWith(".aether-nodes-") && name.endsWith(".tmp"));
        } catch (final IOException failure) {
            throw new AssertionError(failure);
        }
    }

    /**
     * Creates a symbolic link or aborts when the provider forbids links.
     *
     * @param link link path
     * @param target link target
     */
    private static void assumeSymlink(@NotNull final Path link, @NotNull final Path target) {
        try {
            Files.createSymbolicLink(link, target);
        } catch (final UnsupportedOperationException | FileSystemException failure) {
            Assumptions.assumeTrue(false, "symbolic links unavailable: " + failure.getMessage());
        } catch (final IOException failure) {
            throw new AssertionError(failure);
        }
    }
}
