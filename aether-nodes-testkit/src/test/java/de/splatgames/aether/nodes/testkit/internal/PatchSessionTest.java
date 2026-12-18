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

package de.splatgames.aether.nodes.testkit.internal;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies source lookup, atomic writing, updater failure guards and concurrent multi-literal patches.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PatchSessionTest {

    @Test
    @DisplayName("findSource returns the first regular candidate in root order")
    void findsFirstSource(@TempDir @NotNull final Path temporary) throws IOException {
        final Path firstRoot = temporary.resolve("first");
        final Path secondRoot = temporary.resolve("second");
        final Path first = firstRoot.resolve("a/b/C.java");
        final Path second = secondRoot.resolve("a/b/C.java");
        Files.createDirectories(first.getParent());
        Files.createDirectories(second.getParent());
        Files.writeString(first, "first", StandardCharsets.UTF_8);
        Files.writeString(second, "second", StandardCharsets.UTF_8);

        assertThat(PatchSession.findSource(
                new CallSite("a.b.C", "C.java", 1),
                List.of(firstRoot, secondRoot)))
                .isEqualTo(first);
    }

    @Test
    @DisplayName("findSource reports ordered candidates and the source-root property")
    void reportsMissingSource(@TempDir @NotNull final Path temporary) {
        final Path firstRoot = temporary.resolve("first");
        final Path secondRoot = temporary.resolve("second");
        final Path first = firstRoot.resolve("a/b/C.java");
        final Path second = secondRoot.resolve("a/b/C.java");

        assertThatThrownBy(() -> PatchSession.findSource(
                new CallSite("a.b.C", "C.java", 4),
                List.of(firstRoot, secondRoot)))
                .isInstanceOf(AssertionError.class)
                .hasMessage("cannot update the inline snapshot at a/b/C.java:4: the source file was not found in "
                        + first + ", " + second + "; set the system property aether.expect.sourceRoots "
                        + "to the test source directory");
    }

    @Test
    @DisplayName("findSource rejects unknown and path-bearing source file names")
    void rejectsUnusableSourceMetadata() {
        assertAll(
                () -> assertThatThrownBy(() -> PatchSession.findSource(
                        new CallSite("a.C", null, -1),
                        List.of()))
                        .isInstanceOf(AssertionError.class)
                        .hasMessage("cannot update the inline snapshot at <unknown source>: the calling class a.C "
                                + "has no usable source file name or line number"),
                () -> assertThatThrownBy(() -> PatchSession.findSource(
                        new CallSite("a.C", "../C.java", 1),
                        List.of()))
                        .isInstanceOf(AssertionError.class)
                        .hasMessage("cannot update the inline snapshot at <unknown source>: the calling class a.C "
                                + "has no usable source file name or line number"));
    }

    @Test
    @DisplayName("writeAtomically creates parents, replaces UTF-8 content and leaves no temporary sibling")
    void writesAtomically(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = temporary.resolve("nested/value.txt");
        PatchSession.writeAtomically(file, "first");
        PatchSession.writeAtomically(file, "second ü");

        assertAll(
                () -> assertThat(Files.readAllBytes(file)).containsExactly(
                        's', 'e', 'c', 'o', 'n', 'd', ' ', (byte) 0xC3, (byte) 0xBC),
                () -> {
                    try (Stream<Path> entries = Files.list(file.getParent())) {
                        assertThat(entries.map(path -> path.getFileName().toString()))
                                .noneMatch(name -> name.endsWith(".tmp"));
                    }
                });
    }

    @Test
    @DisplayName("writeAtomically preserves existing POSIX permissions when the file store supports them")
    void preservesPosixPermissions(@TempDir @NotNull final Path temporary) throws IOException {
        final FileStore store = Files.getFileStore(temporary);
        Assumptions.assumeTrue(
                store.supportsFileAttributeView(PosixFileAttributeView.class),
                "the file store must support POSIX permissions");
        final Path file = temporary.resolve("value.txt");
        Files.writeString(file, "first", StandardCharsets.UTF_8);
        final Set<PosixFilePermission> permissions = Set.of(
                PosixFilePermission.OWNER_READ,
                PosixFilePermission.OWNER_WRITE,
                PosixFilePermission.GROUP_READ,
                PosixFilePermission.OTHERS_READ);
        Files.setPosixFilePermissions(file, permissions);

        PatchSession.writeAtomically(file, "second");

        assertThat(Files.getPosixFilePermissions(file)).isEqualTo(permissions);
    }

    @Test
    @DisplayName("update reports a line without an expectation")
    void updateReportsMissingCall(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = source(temporary, "class C {}\n");

        assertUpdateError(file, 1, "old", "new\n", "no call to expect( found on line 1");
    }

    @Test
    @DisplayName("update reports two expectation calls on one line")
    void updateReportsTwoCalls(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = source(temporary, "expect(\"old\"); expect(\"other\");\n");

        assertUpdateError(file, 1, "old", "new\n", "two expectations on one line cannot be updated");
    }

    @Test
    @DisplayName("update reports a non-literal expected value")
    void updateReportsNonLiteral(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = source(temporary, "expect(VALUE);\n");

        assertUpdateError(
                file,
                1,
                "old",
                "new\n",
                "the expected value is not a string literal or text block");
    }

    @Test
    @DisplayName("update reports a compound expected expression")
    void updateReportsCompoundLiteral(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = source(temporary, "expect(\"a\" + \"b\");\n");

        assertUpdateError(file, 1, "ab", "new\n", "the expected value is not a single literal");
    }

    @Test
    @DisplayName("update rejects a source literal that differs from the running expected value")
    void updateRejectsStaleCompiledValue(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = source(temporary, "expect(\"new\");\n");

        assertUpdateError(
                file,
                1,
                "old",
                "actual\n",
                "the literal in the source file does not evaluate to the expected value of the running test; "
                        + "recompile the tests");
        assertThat(Files.readString(file, StandardCharsets.UTF_8)).isEqualTo("expect(\"new\");\n");
    }

    @Test
    @DisplayName("updating one literal twice with different values fails and keeps the first update")
    void updateRejectsDifferentSecondValue(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = source(temporary, "expect(\"old\");\n");
        final CallSite site = new CallSite("sample.C", "C.java", 1);
        final PatchSession session = PatchSession.of(file);
        session.update(site, "old", "first\n");

        assertThatThrownBy(() -> session.update(site, "old", "second\n"))
                .isInstanceOf(AssertionError.class)
                .hasMessage("cannot update the inline snapshot at sample/C.java:1: "
                        + "the expectation was updated twice with different values");
        assertThat(Files.readString(file, StandardCharsets.UTF_8)).isEqualTo(
                "expect(\"\"\"\n    first\n    \"\"\");\n");
    }

    @Test
    @DisplayName("an outside source edit between two updates is detected and the second patch is discarded")
    void detectsExternalEdit(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = source(temporary, "expect(\"one\");\nexpect(\"two\");\nexpect(\"three\");\n");
        final PatchSession session = PatchSession.of(file);
        session.update(new CallSite("sample.C", "C.java", 1), "one", "ONE\n");
        final String afterFirstUpdate = Files.readString(file, StandardCharsets.UTF_8);
        Files.writeString(file, "// external\n", StandardCharsets.UTF_8, StandardOpenOption.APPEND);

        assertThatThrownBy(() -> session.update(
                new CallSite("sample.C", "C.java", 2),
                "two",
                "TWO\n"))
                .isInstanceOf(AssertionError.class)
                .hasMessage("cannot update the inline snapshot at sample/C.java:2: "
                        + "the source file changed on disk during the test run");
        assertThat(Files.readString(file, StandardCharsets.UTF_8)).isEqualTo(afterFirstUpdate + "// external\n");

        Files.writeString(file, afterFirstUpdate, StandardCharsets.UTF_8);
        session.update(new CallSite("sample.C", "C.java", 3), "three", "THREE\n");

        assertThat(Files.readString(file, StandardCharsets.UTF_8)).isEqualTo(
                "expect(\"\"\"\n    ONE\n    \"\"\");\n"
                        + "expect(\"two\");\n"
                        + "expect(\"\"\"\n    THREE\n    \"\"\");\n");
    }

    @Test
    @DisplayName("a failed write discards its patch so an identical retry writes it")
    void discardsPatchAfterFailedWrite(@TempDir @NotNull final Path temporary) throws IOException {
        final FileStore store = Files.getFileStore(temporary);
        Assumptions.assumeTrue(
                store.supportsFileAttributeView(PosixFileAttributeView.class),
                "the file store must support POSIX permissions");
        final Path directory = temporary.resolve("locked");
        Files.createDirectory(directory);
        final Path file = source(directory, "expect(\"one\");\nexpect(\"two\");\n");
        final CallSite first = new CallSite("sample.C", "C.java", 1);
        final CallSite second = new CallSite("sample.C", "C.java", 2);
        final PatchSession session = PatchSession.of(file);
        session.update(first, "one", "ONE\n");
        final Set<PosixFilePermission> permissions = Files.getPosixFilePermissions(directory);
        Files.setPosixFilePermissions(directory, Set.of(
                PosixFilePermission.OWNER_READ,
                PosixFilePermission.OWNER_EXECUTE,
                PosixFilePermission.GROUP_READ,
                PosixFilePermission.GROUP_EXECUTE,
                PosixFilePermission.OTHERS_READ,
                PosixFilePermission.OTHERS_EXECUTE));
        try {
            Assumptions.assumeFalse(
                    Files.isWritable(directory),
                    "the process must be unable to create a file in the read-only directory");
            assertThatThrownBy(() -> session.update(second, "two", "TWO\n"))
                    .isInstanceOf(UncheckedIOException.class);
        } finally {
            Files.setPosixFilePermissions(directory, permissions);
        }

        session.update(second, "two", "TWO\n");

        assertThat(Files.readString(file, StandardCharsets.UTF_8)).isEqualTo(
                "expect(\"\"\"\n    ONE\n    \"\"\");\n"
                        + "expect(\"\"\"\n    TWO\n    \"\"\");\n");
    }

    @Test
    @DisplayName("an invalid UTF-8 source file is rejected")
    void rejectsInvalidUtf8(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = temporary.resolve("C.java");
        Files.write(file, new byte[]{(byte) 0xC3, 0x28});

        assertUpdateError(file, 1, "", "new\n", "the source file is not valid UTF-8");
    }

    @Test
    @DisplayName("a source file one byte over the public size limit is rejected")
    void rejectsOversizedSource(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = temporary.resolve("C.java");
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            channel.position(PatchSession.MAX_SOURCE_BYTES);
            channel.write(ByteBuffer.wrap(new byte[]{0}));
        }

        assertAll(
                () -> assertThat(PatchSession.MAX_SOURCE_BYTES).isEqualTo(67_108_864L),
                () -> assertUpdateError(
                        file,
                        1,
                        "",
                        "new\n",
                        "the source file has 67108865 bytes, more than the limit of 67108864"));
    }

    @Test
    @DisplayName("two threads update separate literals against original offsets")
    void concurrentUpdatesPreserveBothPatches(@TempDir @NotNull final Path temporary) throws Exception {
        final String original = """
                class C {
                    void f() {
                        expect("one");
                        expect("two");
                    }
                }
                """;
        final Path file = source(temporary, original);
        final PatchSession session = PatchSession.of(file);
        final CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            final Future<?> first = executor.submit(() -> {
                await(start);
                session.update(new CallSite("sample.C", "C.java", 3), "one", "ONE\n");
            });
            final Future<?> second = executor.submit(() -> {
                await(start);
                session.update(new CallSite("sample.C", "C.java", 4), "two", "TWO\n");
            });
            start.countDown();
            first.get();
            second.get();
        }

        assertThat(Files.readString(file, StandardCharsets.UTF_8)).isEqualTo(
                "class C {\n"
                        + "    void f() {\n"
                        + "        expect(\"\"\"\n"
                        + "            ONE\n"
                        + "            \"\"\");\n"
                        + "        expect(\"\"\"\n"
                        + "            TWO\n"
                        + "            \"\"\");\n"
                        + "    }\n"
                        + "}\n");
    }

    @Test
    @DisplayName("public patch operations reject null reference arguments")
    void rejectsNulls(@TempDir @NotNull final Path temporary) {
        final Path file = temporary.resolve("C.java");
        final CallSite site = new CallSite("sample.C", "C.java", 1);
        final PatchSession session = PatchSession.of(file);
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> PatchSession.of(null))
                        .withMessage("file"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> PatchSession.findSource(null, List.of()))
                        .withMessage("site"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> PatchSession.findSource(site, null))
                        .withMessage("roots"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> PatchSession.writeAtomically(null, ""))
                        .withMessage("file"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> PatchSession.writeAtomically(file, null))
                        .withMessage("text"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> session.update(null, "", ""))
                        .withMessage("site"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> session.update(site, null, ""))
                        .withMessage("expected"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> session.update(site, "", null))
                        .withMessage("actual"));
    }

    /**
     * Creates the source path used by synthetic call sites.
     *
     * @param temporary test directory
     * @param text source contents
     * @return created source path
     * @throws IOException if writing fails
     */
    @NotNull
    private static Path source(@NotNull final Path temporary, @NotNull final String text) throws IOException {
        final Path file = temporary.resolve("C.java");
        Files.writeString(file, text, StandardCharsets.UTF_8);
        return file;
    }

    /**
     * Asserts one updater contract failure with the common synthetic-site prefix.
     *
     * @param file source file
     * @param line one-based call line
     * @param expected running expected value
     * @param actual normalized actual value
     * @param suffix expected failure suffix
     */
    private static void assertUpdateError(@NotNull final Path file,
            final int line,
            @NotNull final String expected,
            @NotNull final String actual,
            @NotNull final String suffix) {
        assertThatThrownBy(() -> PatchSession.of(file).update(
                new CallSite("sample.C", "C.java", line),
                expected,
                actual))
                .isInstanceOf(AssertionError.class)
                .hasMessage("cannot update the inline snapshot at sample/C.java:" + line + ": " + suffix);
    }

    /**
     * Awaits a deterministic concurrent start, preserving interruption as a test failure.
     *
     * @param latch start latch
     */
    private static void await(@NotNull final CountDownLatch latch) {
        try {
            latch.await();
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError("interrupted while awaiting concurrent update", exception);
        }
    }
}
