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

package de.splatgames.aether.nodes.testkit;

import com.sun.source.tree.LiteralTree;
import com.sun.source.tree.Tree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreeScanner;
import de.splatgames.aether.nodes.testkit.internal.BaseDirectory;
import de.splatgames.aether.nodes.testkit.internal.CallSite;
import de.splatgames.aether.nodes.testkit.internal.PatchSession;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies complete multi-literal inline update scenarios against a copied Java source fixture.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class InlineSnapshotUpdateScenarioTest {

    /**
     * First normalized replacement value.
     */
    private static final String TREE_ACTUAL = "FILE@0..1\n  X@0..1 \"x\"\n";

    /**
     * Second normalized replacement value, including a significant trailing space.
     */
    private static final String EMPTY_ACTUAL = "a \n";

    /**
     * Complete expected LF source after both updates.
     */
    private static final String EXPECTED = "package sample;\n"
            + "\n"
            + "import static de.splatgames.aether.nodes.testkit.Expect.expect;\n"
            + "\n"
            + "class SampleSnapshots {\n"
            + "    void tree(final String dump) {\n"
            + "        expect(\"\"\"\n"
            + "            FILE@0..1\n"
            + "              X@0..1 \"x\"\n"
            + "            \"\"\").assertMatches(dump);\n"
            + "    }\n"
            + "\n"
            + "    void empty(final String dump) {\n"
            + "        expect(\"\"\"\n"
            + "            a\\s\n"
            + "            \"\"\").assertMatches(dump);\n"
            + "    }\n"
            + "}\n";

    @Test
    @DisplayName("two source literals update to the exact escaped text in forward order")
    void updatesBothLiteralsForward(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = copyFixture(temporary.resolve("forward"), false);
        final PatchSession session = PatchSession.of(file);

        session.update(treeSite(), "old\n", TREE_ACTUAL);
        session.update(emptySite(), "", EMPTY_ACTUAL);

        assertThat(Files.readString(file, StandardCharsets.UTF_8)).isEqualTo(EXPECTED);
    }

    @Test
    @DisplayName("two source literals update to the same exact text in reverse order")
    void updatesBothLiteralsReverse(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = copyFixture(temporary.resolve("reverse"), false);
        final PatchSession session = PatchSession.of(file);

        session.update(emptySite(), "", EMPTY_ACTUAL);
        session.update(treeSite(), "old\n", TREE_ACTUAL);

        assertThat(Files.readString(file, StandardCharsets.UTF_8)).isEqualTo(EXPECTED);
    }

    @Test
    @DisplayName("repeating an identical literal update performs no second write")
    void repeatedIdenticalUpdateIsNoOp(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = copyFixture(temporary.resolve("same"), false);
        final PatchSession session = PatchSession.of(file);
        session.update(treeSite(), "old\n", TREE_ACTUAL);
        final String afterFirst = Files.readString(file, StandardCharsets.UTF_8);

        session.update(treeSite(), "old\n", TREE_ACTUAL);

        assertThat(Files.readString(file, StandardCharsets.UTF_8)).isEqualTo(afterFirst);
    }

    @Test
    @DisplayName("a repeated literal update with different text fails and preserves the first write")
    void repeatedDifferentUpdateFails(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = copyFixture(temporary.resolve("different"), false);
        final PatchSession session = PatchSession.of(file);
        session.update(treeSite(), "old\n", TREE_ACTUAL);
        final String afterFirst = Files.readString(file, StandardCharsets.UTF_8);

        assertThatThrownBy(() -> session.update(treeSite(), "old\n", "different\n"))
                .isInstanceOf(AssertionError.class)
                .hasMessage("cannot update the inline snapshot at sample/SampleSnapshots.java:7: "
                        + "the expectation was updated twice with different values");
        assertThat(Files.readString(file, StandardCharsets.UTF_8)).isEqualTo(afterFirst);
    }

    @Test
    @DisplayName("an update rejects a different value after a matching assertion for the same literal")
    void matchingThenDifferentUpdateFails(@TempDir @NotNull final Path temporary) throws IOException {
        final Path root = temporary.resolve("matching");
        final Path file = root.resolve("sample/MatchingSnapshots.java");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "expect(\"old\");\n", StandardCharsets.UTF_8);
        final CallSite site = new CallSite("sample.MatchingSnapshots", "MatchingSnapshots.java", 1);
        final InlineSnapshot snapshot = new InlineSnapshot("old", site);

        snapshot.assertMatches("old", ExpectMode.UPDATE, List.of(root));

        assertThatThrownBy(() -> snapshot.assertMatches("new", ExpectMode.UPDATE, List.of(root)))
                .isInstanceOf(AssertionError.class)
                .hasMessage("cannot update the inline snapshot at sample/MatchingSnapshots.java:1: "
                        + "the expectation was updated twice with different values");
        assertThat(Files.readString(file, StandardCharsets.UTF_8)).isEqualTo("expect(\"old\");\n");
    }

    @Test
    @DisplayName("inserted lines retain CRLF when the original source uses CRLF")
    void preservesCrLfSourceConvention(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = copyFixture(temporary.resolve("crlf"), true);
        final PatchSession session = PatchSession.of(file);

        session.update(treeSite(), "old\n", TREE_ACTUAL);
        session.update(emptySite(), "", EMPTY_ACTUAL);

        final String updated = Files.readString(file, StandardCharsets.UTF_8);
        assertAll(
                () -> assertThat(updated).isEqualTo(EXPECTED.replace("\n", "\r\n")),
                () -> assertThat(updated.replace("\r\n", "")).doesNotContain("\n"));
    }

    @Test
    @DisplayName("updated literals parse to both actual values when the system Java compiler is available")
    void updatedSourceAgreesWithJavac(@TempDir @NotNull final Path temporary) throws Exception {
        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        Assumptions.assumeTrue(compiler != null, "the system Java compiler is required");
        final Path file = copyFixture(temporary.resolve("javac"), false);
        final PatchSession session = PatchSession.of(file);
        session.update(treeSite(), "old\n", TREE_ACTUAL);
        session.update(emptySite(), "", EMPTY_ACTUAL);

        final DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        try (StandardJavaFileManager manager = compiler.getStandardFileManager(
                diagnostics,
                java.util.Locale.ROOT,
                StandardCharsets.UTF_8)) {
            final Iterable<? extends JavaFileObject> units = manager.getJavaFileObjects(file);
            final JavacTask task = (JavacTask) compiler.getTask(
                    null,
                    manager,
                    diagnostics,
                    List.of("-proc:none"),
                    null,
                    units);
            final LiteralCollector collector = new LiteralCollector();
            for (final Tree tree : task.parse()) {
                collector.scan(tree, null);
            }
            assertAll(
                    () -> assertThat(diagnostics.getDiagnostics())
                            .filteredOn(diagnostic -> diagnostic.getKind() == Diagnostic.Kind.ERROR)
                            .isEmpty(),
                    () -> assertThat(collector.values()).containsExactly(TREE_ACTUAL, EMPTY_ACTUAL));
        }
    }

    /**
     * Copies the LF fixture, optionally translating its physical separators to CRLF.
     *
     * @param directory destination source root
     * @param crLf whether the copy uses CRLF
     * @return copied Java source path
     * @throws IOException if fixture reading or destination writing fails
     */
    @NotNull
    private static Path copyFixture(@NotNull final Path directory, final boolean crLf) throws IOException {
        final Path fixture = BaseDirectory.current().resolve(
                "src/test/resources/de/splatgames/aether/nodes/testkit/SampleSnapshots.java.txt");
        final String source = Files.readString(fixture, StandardCharsets.UTF_8);
        final Path file = directory.resolve("SampleSnapshots.java");
        Files.createDirectories(file.getParent());
        Files.writeString(file, crLf ? source.replace("\n", "\r\n") : source, StandardCharsets.UTF_8);
        return file;
    }

    /**
     * Returns the fixture's first expectation site.
     *
     * @return first synthetic site
     */
    @NotNull
    private static CallSite treeSite() {
        return new CallSite("sample.SampleSnapshots", "SampleSnapshots.java", 7);
    }

    /**
     * Returns the fixture's second expectation site.
     *
     * @return second synthetic site
     */
    @NotNull
    private static CallSite emptySite() {
        return new CallSite("sample.SampleSnapshots", "SampleSnapshots.java", 13);
    }

    /**
     * Collects string literal values from a parsed fixture without compiling class files.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class LiteralCollector extends TreeScanner<Void, Void> {

        /**
         * Encounter-order literal values.
         */
        private final List<String> values = new ArrayList<>();

        /**
         * Records string literals while ignoring all other literal types.
         *
         * @param node literal syntax node
         * @param unused unused scanner parameter
         * @return scanner continuation value
         */
        @Override
        @Nullable
        public Void visitLiteral(@NotNull final LiteralTree node, @Nullable final Void unused) {
            if (node.getValue() instanceof final String value) {
                this.values.add(value);
            }
            return super.visitLiteral(node, null);
        }

        /**
         * Returns collected values in encounter order.
         *
         * @return immutable value list
         */
        @NotNull
        private List<String> values() {
            return List.copyOf(this.values);
        }
    }
}
