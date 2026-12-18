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

package de.splatgames.aether.nodes.driver.input;

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.Cancellation;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deterministic source scanning, diagnostics, limits, links, and immutable configuration copies.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class InputScannerTest {

    /**
     * Seconds a child utility gets to start, create one fixture and exit before being treated as hung.
     */
    private static final long CHILD_PROCESS_SECONDS = 30L;

    @Test
    @DisplayName("directory operands produce sorted units and directory-only root numbering")
    void scansOperandsInRootOrder(@NotNull @TempDir final Path directory) throws IOException {
        Files.writeString(directory.resolve("a.calc"), "a");
        Files.writeString(directory.resolve("b.calc"), "b");
        Files.createDirectories(directory.resolve("src"));
        Files.writeString(directory.resolve("src/z.calc"), "z");
        Files.createDirectories(directory.resolve("lib"));
        Files.writeString(directory.resolve("lib/x.calc"), "x");

        final ScanResult result = InputScanner.extensions(".calc").scan(
                List.of(Path.of("a.calc"), Path.of("src"), Path.of("b.calc"), Path.of("lib")),
                directory);

        assertAll(
                () -> assertThat(result.roots()).extracting(SourceRoot::id).containsExactly(".", "r0", "r1"),
                () -> assertThat(wires(result)).containsExactly(
                        ".:a.calc", ".:b.calc", "r0:z.calc", "r1:x.calc"),
                () -> assertThat(result.diagnostics().isEmpty()).isTrue());
    }

    @Test
    @DisplayName("normalized duplicate explicit files are retained once")
    void deduplicatesExplicitFiles(@NotNull @TempDir final Path directory) throws IOException {
        Files.createDirectories(directory.resolve("src"));
        Files.writeString(directory.resolve("src/a.calc"), "a");

        final ScanResult result = InputScanner.extensions(".calc").scan(
                List.of(Path.of("src/./a.calc"), Path.of("src/../src/a.calc")), directory);

        assertAll(
                () -> assertThat(wires(result)).containsExactly(".:src/a.calc"),
                () -> assertThat(result.diagnostics().isEmpty()).isTrue());
    }

    @Test
    @DisplayName("an existing explicit file outside the working directory reports AN0824")
    void reportsOutsideExplicitFile(@NotNull @TempDir final Path directory) throws IOException {
        final Path working = Files.createDirectory(directory.resolve("work"));
        Files.writeString(directory.resolve("outside.calc"), "x");

        final ScanResult result = InputScanner.extensions(".calc").scan(
                List.of(Path.of("../outside.calc")), working);

        assertAll(
                () -> assertThat(result.roots()).extracting(SourceRoot::id).containsExactly("."),
                () -> assertThat(result.units()).isEmpty(),
                () -> assertThat(messages(result)).containsExactly(
                        "path " + Path.of("../outside.calc") + " is outside the source root `.`"));
    }

    @Test
    @DisplayName("overlapping roots report the later duplicate and retain the first root")
    void reportsOverlappingRoots(@NotNull @TempDir final Path directory) throws IOException {
        Files.createDirectories(directory.resolve("src/sub"));
        Files.writeString(directory.resolve("src/sub/a.calc"), "a");

        final ScanResult result = InputScanner.extensions(".calc").scan(
                List.of(Path.of("src"), Path.of("src/sub")), directory);

        assertAll(
                () -> assertThat(wires(result)).containsExactly("r0:sub/a.calc"),
                () -> assertThat(messages(result)).containsExactly(
                        "file " + Path.of("src/sub/a.calc") + " is found in roots `r0` and `r1`"));
    }

    @Test
    @DisplayName("explicit files bypass extension filters")
    void explicitFilesBypassGlobs(@NotNull @TempDir final Path directory) throws IOException {
        Files.writeString(directory.resolve("notes.txt"), "notes");
        final ScanResult result = InputScanner.extensions(".calc").scan(
                List.of(Path.of("notes.txt")), directory);
        assertThat(wires(result)).containsExactly(".:notes.txt");
    }

    @Test
    @DisplayName("directory symbolic links are skipped while regular-file links retain their link path")
    void handlesSymbolicLinks(@NotNull @TempDir final Path directory) throws IOException {
        final Path src = Files.createDirectory(directory.resolve("src"));
        final Path other = Files.createDirectory(directory.resolve("other"));
        Files.writeString(other.resolve("target.calc"), "x");
        assumeSymlink(src.resolve("linked-dir"), other);
        assumeSymlink(src.resolve("link.calc"), Path.of("../other/target.calc"));

        final ScanResult result = InputScanner.extensions(".calc").scan(List.of(Path.of("src")), directory);

        assertAll(
                () -> assertThat(wires(result)).containsExactly("r0:link.calc"),
                () -> assertThat(messages(result)).containsExactly(
                        "skipped symbolic link to directory " + Path.of("src/linked-dir")));
    }

    @Test
    @DisplayName("directory links back to an ancestor are skipped without traversing a loop")
    void skipsAncestorDirectoryLinks(@NotNull @TempDir final Path directory) throws IOException {
        final Path src = Files.createDirectories(directory.resolve("src/sub"));
        assumeSymlink(src.resolve("loop"), Path.of(".."));

        final ScanResult result = InputScanner.extensions(".calc").scan(List.of(Path.of("src")), directory);

        assertAll(
                () -> assertThat(result.units()).isEmpty(),
                () -> assertThat(messages(result)).containsExactly(
                        "skipped symbolic link to directory " + Path.of("src/sub/loop")));
    }

    @Test
    @DisplayName("selected dangling links report a failure while excluded dotfile links stay silent")
    void handlesDanglingLinks(@NotNull @TempDir final Path directory) throws IOException {
        final Path src = Files.createDirectory(directory.resolve("src"));
        assumeSymlink(src.resolve("gone.calc"), Path.of("nowhere"));
        assumeSymlink(src.resolve(".#x.calc"), Path.of("nowhere"));

        final ScanResult result = InputScanner.extensions(".calc").scan(List.of(Path.of("src")), directory);

        assertThat(messages(result)).containsExactly(
                "cannot read " + Path.of("src/gone.calc") + ": broken symbolic link");
    }

    @Test
    @DisplayName("unselected unreadable symbolic links stay silent")
    void ignoresUnselectedUnreadableLinks(@NotNull @TempDir final Path directory) throws IOException {
        final Path src = Files.createDirectory(directory.resolve("src"));
        assumeSymlink(src.resolve("loop.x"), Path.of("loop.x"));

        final ScanResult result = InputScanner.extensions(".calc").scan(List.of(Path.of("src")), directory);

        assertAll(
                () -> assertThat(result.units()).isEmpty(),
                () -> assertThat(result.diagnostics().isEmpty()).isTrue());
    }

    @Test
    @DisplayName("missing and unsupported operands retain their written paths")
    void reportsMissingOperand(@NotNull @TempDir final Path directory) {
        final ScanResult result = InputScanner.extensions(".calc").scan(
                List.of(Path.of("missing.calc")), directory);
        assertThat(messages(result)).containsExactly("input missing.calc does not exist");
    }

    @Test
    @DisplayName("the unit limit accepts exactly the limit and reports the first unit beyond it")
    void enforcesUnitLimit(@NotNull @TempDir final Path directory) throws IOException {
        final Path src = Files.createDirectory(directory.resolve("src"));
        for (int index = 0; index < 5; index++) {
            Files.writeString(src.resolve(index + ".calc"), "x");
        }

        final ScanResult limited = InputScanner.extensions(".calc").withMaxUnits(3)
                .scan(List.of(Path.of("src")), directory);
        final ScanResult exact = InputScanner.extensions(".calc").withMaxUnits(5)
                .scan(List.of(Path.of("src")), directory);

        assertAll(
                () -> assertThat(wires(limited)).containsExactly("r0:0.calc", "r0:1.calc", "r0:2.calc"),
                () -> assertThat(messages(limited)).containsExactly("more than 3 input units were found"),
                () -> assertThat(wires(exact)).hasSize(5),
                () -> assertThat(exact.diagnostics().isEmpty()).isTrue());
    }

    @Test
    @DisplayName("the unit limit retains candidates in deterministic depth-first walk order")
    void limitsInDepthFirstWalkOrder(@NotNull @TempDir final Path directory) throws IOException {
        final Path src = Files.createDirectory(directory.resolve("src"));
        Files.createDirectory(src.resolve("a"));
        Files.writeString(src.resolve("a/b.calc"), "x");
        Files.writeString(src.resolve("a.calc"), "x");

        final ScanResult result = InputScanner.extensions(".calc").withMaxUnits(1)
                .scan(List.of(Path.of("src")), directory);

        assertAll(
                () -> assertThat(wires(result)).containsExactly("r0:a/b.calc"),
                () -> assertThat(messages(result)).containsExactly("more than 1 input units were found"));
    }

    @Test
    @DisplayName("invalid include and exclude patterns are reported before file-system access")
    void reportsAllInvalidPatternsBeforeIo() {
        final InputScanner scanner = InputScanner.globs(List.of("src/[a"), List.of("{x"));
        final ScanResult result = scanner.scan(List.of(Path.of("does-not-exist")), Path.of("."));
        assertAll(
                () -> assertThat(result.roots()).isEmpty(),
                () -> assertThat(result.units()).isEmpty(),
                () -> assertThat(messages(result)).containsExactly(
                        "invalid glob `src/[a`: a character class is not closed",
                        "invalid glob `{x`: a brace is not closed"));
    }

    @Test
    @DisplayName("cancellation requested before scanning propagates immediately")
    void propagatesImmediateCancellation(@NotNull @TempDir final Path directory) {
        assertThatThrownBy(() -> InputScanner.extensions(".calc").scan(
                List.of(Path.of("missing")), directory, () -> true))
                .isInstanceOf(CancelledException.class);
    }

    @Test
    @DisplayName("cancellation during a large directory walk propagates without a partial result")
    void propagatesMidWalkCancellation(@NotNull @TempDir final Path directory) throws IOException {
        final Path src = Files.createDirectory(directory.resolve("src"));
        for (int index = 0; index < 1_000; index++) {
            Files.writeString(src.resolve(String.format("%04d.calc", index)), "x");
        }
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> polls.incrementAndGet() >= 6;
        assertThatThrownBy(() -> InputScanner.extensions(".calc").scan(
                List.of(Path.of("src")), directory, cancellation))
                .isInstanceOf(CancelledException.class);
    }

    @Test
    @DisplayName("dot directories are selected only when glob options allow them")
    void appliesDotfileOptions(@NotNull @TempDir final Path directory) throws IOException {
        Files.createDirectories(directory.resolve("src/.git"));
        Files.writeString(directory.resolve("src/.git/x.calc"), "x");
        final InputScanner scanner = InputScanner.extensions(".calc");
        final ScanResult defaults = scanner.scan(List.of(Path.of("src")), directory);
        final ScanResult dotfiles = scanner.withGlobOptions(new GlobOptions(false, true))
                .scan(List.of(Path.of("src")), directory);
        assertAll(
                () -> assertThat(defaults.units()).isEmpty(),
                () -> assertThat(wires(dotfiles)).containsExactly("r0:.git/x.calc"));
    }

    @Test
    @DisplayName("backslashes in Linux file names report AN0828 after glob selection")
    void reportsBackslashFileName(@NotNull @TempDir final Path directory) throws IOException {
        Assumptions.assumeTrue(System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("linux"),
                "Linux permits a backslash in one file-name segment");
        final Path src = Files.createDirectory(directory.resolve("src"));
        Files.writeString(src.resolve("a\\b.calc"), "x");

        final ScanResult result = InputScanner.extensions(".calc").scan(List.of(Path.of("src")), directory);

        assertThat(messages(result)).containsExactly("file src/a\\b.calc cannot identify a unit: backslash");
    }

    @Test
    @Tag("posix")
    @DisplayName("a Linux file name with invalid UTF-8 bytes reports AN0828")
    void reportsUnrepresentableFileName(@NotNull @TempDir final Path directory)
            throws IOException, InterruptedException {
        Assumptions.assumeTrue(System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("linux"),
                "the test requires Linux byte-preserving file names");
        final Path src = Files.createDirectory(directory.resolve("src"));
        final Process process;
        try {
            process = new ProcessBuilder("sh", "-c", "touch \"$(printf 'bad\\377.calc')\"")
                    .directory(src.toFile())
                    .start();
        } catch (final IOException failure) {
            Assumptions.assumeTrue(false, "sh is unavailable: " + failure.getMessage());
            return;
        }
        assertSuccessfulChild(process, "touch");
        try (java.util.stream.Stream<Path> entries = Files.list(src)) {
            Assumptions.assumeTrue(entries.anyMatch(path -> path.getFileName().toString().contains("�")),
                    "the provider did not decode invalid bytes with the replacement character");
        }

        final ScanResult result = InputScanner.extensions(".calc").scan(List.of(Path.of("src")), directory);

        assertThat(messages(result)).containsExactly(
                "file src/bad�.calc cannot identify a unit: the name is not representable in the file-name encoding");
    }

    @Test
    @Tag("posix")
    @DisplayName("a FIFO operand reports AN0821 instead of blocking")
    void reportsFifoOperand(@NotNull @TempDir final Path directory)
            throws IOException, InterruptedException {
        Assumptions.assumeTrue(System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("linux"),
                "the test requires Linux FIFOs");
        final Process process;
        try {
            process = new ProcessBuilder("mkfifo", "pipe.calc")
                    .directory(directory.toFile())
                    .start();
        } catch (final IOException failure) {
            Assumptions.assumeTrue(false, "mkfifo is unavailable: " + failure.getMessage());
            return;
        }
        assertSuccessfulChild(process, "mkfifo");

        final ScanResult result = InputScanner.extensions(".calc").scan(
                List.of(Path.of("pipe.calc")), directory);

        assertThat(messages(result)).containsExactly(
                "input pipe.calc is neither a regular file nor a directory");
    }

    @Test
    @Tag("posix")
    @DisplayName("an unreadable directory reports AN0826 and scanning continues with siblings")
    void reportsUnreadableDirectory(@NotNull @TempDir final Path directory) throws IOException {
        Assumptions.assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"),
                "the default file system has no POSIX permission view");
        final Path src = Files.createDirectory(directory.resolve("src"));
        final Path blocked = Files.createDirectory(src.resolve("blocked"));
        Files.writeString(blocked.resolve("hidden.calc"), "hidden");
        Files.writeString(src.resolve("visible.calc"), "visible");
        final Set<PosixFilePermission> original = Files.getPosixFilePermissions(blocked);
        final ScanResult result;
        Files.setPosixFilePermissions(blocked, Set.of());
        try {
            Assumptions.assumeFalse(Files.isReadable(blocked),
                    "the current account can read directories without permission bits");
            result = InputScanner.extensions(".calc").scan(List.of(Path.of("src")), directory);
        } finally {
            Files.setPosixFilePermissions(blocked, original);
        }

        assertAll(
                () -> assertThat(wires(result)).containsExactly("r0:visible.calc"),
                () -> assertThat(messages(result)).containsExactly("cannot read src/blocked: permission denied"));
    }

    @Test
    @DisplayName("scanRoots preserves declared ids and declaration ordering")
    void scansDeclaredRoots(@NotNull @TempDir final Path directory) throws IOException {
        final Path src = Files.createDirectory(directory.resolve("src"));
        final Path test = Files.createDirectory(directory.resolve("test"));
        Files.writeString(src.resolve("b.calc"), "b");
        Files.writeString(test.resolve("a.calc"), "a");
        final Glob glob = Glob.compile("**/*.calc").glob();
        final List<Glob> includes = List.of(java.util.Objects.requireNonNull(glob, "glob"));

        final ScanResult result = InputScanner.globs(List.of(), List.of()).scanRoots(
                List.of(
                        new SourceRoot("src", src, includes, List.of()),
                        new SourceRoot("test", test, includes, List.of())),
                Cancellation.NONE);

        assertAll(
                () -> assertThat(result.roots()).extracting(SourceRoot::id).containsExactly("src", "test"),
                () -> assertThat(wires(result)).containsExactly("src:b.calc", "test:a.calc"));
    }

    @Test
    @DisplayName("scanRoots rejects duplicate ids and diagnoses missing directories")
    void validatesDeclaredRoots(@NotNull @TempDir final Path directory) {
        final SourceRoot first = new SourceRoot("src", directory.resolve("a"), List.of(), List.of());
        final SourceRoot duplicate = new SourceRoot("src", directory.resolve("b"), List.of(), List.of());
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> InputScanner.extensions(".calc").scanRoots(
                                List.of(first, duplicate), Cancellation.NONE))
                        .withMessage("duplicate source root id \"src\""),
                () -> assertThat(messages(InputScanner.extensions(".calc").scanRoots(
                        List.of(first), Cancellation.NONE)))
                        .containsExactly("input " + first.directory() + " does not exist"));
    }

    @Test
    @DisplayName("scanRoots retains a regular-file declaration and reports AN0821")
    void reportsRegularFileRoot(@NotNull @TempDir final Path directory) throws IOException {
        final Path file = Files.writeString(directory.resolve("plain.calc"), "x");
        final SourceRoot root = new SourceRoot("src", file, List.of(), List.of());

        final ScanResult result = InputScanner.extensions(".calc").scanRoots(List.of(root), Cancellation.NONE);

        assertAll(
                () -> assertThat(result.roots()).containsExactly(root),
                () -> assertThat(result.units()).isEmpty(),
                () -> assertThat(messages(result)).containsExactly(
                        "input " + file + " is neither a regular file nor a directory"));
    }

    @Test
    @DisplayName("extensions escape glob metacharacters and validate extension syntax")
    void configuresExtensions() {
        final InputScanner scanner = InputScanner.extensions(".c++", ".[x]");
        assertAll(
                () -> assertThat(scanner.includes()).containsExactly("**/*.c++", "**/*.\\[x\\]"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(InputScanner::extensions)
                        .withMessage("at least one extension is required"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> InputScanner.extensions("calc"))
                        .withMessageContaining("extension \"calc\" is invalid"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> InputScanner.extensions(".x", null))
                        .withMessage("extensions[1]"));
    }

    @Test
    @DisplayName("configuration copies append without mutating the original")
    void copiesConfiguration() {
        final InputScanner original = InputScanner.globs(List.of("a"), List.of("b"));
        final InputScanner changed = original.withIncludes(List.of("c"))
                .withExcludes(List.of("d"))
                .withGlobOptions(new GlobOptions(true, true))
                .withMaxUnits(7);
        assertAll(
                () -> assertThat(original.includes()).containsExactly("a"),
                () -> assertThat(original.excludes()).containsExactly("b"),
                () -> assertThat(original.maxUnits()).isEqualTo(InputScanner.DEFAULT_MAX_UNITS),
                () -> assertThat(changed.includes()).containsExactly("a", "c"),
                () -> assertThat(changed.excludes()).containsExactly("b", "d"),
                () -> assertThat(changed.globOptions()).isEqualTo(new GlobOptions(true, true)),
                () -> assertThat(changed.maxUnits()).isEqualTo(7),
                () -> assertThat(changed.toString())
                        .isEqualTo("InputScanner[includes=2, excludes=2, maxUnits=7]"));
    }

    @Test
    @DisplayName("empty operands return an empty result")
    void handlesEmptyOperands(@NotNull @TempDir final Path directory) {
        final ScanResult result = InputScanner.extensions(".calc").scan(List.of(), directory);
        assertAll(
                () -> assertThat(result.roots()).isEmpty(),
                () -> assertThat(result.units()).isEmpty(),
                () -> assertThat(result.diagnostics().isEmpty()).isTrue());
    }

    @Test
    @DisplayName("configuration rejects invalid limits and null inputs")
    void rejectsInvalidConfiguration(@NotNull @TempDir final Path directory) {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> InputScanner.extensions(".calc").withMaxUnits(0))
                        .withMessage("max must be at least 1, found 0"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> InputScanner.globs(null, List.of()))
                        .withMessage("includes"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> InputScanner.extensions(".calc").scan(null, directory))
                        .withMessage("operands"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> InputScanner.extensions(".calc").scan(List.of(), null))
                        .withMessage("workingDirectory"));
    }

    /**
     * Awaits one fixture utility and forcibly reaps it if the ordinary bound expires.
     *
     * @param process started child utility
     * @param description short assertion description
     * @throws InterruptedException if interrupted while waiting
     */
    private static void assertSuccessfulChild(@NotNull final Process process,
            @NotNull final String description) throws InterruptedException {
        try {
            assertThat(process.waitFor(CHILD_PROCESS_SECONDS, TimeUnit.SECONDS))
                    .as("%s process ended within %s seconds", description, CHILD_PROCESS_SECONDS)
                    .isTrue();
            assertThat(process.exitValue()).as("%s process exit", description).isZero();
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
                assertThat(process.waitFor(60L, TimeUnit.SECONDS))
                        .as("destroyed %s process ended", description)
                        .isTrue();
            }
        }
    }

    /**
     * Creates a symbolic link or aborts the test when the provider forbids it.
     *
     * @param link link to create
     * @param target target stored in the link
     */
    private static void assumeSymlink(@NotNull final Path link, @NotNull final Path target) {
        try {
            Files.createSymbolicLink(link, target);
        } catch (final UnsupportedOperationException | FileSystemException failure) {
            Assumptions.assumeTrue(false, "symbolic links are unavailable: " + failure.getMessage());
        } catch (final IOException failure) {
            throw new AssertionError(failure);
        }
    }

    /**
     * Returns unit wire ids in result order.
     *
     * @param result scan result
     * @return immutable wire ids
     */
    @NotNull
    private static List<String> wires(@NotNull final ScanResult result) {
        return result.units().stream().map(unit -> unit.id().toWire()).toList();
    }

    /**
     * Returns diagnostic messages in result order.
     *
     * @param result scan result
     * @return immutable plain messages
     */
    @NotNull
    private static List<String> messages(@NotNull final ScanResult result) {
        return result.diagnostics().all().stream()
                .map(diagnostic -> diagnostic.message().toPlainString())
                .toList();
    }
}
