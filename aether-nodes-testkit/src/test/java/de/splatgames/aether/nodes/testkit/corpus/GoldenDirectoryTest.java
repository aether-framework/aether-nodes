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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies golden-directory discovery, mode behavior, segment assertions and execution-time input handling.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GoldenDirectoryTest {

    @Test
    @DisplayName("directory conversion mirrors sorted input paths and appends one root-level orphan failure")
    void buildsDeterministicTreeWithOrphan(@TempDir @NotNull final Path temporary) throws IOException {
        final Path root = temporary.resolve("parser");
        Files.createDirectories(root.resolve("ok/nested"));
        Files.createDirectories(root.resolve("err"));
        Files.writeString(root.resolve("ok/a.tiny"), "a");
        Files.writeString(root.resolve("err/b.tiny"), "bad");
        Files.writeString(root.resolve("ok/nested/c.tiny"), "c");
        Files.writeString(root.resolve("ok/stale.tree"), "stale");
        final GoldenDirectory builder = GoldenDirectory.of(Path.of("parser"), ".tiny")
                .snapshot("tree", input -> input)
                .errorPredicate(input -> input.equals("bad"));

        final TestGroup tests = builder.toTests(ExpectMode.UPDATE, temporary);
        final TestGroup err = (TestGroup) tests.children().get(0);
        final TestGroup ok = (TestGroup) tests.children().get(1);

        assertAll(
                () -> assertThat(tests.name()).isEqualTo("parser"),
                () -> assertThat(tests.children()).extracting(TestNode::name)
                        .containsExactly("err", "ok", "orphaned expectations"),
                () -> assertThat(err.children()).extracting(TestNode::name).containsExactly("b.tiny"),
                () -> assertThat(ok.children()).extracting(TestNode::name)
                        .containsExactly("a.tiny", "nested"),
                () -> assertThatThrownBy(() -> findCase(tests, "orphaned expectations").body().run())
                        .isInstanceOf(AssertionError.class)
                        .hasMessageContaining("ok/stale.tree"));
    }

    @Test
    @DisplayName("multiple snapshots preserve registration order and sort cross-kind orphans")
    void runsMultipleSnapshotsInRegistrationOrder(@TempDir @NotNull final Path temporary) throws Throwable {
        final Path root = temporary.resolve("cases");
        Files.createDirectories(root.resolve("nested"));
        Files.writeString(root.resolve("nested/a.tiny"), "input");
        Files.writeString(root.resolve("z.tree"), "stale tree");
        Files.writeString(root.resolve("a.diag"), "stale diagnostic");
        final List<String> calls = new ArrayList<>();
        final TestGroup tests = GoldenDirectory.of(root, ".tiny")
                .snapshot("tree", input -> {
                    calls.add("tree:" + input);
                    return "TREE";
                })
                .snapshot("diag", input -> {
                    calls.add("diag:" + input);
                    return "DIAG";
                })
                .check((name, input) -> calls.add("check:" + name + ':' + input))
                .toTests(ExpectMode.UPDATE, temporary);

        findCase(tests, "a.tiny").body().run();

        assertAll(
                () -> assertThat(root.resolve("nested/a.tree")).hasContent("TREE\n"),
                () -> assertThat(root.resolve("nested/a.diag")).hasContent("DIAG\n"),
                () -> assertThat(calls).containsExactly("tree:input", "diag:input", "check:nested/a.tiny:input"),
                () -> assertThatThrownBy(() -> findCase(tests, "orphaned expectations").body().run())
                        .isInstanceOf(AssertionError.class)
                        .hasMessage("orphaned expectations:\na.diag\nz.tree"));
    }

    @Test
    @DisplayName("verify creates a missing expectation and the next generated tree passes")
    void verifyCreatesThenPasses(@TempDir @NotNull final Path temporary) throws Throwable {
        final Path root = temporary.resolve("cases");
        Files.createDirectories(root);
        Files.writeString(root.resolve("a.tiny"), "input");
        final TestGroup first = GoldenDirectory.of(root, ".tiny")
                .snapshot("tree", input -> "dump")
                .toTests(ExpectMode.VERIFY, temporary);

        assertThatThrownBy(() -> findCase(first, "a.tiny").body().run())
                .isInstanceOf(SnapshotMismatchError.class)
                .hasMessageStartingWith("golden file created:");
        assertThat(root.resolve("a.tree")).hasContent("dump\n");

        final TestGroup second = GoldenDirectory.of(root, ".tiny")
                .snapshot("tree", input -> "dump")
                .toTests(ExpectMode.VERIFY, temporary);
        findCase(second, "a.tiny").body().run();
    }

    @Test
    @DisplayName("update rewrites a wrong sibling expectation before running checks")
    void updateRunsSnapshotsBeforeChecks(@TempDir @NotNull final Path temporary) throws IOException {
        final Path root = temporary.resolve("cases");
        Files.createDirectories(root);
        Files.writeString(root.resolve("a.tiny"), "input");
        Files.writeString(root.resolve("a.tree"), "old\n");
        final Exception checked = new Exception("check failed");
        final TestGroup tests = GoldenDirectory.of(root, ".tiny")
                .snapshot("tree", input -> "new")
                .check((name, input) -> {
                    throw checked;
                })
                .toTests(ExpectMode.UPDATE, temporary);

        assertThatThrownBy(() -> findCase(tests, "a.tiny").body().run()).isSameAs(checked);
        assertThat(root.resolve("a.tree")).hasContent("new\n");
    }

    @Test
    @DisplayName("strict reports a missing expectation without changing directory contents")
    void strictNeverWrites(@TempDir @NotNull final Path temporary) throws IOException {
        final Path root = temporary.resolve("cases");
        Files.createDirectories(root);
        Files.writeString(root.resolve("a.tiny"), "input");
        final List<String> before;
        try (var stream = Files.list(root)) {
            before = stream.map(path -> path.getFileName().toString()).sorted().toList();
        }
        final TestGroup tests = GoldenDirectory.of(root, ".tiny")
                .snapshot("tree", input -> "dump")
                .toTests(ExpectMode.STRICT, temporary);

        assertThatThrownBy(() -> findCase(tests, "a.tiny").body().run())
                .isInstanceOf(SnapshotMismatchError.class);
        try (var stream = Files.list(root)) {
            assertThat(stream.map(path -> path.getFileName().toString()).sorted().toList()).isEqualTo(before);
        }
    }

    @Test
    @DisplayName("the last ok or err directory segment controls the error assertion")
    void lastErrorSegmentWins(@TempDir @NotNull final Path temporary) throws Throwable {
        final Path root = temporary.resolve("cases");
        Files.createDirectories(root.resolve("a/err/b/ok"));
        Files.writeString(root.resolve("a/err/b/ok/value.tiny"), "clean");
        final TestGroup tests = GoldenDirectory.of(root, ".tiny")
                .check((name, input) -> {
                })
                .errorPredicate(input -> false)
                .toTests(ExpectMode.STRICT, temporary);

        findCase(tests, "value.tiny").body().run();
    }

    @Test
    @DisplayName("err and ok segment violations name the relative path and expected state")
    void reportsSegmentViolations(@TempDir @NotNull final Path temporary) throws IOException {
        final Path root = temporary.resolve("cases");
        Files.createDirectories(root.resolve("err"));
        Files.createDirectories(root.resolve("ok"));
        Files.writeString(root.resolve("err/missing.tiny"), "clean");
        Files.writeString(root.resolve("ok/unexpected.tiny"), "bad");
        final TestGroup tests = GoldenDirectory.of(root, ".tiny")
                .check((name, input) -> {
                })
                .errorPredicate(input -> input.equals("bad"))
                .toTests(ExpectMode.STRICT, temporary);

        assertAll(
                () -> assertThatThrownBy(() -> findCase(tests, "missing.tiny").body().run())
                        .isInstanceOf(AssertionError.class)
                        .hasMessage("err/missing.tiny: expected at least one error"),
                () -> assertThatThrownBy(() -> findCase(tests, "unexpected.tiny").body().run())
                        .isInstanceOf(AssertionError.class)
                        .hasMessage("ok/unexpected.tiny: expected no errors"));
    }

    @Test
    @DisplayName("segment conventions require a predicate unless explicitly disabled")
    void requiresSegmentPredicate(@TempDir @NotNull final Path temporary) throws IOException {
        final Path root = temporary.resolve("cases");
        Files.createDirectories(root.resolve("err"));
        Files.writeString(root.resolve("err/a.tiny"), "input");

        assertThatIllegalStateException().isThrownBy(() -> GoldenDirectory.of(root, ".tiny")
                .check((name, input) -> {
                })
                .toTests(ExpectMode.STRICT, temporary)).withMessageContaining("errorPredicate");
        final TestGroup disabled = GoldenDirectory.of(root, ".tiny")
                .check((name, input) -> {
                })
                .errorsBySegment(false)
                .toTests(ExpectMode.STRICT, temporary);
        assertThat(disabled.children()).isNotEmpty();
    }

    @Test
    @DisplayName("file names equal to err do not activate directory-segment assertions")
    void ignoresFileNameSegments(@TempDir @NotNull final Path temporary) throws IOException {
        final Path root = temporary.resolve("cases");
        Files.createDirectories(root);
        Files.writeString(root.resolve("err.tiny"), "input");

        final TestGroup tests = GoldenDirectory.of(root, ".tiny")
                .check((name, input) -> {
                })
                .toTests(ExpectMode.STRICT, temporary);

        assertThat(tests.children()).extracting(TestNode::name).containsExactly("err.tiny");
    }

    @Test
    @DisplayName("conversion validates extension kinds root work registration and the injected case limit")
    void validatesBuilderAndRoot(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = temporary.resolve("file");
        Files.writeString(file, "x");
        final Path root = temporary.resolve("root");
        Files.createDirectories(root);
        Files.writeString(root.resolve("a.tiny"), "a");
        Files.writeString(root.resolve("b.tiny"), "b");

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> GoldenDirectory.of(root, "tiny")),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> GoldenDirectory.of(root, ".ti/ny")),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> GoldenDirectory.of(root, ".tiny").snapshot("tiny", input -> input)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> GoldenDirectory.of(root, ".tiny").snapshot("Tree", input -> input)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> GoldenDirectory.of(root, ".tiny").snapshot("-x", input -> input)),
                () -> assertThatIllegalStateException().isThrownBy(
                        () -> GoldenDirectory.of(temporary.resolve("missing"), ".tiny")
                                .check((name, input) -> {
                                }).toTests(ExpectMode.STRICT, temporary)),
                () -> assertThatIllegalStateException().isThrownBy(
                        () -> GoldenDirectory.of(file, ".tiny").check((name, input) -> {
                        }).toTests(ExpectMode.STRICT, temporary)),
                () -> assertThatIllegalStateException().isThrownBy(
                        () -> GoldenDirectory.of(root, ".tiny").toTests(ExpectMode.STRICT, temporary)),
                () -> assertThatIllegalStateException().isThrownBy(
                        () -> GoldenDirectory.of(root, ".tiny").check((name, input) -> {
                        }).toTests(ExpectMode.STRICT, temporary, 1)));
    }

    @Test
    @DisplayName("input loading preserves CRLF and BOM and reports invalid UTF-8")
    void inputLoadingIsStrictAndExact(@TempDir @NotNull final Path temporary) throws Throwable {
        final Path root = temporary.resolve("cases");
        Files.createDirectories(root);
        Files.write(root.resolve("exact.tiny"), "﻿a\r\n".getBytes(StandardCharsets.UTF_8));
        final List<String> seen = new ArrayList<>();
        final TestGroup exact = GoldenDirectory.of(root, ".tiny")
                .check((name, input) -> seen.add(input))
                .toTests(ExpectMode.STRICT, temporary);
        findCase(exact, "exact.tiny").body().run();

        final Path invalidRoot = temporary.resolve("invalid");
        Files.createDirectories(invalidRoot);
        Files.write(invalidRoot.resolve("bad.tiny"), new byte[]{(byte) 0xC3, 0x28});
        final TestGroup invalid = GoldenDirectory.of(invalidRoot, ".tiny")
                .check((name, input) -> {
                })
                .toTests(ExpectMode.STRICT, temporary);

        assertAll(
                () -> assertThat(seen).containsExactly("﻿a\r\n"),
                () -> assertThatThrownBy(() -> findCase(invalid, "bad.tiny").body().run())
                        .isInstanceOf(java.io.UncheckedIOException.class)
                        .hasMessageContaining("bad.tiny"));
    }

    @Test
    @DisplayName("input loading rejects one byte above the explicit size limit")
    void enforcesInputSize(@TempDir @NotNull final Path temporary) throws IOException {
        final Path root = temporary.resolve("cases");
        Files.createDirectories(root);
        final Path large = root.resolve("large.tiny");
        try (RandomAccessFile file = new RandomAccessFile(large.toFile(), "rw")) {
            file.setLength(GoldenDirectory.MAX_INPUT_BYTES + 1L);
        }
        final TestGroup tests = GoldenDirectory.of(root, ".tiny")
                .check((name, input) -> {
                })
                .toTests(ExpectMode.STRICT, temporary);

        assertThatThrownBy(() -> findCase(tests, "large.tiny").body().run())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(Long.toString(GoldenDirectory.MAX_INPUT_BYTES));
    }

    @Test
    @DisplayName("snapshot exceptions propagate unchanged and conversion permanently closes the builder")
    void propagatesCallbacksAndClosesBuilder(@TempDir @NotNull final Path temporary) throws IOException {
        final Path root = temporary.resolve("cases");
        Files.createDirectories(root);
        Files.writeString(root.resolve("a.tiny"), "a");
        final Exception failure = new Exception("snapshot failed");
        final GoldenDirectory builder = GoldenDirectory.of(root, ".tiny")
                .snapshot("tree", input -> {
                    throw failure;
                });
        final TestGroup tests = builder.toTests(ExpectMode.UPDATE, temporary);

        assertAll(
                () -> assertThatThrownBy(() -> findCase(tests, "a.tiny").body().run()).isSameAs(failure),
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.check((name, input) -> {
                })),
                () -> assertThatIllegalStateException().isThrownBy(
                        () -> builder.toTests(ExpectMode.UPDATE, temporary)));
    }

    @Test
    @DisplayName("factory and registration methods reject null and duplicate kinds")
    void rejectsNullAndDuplicateRegistration(@TempDir @NotNull final Path temporary) {
        final GoldenDirectory builder = GoldenDirectory.of(temporary, ".tiny").snapshot("tree", input -> input);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> GoldenDirectory.of(null, ".tiny"))
                        .withMessage("root"),
                () -> assertThatNullPointerException().isThrownBy(() -> GoldenDirectory.of(temporary, null))
                        .withMessage("inputExtension"),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.check(null)).withMessage("check"),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.errorPredicate(null))
                        .withMessage("hasErrors"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> builder.snapshot("tree", input -> input)));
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
}
