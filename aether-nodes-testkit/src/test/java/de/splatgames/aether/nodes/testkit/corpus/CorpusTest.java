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

package de.splatgames.aether.nodes.testkit.corpus;

import de.splatgames.aether.nodes.testkit.ExpectMode;
import de.splatgames.aether.nodes.testkit.SnapshotMismatchError;
import de.splatgames.aether.nodes.testkit.TestCase;
import de.splatgames.aether.nodes.testkit.TestGroup;
import de.splatgames.aether.nodes.testkit.TestNode;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies corpus tree assembly, expectation modes, execution-time re-reads and serialized updates.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CorpusTest {

    @Test
    @DisplayName("a corpus file produces ordered non-skipped cases with opening-header source lines")
    void buildsFileGroup(@TempDir @NotNull final Path temporary) throws Throwable {
        final Path file = temporary.resolve("cases.corpus");
        Files.writeString(file, sampleCorpus());
        final Corpus corpus = Corpus.of(file)
                .expected(input -> switch (input) {
                    case "a" -> "A";
                    case "bad" -> "BAD";
                    case "before\n---" -> "CUSTOM";
                    default -> throw new AssertionError(input);
                })
                .errorPredicate(input -> input.equals("bad"));

        final TestGroup tests = corpus.toTests(ExpectMode.VERIFY, temporary);

        assertAll(
                () -> assertThat(tests.name()).isEqualTo("cases.corpus"),
                () -> assertThat(tests.children()).extracting(TestNode::name)
                        .containsExactly("plain", "error", "custom"),
                () -> assertThat(((TestCase) tests.children().get(0)).source())
                        .hasToString(file.toUri() + "?line=1"),
                () -> assertThat(((TestCase) tests.children().get(1)).source())
                        .hasToString(file.toUri() + "?line=14"),
                () -> assertThat(((TestCase) tests.children().get(2)).source())
                        .hasToString(file.toUri() + "?line=21"));
        for (final TestNode node : tests.children()) {
            ((TestCase) node).body().run();
        }
    }

    @Test
    @DisplayName("a malformed corpus file becomes one failing case without hiding valid sibling files")
    void malformedFileDoesNotHideSiblings(@TempDir @NotNull final Path temporary) throws IOException {
        Files.writeString(temporary.resolve("bad.corpus"), "bad\r\n");
        Files.writeString(temporary.resolve("good.corpus"), "===\ngood\n===\na\n---\nA\n");
        final TestGroup tests = Corpus.of(temporary)
                .expected(String::toUpperCase)
                .toTests(ExpectMode.VERIFY, temporary);
        final TestGroup bad = (TestGroup) tests.children().get(0);
        final TestGroup good = (TestGroup) tests.children().get(1);

        assertAll(
                () -> assertThat(tests.children()).extracting(TestNode::name)
                        .containsExactly("bad.corpus", "good.corpus"),
                () -> assertThat(bad.children()).extracting(TestNode::name).containsExactly("corpus file"),
                () -> assertThat(good.children()).extracting(TestNode::name).containsExactly("good"),
                () -> assertThatThrownBy(() -> ((TestCase) bad.children().getFirst()).body().run())
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("LF line endings"));
    }

    @Test
    @DisplayName("verify inserts a missing expectation and fails while the next run passes")
    void verifyCreatesThenPasses(@TempDir @NotNull final Path temporary) throws Throwable {
        final Path file = temporary.resolve("missing.corpus");
        Files.writeString(file, "===\ncase\n===\ninput");
        final TestGroup first = Corpus.of(file).expected(input -> "actual")
                .toTests(ExpectMode.VERIFY, temporary);

        assertThatThrownBy(() -> findCase(first, "case").body().run())
                .isInstanceOf(SnapshotMismatchError.class)
                .hasMessageStartingWith("corpus expectation created: case in " + file);
        assertThat(file).hasContent("===\ncase\n===\ninput\n---\nactual\n");

        final TestGroup second = Corpus.of(file).expected(input -> "actual")
                .toTests(ExpectMode.VERIFY, temporary);
        findCase(second, "case").body().run();
    }

    @Test
    @DisplayName("update rejects snapshots containing corpus syntax and leaves the file unchanged")
    void updateRejectsSnapshotsContainingCorpusSyntax(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = temporary.resolve("syntax.corpus");
        final String source = "===\ncase\n===\ninput\n---\nold\n";
        Files.writeString(file, source);
        final TestGroup tests = Corpus.of(file).expected(input -> "===\n")
                .toTests(ExpectMode.UPDATE, temporary);

        assertAll(
                () -> assertThatThrownBy(() -> findCase(tests, "case").body().run())
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("cannot update corpus case case in " + file.toAbsolutePath())
                        .hasMessageContaining("===|suffix and ---|suffix"),
                () -> assertThat(file).hasContent(source));
    }

    @Test
    @DisplayName("verify does not create an expectation that changes corpus syntax")
    void verifyRejectsUnrepresentableNewExpectation(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = temporary.resolve("missing-syntax.corpus");
        final String source = "===\ncase\n===\ninput";
        Files.writeString(file, source);
        final TestGroup tests = Corpus.of(file).expected(input -> "===\n")
                .toTests(ExpectMode.VERIFY, temporary);

        assertAll(
                () -> assertThatThrownBy(() -> findCase(tests, "case").body().run())
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("cannot be represented"),
                () -> assertThat(file).hasContent(source));
    }

    @Test
    @DisplayName("update rejects snapshots with carriage returns or trailing blank lines")
    void updateRejectsSnapshotsThatCannotRoundTrip(@TempDir @NotNull final Path temporary) throws IOException {
        final Path carriage = temporary.resolve("carriage.corpus");
        final Path trailing = temporary.resolve("trailing.corpus");
        final String source = "===\ncase\n===\ninput\n---\nold\n";
        Files.writeString(carriage, source);
        Files.writeString(trailing, source);
        final TestGroup carriageTests = Corpus.of(carriage).expected(input -> "a\rb\n")
                .toTests(ExpectMode.UPDATE, temporary);
        final TestGroup trailingTests = Corpus.of(trailing).expected(input -> "a\n\n")
                .toTests(ExpectMode.UPDATE, temporary);

        assertAll(
                () -> assertThatThrownBy(() -> findCase(carriageTests, "case").body().run())
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("cannot be represented"),
                () -> assertThatThrownBy(() -> findCase(trailingTests, "case").body().run())
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("cannot be represented"),
                () -> assertThat(carriage).hasContent(source),
                () -> assertThat(trailing).hasContent(source));
    }

    @Test
    @DisplayName("update inserts and rewrites expectations while strict leaves missing files unchanged")
    void updateAndStrictModes(@TempDir @NotNull final Path temporary) throws Throwable {
        final Path update = temporary.resolve("update.corpus");
        Files.writeString(update, "===\ncase\n===\ninput\n---\nold\n");
        final TestGroup updateTests = Corpus.of(update).expected(input -> "new")
                .toTests(ExpectMode.UPDATE, temporary);
        findCase(updateTests, "case").body().run();

        final Path strict = temporary.resolve("strict.corpus");
        final String source = "===\ncase\n===\ninput";
        Files.writeString(strict, source);
        final TestGroup strictTests = Corpus.of(strict).expected(input -> "new")
                .toTests(ExpectMode.STRICT, temporary);

        assertAll(
                () -> assertThat(update).hasContent("===\ncase\n===\ninput\n---\nnew\n"),
                () -> assertThatThrownBy(() -> findCase(strictTests, "case").body().run())
                        .isInstanceOf(SnapshotMismatchError.class)
                        .hasMessageContaining("strict mode never rewrites corpus files"),
                () -> assertThat(strict).hasContent(source));
    }

    @Test
    @DisplayName("update preserves input and skipped-case bytes while rewriting neighboring expectations")
    void updatePreservesUnrelatedBytes(@TempDir @NotNull final Path temporary) throws Throwable {
        final Path file = temporary.resolve("preserve.corpus");
        Files.writeString(file, """
                ===
                changed
                ===
                input
                ---
                old
                ===
                skipped
                :skip
                ===
                skip input
                ---
                KEEP EXACT
                """);
        final TestGroup tests = Corpus.of(file).expected(input -> "new")
                .toTests(ExpectMode.UPDATE, temporary);

        findCase(tests, "changed").body().run();

        assertThat(file).hasContent("""
                ===
                changed
                ===
                input
                ---
                new
                ===
                skipped
                :skip
                ===
                skip input
                ---
                KEEP EXACT
                """);
    }

    @Test
    @DisplayName("two cases updated from stale concurrent reads both survive")
    void concurrentCaseUpdatesCompose(@TempDir @NotNull final Path temporary) throws Exception {
        final Path file = temporary.resolve("concurrent.corpus");
        Files.writeString(file, "===\none\n===\na\n===\ntwo\n===\nb");
        final CyclicBarrier barrier = new CyclicBarrier(2);
        final TestGroup tests = Corpus.of(file).expected(input -> {
            barrier.await();
            return input.toUpperCase(Locale.ROOT);
        }).toTests(ExpectMode.UPDATE, temporary);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            final Future<?> first = executor.submit(() -> runUnchecked(findCase(tests, "one")));
            final Future<?> second = executor.submit(() -> runUnchecked(findCase(tests, "two")));
            first.get();
            second.get();
        }

        assertThat(file).hasContent(
                "===\none\n===\na\n---\nA\n===\ntwo\n===\nb\n---\nB\n");
    }

    @Test
    @DisplayName("the same case rejects a second different update and accepts the same value")
    void rejectsContradictoryUpdates(@TempDir @NotNull final Path temporary) throws Throwable {
        final Path file = temporary.resolve("repeat.corpus");
        Files.writeString(file, "===\ncase\n===\na\n---\nold\n");
        final AtomicReference<String> value = new AtomicReference<>("first");
        final TestGroup tests = Corpus.of(file).expected(input -> value.get())
                .toTests(ExpectMode.UPDATE, temporary);
        final TestCase testCase = findCase(tests, "case");

        testCase.body().run();
        Files.writeString(file, "===\ncase\n===\na\n---\nchanged\n");
        testCase.body().run();
        assertThat(file).hasContent("===\ncase\n===\na\n---\nfirst\n");
        value.set("second");

        assertThatThrownBy(testCase.body()::run)
                .isInstanceOf(AssertionError.class)
                .hasMessage("cannot update the corpus case case in " + file.toAbsolutePath().normalize()
                        + ": it was updated twice with different values");
        assertThat(file).hasContent("===\ncase\n===\na\n---\nfirst\n");
    }

    @Test
    @DisplayName("a case removed after tree creation fails by name instead of running stale content")
    void missingCaseAfterRereadFails(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = temporary.resolve("changed.corpus");
        Files.writeString(file, "===\ncase\n===\na\n---\nA\n");
        final TestGroup tests = Corpus.of(file).expected(String::toUpperCase)
                .toTests(ExpectMode.VERIFY, temporary);
        Files.writeString(file, "");

        assertThatThrownBy(() -> findCase(tests, "case").body().run())
                .isInstanceOf(AssertionError.class)
                .hasMessage("corpus case case disappeared from " + file);
    }

    @Test
    @DisplayName("error and ok attributes run after checks and require an explicit predicate")
    void validatesErrorAttributes(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = temporary.resolve("errors.corpus");
        Files.writeString(file, "===\ncase\n:error\n===\nclean\n---\nCLEAN\n");

        assertThatIllegalStateException().isThrownBy(() -> Corpus.of(file).expected(String::toUpperCase)
                .toTests(ExpectMode.VERIFY, temporary)).withMessageContaining("errorPredicate");
        final TestGroup tests = Corpus.of(file)
                .expected(String::toUpperCase)
                .errorPredicate(input -> false)
                .toTests(ExpectMode.VERIFY, temporary);
        assertThatThrownBy(() -> findCase(tests, "case").body().run())
                .isInstanceOf(AssertionError.class)
                .hasMessage("corpus case case: expected at least one error");
    }

    @Test
    @DisplayName("checks receive the declared case name after snapshots and before error assertions")
    void runsChecksWithCorpusCaseNameInDocumentedOrder(@TempDir @NotNull final Path temporary) throws Throwable {
        final Path file = temporary.resolve("checked.corpus");
        Files.writeString(file, "===\ncase name\n:error\n===\ninput\n---\nOUTPUT\n");
        final List<String> steps = new ArrayList<>();
        final TestGroup tests = Corpus.of(file)
                .expected(input -> {
                    steps.add("snapshot:" + input);
                    return "OUTPUT";
                })
                .check((name, input) -> steps.add("check:" + name + ':' + input))
                .errorPredicate(input -> {
                    steps.add("error:" + input);
                    return false;
                })
                .toTests(ExpectMode.VERIFY, temporary);

        assertAll(
                () -> assertThatThrownBy(() -> findCase(tests, "case name").body().run())
                        .isInstanceOf(AssertionError.class)
                        .hasMessage("corpus case case name: expected at least one error"),
                () -> assertThat(steps).containsExactly("snapshot:input", "check:case name:input", "error:input"));
    }

    @Test
    @DisplayName("missing empty and non-corpus directories produce the documented tree shapes")
    void validatesPathShapes(@TempDir @NotNull final Path temporary) throws IOException {
        final Path empty = temporary.resolve("empty");
        Files.createDirectories(empty);
        Files.writeString(empty.resolve("ignored.txt"), "x");
        final TestGroup tests = Corpus.of(empty).expected(input -> input)
                .toTests(ExpectMode.STRICT, temporary);

        assertAll(
                () -> assertThat(tests.children()).isEmpty(),
                () -> assertThatIllegalStateException().isThrownBy(() -> Corpus.of(temporary.resolve("missing"))
                        .expected(input -> input).toTests(ExpectMode.STRICT, temporary)),
                () -> assertThat(Corpus.of(temporary.resolve("missing")).toString())
                        .contains("path=" + temporary.resolve("missing")));
    }

    @Test
    @DisplayName("strict UTF-8 loading and the corpus byte limit fail before case assembly")
    void enforcesFileEncodingAndSize(@TempDir @NotNull final Path temporary) throws IOException {
        final Path invalid = temporary.resolve("invalid.corpus");
        Files.write(invalid, new byte[]{(byte) 0xC3, 0x28});
        final Path large = temporary.resolve("large.corpus");
        try (RandomAccessFile file = new RandomAccessFile(large.toFile(), "rw")) {
            file.setLength(Corpus.MAX_FILE_BYTES + 1L);
        }

        assertAll(
                () -> assertThatThrownBy(() -> Corpus.of(invalid).expected(input -> input)
                        .toTests(ExpectMode.STRICT, temporary))
                        .isInstanceOf(java.io.UncheckedIOException.class)
                        .hasMessageContaining("invalid.corpus"),
                () -> assertThatIllegalStateException().isThrownBy(() -> Corpus.of(large).expected(input -> input)
                        .toTests(ExpectMode.STRICT, temporary))
                        .withMessageContaining(Long.toString(Corpus.MAX_FILE_BYTES)));
    }

    @Test
    @DisplayName("builder registration validates null duplicates missing expected and post-conversion mutation")
    void validatesBuilderLifecycle(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = temporary.resolve("empty.corpus");
        Files.writeString(file, "");
        final Corpus duplicate = Corpus.of(file).expected(input -> input);
        final Corpus closed = Corpus.of(file).expected(input -> input);
        closed.toTests(ExpectMode.STRICT, temporary);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> Corpus.of(null))
                        .withMessage("corpusFileOrDirectory"),
                () -> assertThatNullPointerException().isThrownBy(() -> Corpus.of(file).expected(null))
                        .withMessage("function"),
                () -> assertThatNullPointerException().isThrownBy(() -> Corpus.of(file).check(null))
                        .withMessage("check"),
                () -> assertThatNullPointerException().isThrownBy(() -> Corpus.of(file).errorPredicate(null))
                        .withMessage("hasErrors"),
                () -> assertThatIllegalStateException().isThrownBy(() -> duplicate.expected(input -> input)),
                () -> assertThatIllegalStateException().isThrownBy(
                        () -> Corpus.of(file).toTests(ExpectMode.STRICT, temporary)),
                () -> assertThatIllegalStateException().isThrownBy(() -> closed.check((name, input) -> {
                })),
                () -> assertThatIllegalStateException().isThrownBy(
                        () -> closed.toTests(ExpectMode.STRICT, temporary)));
    }

    /**
     * Returns a representative file with plain skipped attributed and custom-separator cases.
     *
     * @return LF-only corpus source
     */
    @NotNull
    private static String sampleCorpus() {
        return """
                ===
                plain
                ===
                a
                ---
                A
                ===
                skipped
                :skip
                ===
                skip
                ---
                SKIP
                ===
                error
                :error
                ===
                bad
                ---
                BAD
                ===|x
                custom
                ===|x
                before
                ---
                ---|x
                CUSTOM
                """;
    }

    /**
     * Finds one named case with an iterative walk over a generated tree.
     *
     * @param root root node
     * @param name exact case name
     * @return matching case
     * @throws AssertionError if no case has the requested name
     */
    @NotNull
    private static TestCase findCase(@NotNull final TestNode root, @NotNull final String name) {
        final ArrayDeque<TestNode> pending = new ArrayDeque<>();
        pending.push(root);
        while (!pending.isEmpty()) {
            final TestNode node = pending.pop();
            if (node instanceof final TestCase testCase && testCase.name().equals(name)) {
                return testCase;
            }
            if (node instanceof final TestGroup group) {
                for (int index = group.children().size() - 1; index >= 0; index--) {
                    pending.push(group.children().get(index));
                }
            }
        }
        throw new AssertionError("missing test case " + name);
    }

    /**
     * Runs a test body inside an executor and preserves the original failure as an unchecked wrapper.
     *
     * @param testCase case to execute
     */
    private static void runUnchecked(@NotNull final TestCase testCase) {
        try {
            testCase.body().run();
        } catch (final Throwable failure) {
            throw new RuntimeException(failure);
        }
    }
}
