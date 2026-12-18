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

import de.splatgames.aether.nodes.testkit.TestCase;
import de.splatgames.aether.nodes.testkit.TestGroup;
import de.splatgames.aether.nodes.testkit.TestNode;
import de.splatgames.aether.nodes.testkit.corpus.Corpus;
import de.splatgames.aether.nodes.testkit.corpus.GoldenDirectory;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DynamicContainer;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.DynamicTest;

import java.io.UncheckedIOException;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * Converts runner-agnostic testkit trees and fixture builders to JUnit Jupiter dynamic nodes.
 *
 * <h2>Usage</h2>
 * A test factory returns the generated stream to JUnit:
 * <!-- @formatter:off -->
 * {@snippet lang=java id=dynamicGolden :
 * final GoldenDirectory cases = GoldenDirectory.of(Path.of("src/test/resources/parser"), ".tiny")
 *         .snapshot("tree", input -> parseAndDump(input))
 *         .check((name, input) -> requireNonEmpty(name, input));
 * final Stream<DynamicNode> tests = AetherDynamicTests.golden(cases);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Mapping</h2>
 * A {@link TestCase} becomes a {@link DynamicTest}, and a {@link TestGroup} becomes a
 * {@link DynamicContainer}. Names and source URIs pass through unchanged. Container children retain their original
 * order and are converted only as the one-shot child stream is consumed. Conversion never executes a test body.
 *
 * <h2>Source locations</h2>
 * A {@code file:} URI with a {@code line} query resolves to a navigable file position when its query-free path is an
 * existing regular file as JUnit registers the node while the test factory runs. JUnit reports the URI unchanged when
 * its query-free path is not an existing regular file. A node with no source inherits the source of its nearest
 * source-carrying ancestor. Only when no ancestor carries a source does it inherit the source of the
 * {@code @TestFactory} method that returned it.
 *
 * <h2>Failure reporting</h2>
 * Every value thrown by a {@link de.splatgames.aether.nodes.testkit.TestBody} reaches JUnit unchanged, including
 * checked exceptions. A snapshot mismatch therefore reaches the runner as the original
 * {@link de.splatgames.aether.nodes.testkit.SnapshotMismatchError}, which is an {@link AssertionError}.
 *
 * <h2>Thread safety</h2>
 * Conversion is stateless and thread-safe. Each produced container owns a one-shot child stream that belongs to the
 * single thread consuming it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.testkit.TestNode
 */
public final class AetherDynamicTests {

    /**
     * Prevents static-entry-point instantiation.
     */
    private AetherDynamicTests() {
    }

    /**
     * Converts one runner-agnostic node while preserving its display name and optional source URI.
     *
     * <p>A case becomes a dynamic test whose executable invokes the original body without wrapping thrown values. A
     * group becomes a dynamic container whose ordered children are converted on demand. Creating the node performs
     * constant work and never executes a body. The returned container's child stream can be consumed once.
     *
     * @param node case or group to convert
     * @return a new dynamic test or container
     * @throws NullPointerException if {@code node} is {@code null}
     * @see #toDynamicNodes(TestNode)
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static DynamicNode toDynamicNode(@NotNull final TestNode node) {
        Objects.requireNonNull(node, "node");
        return switch (node) {
            case TestCase testCase -> DynamicTest.dynamicTest(
                    testCase.name(),
                    testCase.source(),
                    testCase.body()::run);
            case TestGroup testGroup -> DynamicContainer.dynamicContainer(
                    testGroup.name(),
                    testGroup.source(),
                    testGroup.children().stream().map(AetherDynamicTests::toDynamicNode));
        };
    }

    /**
     * Converts the children of a group, or a case itself, to a lazy stream of dynamic nodes.
     *
     * <p>The wrapping group is omitted, so its name and source do not appear in the returned stream. A case yields one
     * dynamic test. An empty group yields an empty stream, which makes a JUnit test factory report success without
     * running any test. Child order is preserved, conversion is lazy, and no body is executed.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=dynamicNodes :
     * final Stream<DynamicNode> tests = AetherDynamicTests.toDynamicNodes(group);
     * }
     * <!-- @formatter:on -->
     *
     * @param node case to return or group whose children to return
     * @return a new lazy stream containing the case or the group's ordered children
     * @throws NullPointerException if {@code node} is {@code null}
     * @see #toDynamicNode(TestNode)
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static Stream<DynamicNode> toDynamicNodes(@NotNull final TestNode node) {
        Objects.requireNonNull(node, "node");
        return switch (node) {
            case TestCase testCase -> Stream.of(toDynamicNode(testCase));
            case TestGroup testGroup -> testGroup.children().stream().map(AetherDynamicTests::toDynamicNode);
        };
    }

    /**
     * Converts a single-use golden-directory builder into top-level JUnit dynamic nodes.
     *
     * <p>The call walks the configured root, consumes the builder and returns the generated root group's children. A
     * subdirectory with accepted input files becomes a container, and each accepted input file becomes a test. An
     * {@code orphaned expectations} case is retained when present. Bodies read input and expectation files only when
     * JUnit executes them. Configuration faults, including an {@code ok} or {@code err} segment without an error
     * predicate, surface from this call as conversion failures.
     *
     * <p>An empty golden root yields an empty stream. A test factory returning that stream reports success without
     * running a test, so callers that require at least one case must check their fixture layout separately. The
     * process-wide mode from {@link de.splatgames.aether.nodes.testkit.ExpectMode#current()} controls expectation
     * handling.
     *
     * @param directory configured single-use golden-directory builder
     * @return a new lazy stream of the generated root group's ordered children
     * @throws NullPointerException if {@code directory} is {@code null}
     * @throws IllegalStateException if the builder was already converted, the root is missing or is not a directory, no
     *                               snapshot or check is registered, the case limit is exceeded, or an {@code ok} or
     *                               {@code err} segment has no error predicate
     * @throws UncheckedIOException if walking the root fails
     * @see GoldenDirectory#toTests()
     */
    @NotNull
    @Blocking
    @Contract("_ -> new")
    public static Stream<DynamicNode> golden(@NotNull final GoldenDirectory directory) {
        Objects.requireNonNull(directory, "directory");
        return toDynamicNodes(directory.toTests());
    }

    /**
     * Converts a single-use corpus builder into top-level JUnit dynamic nodes.
     *
     * <p>The call reads the configured corpus path, consumes the builder and returns the generated root group's
     * children. For one corpus file, the stream contains one node per non-skipped case. For a directory, the stream
     * contains the ordered generated children, including directory containers. Case source URIs retain their one-based
     * {@code line} query so
     * JUnit can expose navigable header locations. A malformed corpus file becomes an executable failing leaf rather
     * than causing conversion to throw.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=dynamicCorpus :
     * final Corpus corpus = Corpus.of(Path.of("src/test/resources/parser/cases.corpus"))
     *         .expected(input -> parseAndDump(input))
     *         .check((name, input) -> requireNonEmpty(name, input));
     * final Stream<DynamicNode> tests = AetherDynamicTests.corpus(corpus);
     * }
     * <!-- @formatter:on -->
     *
     * <p>A corpus with no runnable cases yields an empty stream. A test factory returning that stream reports success
     * without running a test, so callers that require at least one case must check their fixture separately. The
     * process-wide mode from {@link de.splatgames.aether.nodes.testkit.ExpectMode#current()} controls expectation
     * handling.
     *
     * @param corpus configured single-use corpus builder
     * @return a new lazy stream of the generated root group's ordered children
     * @throws NullPointerException if {@code corpus} is {@code null}
     * @throws IllegalStateException if the builder was already converted, its path is missing or unsupported, no
     *                               expected function is registered, a case uses {@code :error} or {@code :ok} without
     *                               an error predicate, or a configured limit is exceeded
     * @throws UncheckedIOException if a corpus file cannot be read or is not valid UTF-8
     * @see Corpus#toTests()
     */
    @NotNull
    @Blocking
    @Contract("_ -> new")
    public static Stream<DynamicNode> corpus(@NotNull final Corpus corpus) {
        Objects.requireNonNull(corpus, "corpus");
        return toDynamicNodes(corpus.toTests());
    }
}
