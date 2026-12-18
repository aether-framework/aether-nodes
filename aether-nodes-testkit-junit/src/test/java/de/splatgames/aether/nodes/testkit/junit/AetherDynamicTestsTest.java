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

package de.splatgames.aether.nodes.testkit.junit;

import de.splatgames.aether.nodes.testkit.ExpectMode;
import de.splatgames.aether.nodes.testkit.SnapshotMismatchError;
import de.splatgames.aether.nodes.testkit.TestCase;
import de.splatgames.aether.nodes.testkit.TestGroup;
import de.splatgames.aether.nodes.testkit.TestNode;
import de.splatgames.aether.nodes.testkit.corpus.Corpus;
import de.splatgames.aether.nodes.testkit.corpus.GoldenDirectory;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicContainer;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies conversion of runner-agnostic test trees and fixture builders to JUnit dynamic nodes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AetherDynamicTestsTest {

    @Test
    @DisplayName("a case becomes a dynamic test with its name and source")
    void convertsCaseNameAndSource() {
        final URI source = URI.create("file:///l/P.java?line=24");
        final TestCase testCase = new TestCase("accepts an assignment", source, () -> {
        });

        final DynamicNode node = AetherDynamicTests.toDynamicNode(testCase);

        assertAll(
                () -> assertThat(node).isInstanceOf(DynamicTest.class),
                () -> assertThat(node.getDisplayName()).isEqualTo("accepts an assignment"),
                () -> assertThat(node.getTestSourceUri()).contains(source));
    }

    @Test
    @DisplayName("a case without a source produces no test source URI")
    void preservesMissingCaseSource() {
        final TestCase testCase = new TestCase("source-free", null, () -> {
        });

        final DynamicNode node = AetherDynamicTests.toDynamicNode(testCase);

        assertThat(node.getTestSourceUri()).isEmpty();
    }

    @Test
    @DisplayName("a group without a source produces no test source URI")
    void preservesMissingGroupSource() {
        final TestGroup group = new TestGroup("source-free", null, List.of());

        final DynamicNode node = AetherDynamicTests.toDynamicNode(group);

        assertThat(node.getTestSourceUri()).isEmpty();
    }

    @Test
    @DisplayName("executing the produced executable runs the body exactly once")
    void executesBodyExactlyOnce() throws Throwable {
        final AtomicInteger invocations = new AtomicInteger();
        final TestCase testCase = new TestCase("counted", null, invocations::incrementAndGet);

        final DynamicTest dynamicTest = (DynamicTest) AetherDynamicTests.toDynamicNode(testCase);

        assertThat(invocations).hasValue(0);
        dynamicTest.getExecutable().execute();
        assertThat(invocations).hasValue(1);
    }

    @Test
    @DisplayName("a checked exception from a body is rethrown unchanged")
    void preservesCheckedException() {
        final IOException failure = new IOException("boom");
        final TestCase testCase = new TestCase("checked failure", null, () -> {
            throw failure;
        });
        final DynamicTest dynamicTest = (DynamicTest) AetherDynamicTests.toDynamicNode(testCase);

        assertThatThrownBy(dynamicTest.getExecutable()::execute).isSameAs(failure);
    }

    @Test
    @DisplayName("a snapshot mismatch reaches the runner as the original error")
    void preservesSnapshotMismatch() {
        final SnapshotMismatchError failure = new SnapshotMismatchError(
                "different snapshot", "expected\n", "actual\n", "case.tree");
        final TestCase testCase = new TestCase("snapshot failure", null, () -> {
            throw failure;
        });
        final DynamicTest dynamicTest = (DynamicTest) AetherDynamicTests.toDynamicNode(testCase);

        assertThatThrownBy(dynamicTest.getExecutable()::execute).isSameAs(failure);
    }

    @Test
    @DisplayName("a group becomes a container with its name source and ordered children")
    void convertsGroupNameSourceAndChildren() {
        final URI source = URI.create("file:///l/ParserCases.java?line=12");
        final TestGroup group = new TestGroup(
                "parser cases",
                source,
                List.of(
                        new TestCase("duplicate", null, () -> {
                        }),
                        new TestCase("duplicate", null, () -> {
                        }),
                        new TestGroup("nested", null, List.of())));

        final DynamicContainer container = (DynamicContainer) AetherDynamicTests.toDynamicNode(group);
        final List<? extends DynamicNode> children = container.getChildren().toList();

        assertAll(
                () -> assertThat(container.getDisplayName()).isEqualTo("parser cases"),
                () -> assertThat(container.getTestSourceUri()).contains(source),
                () -> assertThat(children).extracting(DynamicNode::getDisplayName)
                        .containsExactly("duplicate", "duplicate", "nested"),
                () -> assertThat(children).extracting(Object::getClass)
                        .containsExactly(DynamicTest.class, DynamicTest.class, DynamicContainer.class));
    }

    @Test
    @DisplayName("an empty group becomes an empty container")
    void convertsEmptyGroup() {
        final TestGroup group = new TestGroup("empty", null, List.of());

        final DynamicContainer container = (DynamicContainer) AetherDynamicTests.toDynamicNode(group);

        assertThat(container.getChildren()).isEmpty();
    }

    @Test
    @DisplayName("container children can be consumed only once")
    void exposesOneShotChildrenStream() {
        final TestGroup group = new TestGroup("one shot", null, List.of(new TestCase("child", null, () -> {
        })));
        final DynamicContainer container = (DynamicContainer) AetherDynamicTests.toDynamicNode(group);

        assertThat(container.getChildren()).hasSize(1);

        assertThatIllegalStateException().isThrownBy(() -> container.getChildren().count());
    }

    @Test
    @DisplayName("toDynamicNodes drops the group and yields its children")
    void dropsGroupWrapper() {
        final TestGroup group = new TestGroup(
                "outer",
                URI.create("file:///outer"),
                List.of(
                        new TestCase("first", null, () -> {
                        }),
                        new TestCase("second", null, () -> {
                        })));

        final List<DynamicNode> nodes = AetherDynamicTests.toDynamicNodes(group).toList();

        assertThat(nodes).extracting(DynamicNode::getDisplayName).containsExactly("first", "second");
    }

    @Test
    @DisplayName("toDynamicNodes of a case yields that single test")
    void streamsSingleCase() {
        final TestCase testCase = new TestCase("single", null, () -> {
        });

        final List<DynamicNode> nodes = AetherDynamicTests.toDynamicNodes(testCase).toList();

        assertAll(
                () -> assertThat(nodes).hasSize(1),
                () -> assertThat(nodes.getFirst()).isInstanceOf(DynamicTest.class),
                () -> assertThat(nodes.getFirst().getDisplayName()).isEqualTo("single"));
    }

    @Test
    @DisplayName("conversion and complete container traversal never run a body")
    void conversionNeverRunsBodies() {
        final AtomicInteger invocations = new AtomicInteger();
        final TestGroup group = new TestGroup(
                "root",
                null,
                List.of(
                        new TestCase("one", null, invocations::incrementAndGet),
                        new TestGroup(
                                "nested",
                                null,
                                List.of(
                                        new TestCase("two", null, invocations::incrementAndGet),
                                        new TestCase("three", null, invocations::incrementAndGet))),
                        new TestCase("four", null, invocations::incrementAndGet),
                        new TestCase("five", null, invocations::incrementAndGet)));
        final ArrayDeque<DynamicNode> pending = new ArrayDeque<>();

        pending.add(AetherDynamicTests.toDynamicNode(group));
        while (!pending.isEmpty()) {
            final DynamicNode node = pending.removeFirst();
            if (node instanceof final DynamicContainer container) {
                container.getChildren().forEach(pending::addLast);
            }
        }

        assertThat(invocations).hasValue(0);
    }

    @Test
    @DisplayName("a ten-thousand-level group converts and walks without recursion")
    void convertsDeepGroupIteratively() {
        final TestNode leaf = new TestCase("innermost", null, () -> {
        });
        final TestNode root = Stream.iterate(
                        leaf,
                        node -> new TestGroup("level", null, List.of(node)))
                .skip(10_000)
                .findFirst()
                .orElseThrow();
        final ArrayDeque<DynamicNode> pending = new ArrayDeque<>();
        final AtomicInteger groups = new AtomicInteger();
        final AtomicBoolean foundLeaf = new AtomicBoolean();

        pending.add(AetherDynamicTests.toDynamicNode(root));
        while (!pending.isEmpty()) {
            final DynamicNode node = pending.removeFirst();
            if (node instanceof final DynamicContainer container) {
                groups.incrementAndGet();
                container.getChildren().forEach(pending::addLast);
            } else if (node.getDisplayName().equals("innermost")) {
                foundLeaf.set(true);
            }
        }

        assertAll(
                () -> assertThat(groups).hasValue(10_000),
                () -> assertThat(foundLeaf).isTrue());
    }

    @Test
    @DisplayName("null arguments are rejected with their parameter names")
    void rejectsNullArguments() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> AetherDynamicTests.toDynamicNode(null))
                        .withMessage("node"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> AetherDynamicTests.toDynamicNodes(null))
                        .withMessage("node"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> AetherDynamicTests.golden(null))
                        .withMessage("directory"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> AetherDynamicTests.corpus(null))
                        .withMessage("corpus"));
    }

    @Test
    @DisplayName("golden converts inputs into ordered top-level tests and directory containers")
    void convertsGoldenDirectory(@TempDir @NotNull final Path temporary) throws IOException {
        final Path root = temporary.resolve("golden");
        Files.createDirectories(root.resolve("nested"));
        writeGoldenCase(root.resolve("a.tiny"), "x", root.resolve("a.tree"), "LEN 1\n");
        writeGoldenCase(root.resolve("b.tiny"), "ab", root.resolve("b.tree"), "LEN 2\n");
        writeGoldenCase(root.resolve("nested/c.tiny"), "abc", root.resolve("nested/c.tree"), "LEN 3\n");
        final GoldenDirectory directory = lengthGoldenDirectory(root);

        final List<DynamicNode> nodes = AetherDynamicTests.golden(directory).toList();
        final DynamicContainer nested = (DynamicContainer) nodes.get(2);

        assertAll(
                () -> assertThat(nodes).extracting(DynamicNode::getDisplayName)
                        .containsExactly("a.tiny", "b.tiny", "nested"),
                () -> assertThat(nested.getChildren()).extracting(DynamicNode::getDisplayName)
                        .containsExactly("c.tiny"));
    }

    @Test
    @DisplayName("golden defers fixture reads until its dynamic test executes")
    void defersGoldenFixtureReadsUntilExecution(@TempDir @NotNull final Path temporary) throws IOException {
        final Path root = temporary.resolve("golden");
        Files.createDirectories(root);
        final Path input = root.resolve("deferred.tiny");
        final Path expectation = root.resolve("deferred.tree");
        writeGoldenCase(input, "abc", expectation, "LEN 3\n");
        final DynamicTest test = (DynamicTest) AetherDynamicTests.golden(lengthGoldenDirectory(root))
                .findFirst()
                .orElseThrow();

        Files.delete(input);
        Files.delete(expectation);

        assertThatThrownBy(test.getExecutable()::execute)
                .isInstanceOf(UncheckedIOException.class)
                .hasMessage("cannot read golden input " + input);
    }

    @Test
    @DisplayName("golden omits a directory without accepted inputs")
    void omitsGoldenDirectoryWithoutAcceptedInputs(@TempDir @NotNull final Path temporary) throws IOException {
        final Path root = temporary.resolve("golden");
        Files.createDirectories(root.resolve("nested"));
        Files.writeString(root.resolve("nested/orphan.tree"), "unused\n");

        final List<DynamicNode> nodes = AetherDynamicTests.golden(lengthGoldenDirectory(root)).toList();

        assertThat(nodes).extracting(DynamicNode::getDisplayName).containsExactly("orphaned expectations");
    }

    @Test
    @DisplayName("golden conversion surfaces a missing segment error predicate")
    void surfacesMissingGoldenSegmentErrorPredicate(@TempDir @NotNull final Path temporary) throws IOException {
        final Path root = temporary.resolve("golden");
        Files.createDirectories(root.resolve("err"));
        writeGoldenCase(root.resolve("err/a.tiny"), "a", root.resolve("err/a.tree"), "LEN 1\n");
        final GoldenDirectory directory = lengthGoldenDirectory(root);

        assertThatIllegalStateException().isThrownBy(() -> AetherDynamicTests.golden(directory))
                .withMessage("golden case err/a.tiny uses an ok/err segment but no errorPredicate is configured");
    }

    @Test
    @DisplayName("an empty golden root produces no dynamic nodes")
    void emptyGoldenDirectoryProducesEmptyStream(@TempDir @NotNull final Path temporary) throws IOException {
        final Path root = temporary.resolve("empty-golden");
        Files.createDirectories(root);

        final List<DynamicNode> nodes = AetherDynamicTests.golden(lengthGoldenDirectory(root)).toList();

        assertThat(nodes).isEmpty();
    }

    @Test
    @DisplayName("an orphaned expectation remains a top-level dynamic test")
    void preservesOrphanedExpectationCase(@TempDir @NotNull final Path temporary) throws IOException {
        final Path root = temporary.resolve("orphan-golden");
        Files.createDirectories(root);
        Files.writeString(root.resolve("orphan.tree"), "unused\n");

        final List<DynamicNode> nodes = AetherDynamicTests.golden(lengthGoldenDirectory(root)).toList();

        assertAll(
                () -> assertThat(nodes).hasSize(1),
                () -> assertThat(nodes.getFirst()).isInstanceOf(DynamicTest.class),
                () -> assertThat(nodes.getFirst().getDisplayName()).isEqualTo("orphaned expectations"));
    }

    @Test
    @DisplayName("a matching golden expectation passes without changing the file when mode verifies")
    void matchingGoldenCasePasses(@TempDir @NotNull final Path temporary) throws Throwable {
        Assumptions.assumeTrue(ExpectMode.current() == ExpectMode.VERIFY,
                "the process-wide expectation mode must verify rather than update or strictly validate fixtures");
        final Path root = temporary.resolve("golden");
        Files.createDirectories(root);
        final Path expectation = root.resolve("a.tree");
        writeGoldenCase(root.resolve("a.tiny"), "abc", expectation, "LEN 3\n");
        final byte[] before = Files.readAllBytes(expectation);
        final DynamicTest test = (DynamicTest) AetherDynamicTests.golden(lengthGoldenDirectory(root))
                .findFirst()
                .orElseThrow();

        test.getExecutable().execute();

        assertThat(Files.readAllBytes(expectation)).containsExactly(before);
    }

    @Test
    @DisplayName("a differing golden expectation fails with a snapshot mismatch when mode verifies")
    void differingGoldenCaseFails(@TempDir @NotNull final Path temporary) throws IOException {
        Assumptions.assumeTrue(ExpectMode.current() == ExpectMode.VERIFY,
                "the process-wide expectation mode must verify rather than update or strictly validate fixtures");
        final Path root = temporary.resolve("golden");
        Files.createDirectories(root);
        final Path expectation = root.resolve("a.tree");
        writeGoldenCase(root.resolve("a.tiny"), "abc", expectation, "LEN 99\n");
        final byte[] before = Files.readAllBytes(expectation);
        final DynamicTest test = (DynamicTest) AetherDynamicTests.golden(lengthGoldenDirectory(root))
                .findFirst()
                .orElseThrow();

        assertThatThrownBy(test.getExecutable()::execute)
                .isInstanceOf(SnapshotMismatchError.class)
                .hasMessageContaining("a.tree");
        assertThat(Files.readAllBytes(expectation)).containsExactly(before);
    }

    @Test
    @DisplayName("golden rejects a builder that was already converted")
    void rejectsConvertedGoldenBuilder(@TempDir @NotNull final Path temporary) throws IOException {
        final Path root = temporary.resolve("golden");
        Files.createDirectories(root);
        writeGoldenCase(root.resolve("a.tiny"), "a", root.resolve("a.tree"), "LEN 1\n");
        final GoldenDirectory directory = lengthGoldenDirectory(root);
        AetherDynamicTests.golden(directory);

        assertThatIllegalStateException().isThrownBy(() -> AetherDynamicTests.golden(directory))
                .withMessage("golden directory builder was already converted to tests");
    }

    @Test
    @DisplayName("corpus converts each case with its opening-header source line when expectation mode verifies")
    void convertsCorpusCases(@TempDir @NotNull final Path temporary) throws Throwable {
        final Path file = temporary.resolve("cases.corpus");
        Files.writeString(file, "===\nfirst\n===\nab\n---\nLEN 2\n===\nsecond\n===\nabc\n---\nLEN 3\n");
        final Corpus corpus = Corpus.of(file).expected(input -> "LEN " + input.length());

        final List<DynamicNode> nodes = AetherDynamicTests.corpus(corpus).toList();

        assertAll(
                () -> assertThat(nodes).extracting(DynamicNode::getDisplayName)
                        .containsExactly("first", "second"),
                () -> assertThat(nodes.get(0).getTestSourceUri())
                        .contains(URI.create(file.toUri() + "?line=1")),
                () -> assertThat(nodes.get(1).getTestSourceUri())
                        .contains(URI.create(file.toUri() + "?line=7")));
        Assumptions.assumeTrue(ExpectMode.current() == ExpectMode.VERIFY,
                "the process-wide expectation mode must verify rather than update or strictly validate fixtures");
        for (final DynamicNode node : nodes) {
            ((DynamicTest) node).getExecutable().execute();
        }
    }

    @Test
    @DisplayName("a corpus directory preserves file and directory containers")
    void convertsCorpusDirectory(@TempDir @NotNull final Path temporary) throws IOException {
        final Path root = temporary.resolve("corpus");
        Files.createDirectories(root.resolve("sub"));
        Files.writeString(root.resolve("a.corpus"), "===\nfirst\n===\na\n---\nA\n");
        Files.writeString(root.resolve("sub/b.corpus"), "===\nsecond\n===\nb\n---\nB\n");
        final Corpus corpus = Corpus.of(root).expected(String::toUpperCase);

        final List<DynamicNode> nodes = AetherDynamicTests.corpus(corpus).toList();
        final DynamicContainer aCorpus = (DynamicContainer) nodes.getFirst();
        final DynamicContainer subdirectory = (DynamicContainer) nodes.get(1);
        final DynamicContainer bCorpus = (DynamicContainer) subdirectory.getChildren().findFirst().orElseThrow();

        assertAll(
                () -> assertThat(nodes).extracting(DynamicNode::getDisplayName)
                        .containsExactly("a.corpus", "sub"),
                () -> assertThat(aCorpus.getChildren()).extracting(DynamicNode::getDisplayName)
                        .containsExactly("first"),
                () -> assertThat(bCorpus.getDisplayName()).isEqualTo("b.corpus"),
                () -> assertThat(bCorpus.getChildren()).extracting(DynamicNode::getDisplayName)
                        .containsExactly("second"));
    }

    @Test
    @DisplayName("a skipped corpus case produces no dynamic node")
    void omitsSkippedCorpusCase(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = temporary.resolve("cases.corpus");
        Files.writeString(file, "===\nskipped\n:skip\n===\nignored\n---\nignored\n");
        final Corpus corpus = Corpus.of(file).expected(input -> input);

        final List<DynamicNode> nodes = AetherDynamicTests.corpus(corpus).toList();

        assertThat(nodes).isEmpty();
    }

    @Test
    @DisplayName("corpus on a missing path surfaces the builder failure")
    void rejectsMissingCorpusPath(@TempDir @NotNull final Path temporary) {
        final Path missing = temporary.resolve("missing.corpus");
        final Corpus corpus = Corpus.of(missing).expected(input -> input);

        assertThatIllegalStateException().isThrownBy(() -> AetherDynamicTests.corpus(corpus))
                .withMessage("corpus path does not exist: " + missing);
    }

    @Test
    @DisplayName("corpus rejects a builder that was already converted")
    void rejectsConvertedCorpusBuilder(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = temporary.resolve("converted.corpus");
        Files.writeString(file, "===\ncase\n===\na\n---\na\n");
        final Corpus corpus = Corpus.of(file).expected(input -> input);
        AetherDynamicTests.corpus(corpus);

        assertThatIllegalStateException().isThrownBy(() -> AetherDynamicTests.corpus(corpus))
                .withMessage("corpus builder was already converted to tests");
    }

    @Test
    @DisplayName("a malformed corpus file becomes an executable failing leaf")
    void malformedCorpusBecomesFailingLeaf(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = temporary.resolve("malformed.corpus");
        Files.writeString(file, "bad\r\n");
        final Corpus corpus = Corpus.of(file).expected(input -> input);

        final List<DynamicNode> nodes = AetherDynamicTests.corpus(corpus).toList();
        final DynamicTest test = (DynamicTest) nodes.getFirst();

        assertAll(
                () -> assertThat(nodes).hasSize(1),
                () -> assertThat(test.getDisplayName()).isEqualTo("corpus file"),
                () -> assertThatThrownBy(test.getExecutable()::execute)
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("LF line endings"));
    }

    @TestFactory
    @DisplayName("golden dynamic tests execute through JUnit when expectation mode verifies")
    @NotNull
    Stream<DynamicNode> goldenCases(@TempDir @NotNull final Path temporary) throws IOException {
        Assumptions.assumeTrue(ExpectMode.current() == ExpectMode.VERIFY,
                "the process-wide expectation mode must verify rather than update or strictly validate fixtures");
        final Path root = temporary.resolve("factory-golden");
        Files.createDirectories(root);
        writeGoldenCase(root.resolve("factory.tiny"), "abcd", root.resolve("factory.tree"), "LEN 4\n");
        return AetherDynamicTests.golden(lengthGoldenDirectory(root));
    }

    @TestFactory
    @DisplayName("a converted group executes through the JUnit engine")
    @NotNull
    DynamicNode groupedCases() {
        final TestGroup group = new TestGroup(
                "factory group",
                null,
                List.of(
                        new TestCase("first passing case", null, () -> assertThat(1 + 1).isEqualTo(2)),
                        new TestCase("second passing case", null, () -> assertThat("node").startsWith("no"))));
        return AetherDynamicTests.toDynamicNode(group);
    }

    /**
     * Creates the deterministic length-snapshot builder shared by golden fixtures.
     *
     * @param root golden input root
     * @return configured single-use builder
     */
    @NotNull
    private static GoldenDirectory lengthGoldenDirectory(@NotNull final Path root) {
        return GoldenDirectory.of(root, ".tiny").snapshot("tree", input -> "LEN " + input.length());
    }

    /**
     * Writes one input and its explicit sibling expectation.
     *
     * @param inputPath input-file path
     * @param input exact input text
     * @param expectationPath snapshot-file path
     * @param expectation exact normalized expectation text
     * @throws IOException if either fixture cannot be written
     */
    private static void writeGoldenCase(@NotNull final Path inputPath,
            @NotNull final String input,
            @NotNull final Path expectationPath,
            @NotNull final String expectation) throws IOException {
        Files.writeString(inputPath, input);
        Files.writeString(expectationPath, expectation);
    }
}
