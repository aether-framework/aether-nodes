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

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deterministic collision, structural, reservation, and registration rules.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CommitLedgerTest {

    @Test
    @DisplayName("case variants collide across commits on every file system")
    void detectsCommittedCaseCollision() {
        final CommitLedger ledger = new CommitLedger(_ -> null);
        final OutputPath first = OutputPath.of("Foo.class");
        ledger.register("A", List.of(first));
        final DiagnosticList problems = ledger.check("B", paths("foo.class"));
        assertThat(messages(problems)).containsExactly(
                "outputs Foo.class and foo.class conflict by letter case");
    }

    @Test
    @DisplayName("case variants collide within one transaction in sort order")
    void detectsLocalCaseCollision() {
        final CommitLedger ledger = new CommitLedger(_ -> null);
        final DiagnosticList problems = ledger.check("A", paths("Foo.class", "foo.class"));
        assertThat(messages(problems)).containsExactly(
                "outputs Foo.class and foo.class conflict by letter case");
    }

    @Test
    @DisplayName("an exact path claimed by two jobs reports the earlier and later jobs")
    void detectsDuplicateOutput() {
        final CommitLedger ledger = new CommitLedger(_ -> null);
        ledger.register("a", List.of(OutputPath.of("x.class")));
        assertThat(messages(ledger.check("b", paths("x.class"))))
                .containsExactly("jobs `a` and `b` both produce x.class");
    }

    @Test
    @DisplayName("a file and descendant output produce one structural conflict")
    void detectsFileDirectoryConflict() {
        final CommitLedger committed = new CommitLedger(_ -> null);
        committed.register("A", List.of(OutputPath.of("a")));
        final CommitLedger local = new CommitLedger(_ -> null);
        assertAll(
                () -> assertThat(messages(committed.check("B", paths("a/b"))))
                        .containsExactly("invalid output path `a/b`: a/b needs a to be a directory"),
                () -> assertThat(messages(local.check("A", paths("a", "a/b"))))
                        .containsExactly("invalid output path `a`: a/b needs a to be a directory"));
    }

    @Test
    @DisplayName("a structural conflict names its folded-lexical first descendant")
    void reportsFoldedLexicalFirstStructuralDescendant() {
        final CommitLedger ledger = new CommitLedger(_ -> null);

        assertThat(messages(ledger.check("A", paths("a", "a/Z", "a/b"))))
                .containsExactly("invalid output path `a`: a/b needs a to be a directory");
    }

    @Test
    @DisplayName("directory spellings that differ only in case collide within one transaction")
    void detectsLocalDirectoryCaseCollision() {
        final CommitLedger ledger = new CommitLedger(_ -> null);

        final DiagnosticList problems = ledger.check("A", paths("Foo/x.class", "foo/y.class"));

        assertThat(messages(problems)).containsExactly(
                "outputs Foo/x.class and foo/y.class conflict by letter case");
    }

    @Test
    @DisplayName("directory spellings that differ only in case collide across commits")
    void detectsCommittedDirectoryCaseCollision() {
        final CommitLedger ledger = new CommitLedger(_ -> null);
        ledger.register("A", List.of(OutputPath.of("Foo/x.class")));

        final DiagnosticList problems = ledger.check("B", paths("foo/y.class"));

        assertThat(messages(problems)).containsExactly(
                "outputs Foo/x.class and foo/y.class conflict by letter case");
    }

    @Test
    @Timeout(60)
    @DisplayName("large flat transactions fold one parent and each leaf once")
    void validatesLargeTransactionPromptly() {
        final AtomicInteger folds = new AtomicInteger();
        final CommitLedger ledger = countingLedger(folds);
        final TreeSet<OutputPath> paths = new TreeSet<>();
        for (int index = 0; index < 32_000; index++) {
            paths.add(OutputPath.of("d/f" + index + ".class"));
        }

        assertAll(
                () -> assertThat(ledger.check("A", paths).isEmpty()).isTrue(),
                () -> assertThat(folds).hasValue(32_001));
    }

    @Test
    @Timeout(60)
    @DisplayName("deep sibling transactions reuse one parent fold and ancestor decomposition")
    void validatesDeepTransactionPromptly() {
        final AtomicInteger folds = new AtomicInteger();
        final CommitLedger ledger = countingLedger(folds);
        final TreeSet<OutputPath> paths = new TreeSet<>();
        final String prefix = "a/".repeat(2_000);
        for (int index = 0; index < 400; index++) {
            paths.add(OutputPath.of(prefix + "f" + index));
        }

        assertAll(
                () -> assertThat(ledger.check("A", paths).isEmpty()).isTrue(),
                () -> assertThat(folds).hasValue(401));
    }

    @Test
    @Timeout(60)
    @DisplayName("deep transactions share every common ancestor decomposition")
    void sharesDeepAncestorDecompositionAcrossDistinctParents() {
        final AtomicInteger folds = new AtomicInteger();
        final AtomicInteger ancestors = new AtomicInteger();
        final CommitLedger ledger = new CommitLedger(_ -> null, new CommitLedger.PathFolder() {
            @Override
            @NotNull
            public String fold(@NotNull final String path) {
                folds.incrementAndGet();
                return path;
            }

            @Override
            public void decomposedAncestor() {
                ancestors.incrementAndGet();
            }
        });
        final TreeSet<OutputPath> paths = new TreeSet<>();
        final String prefix = "a/".repeat(1_999);
        for (int index = 0; index < 400; index++) {
            paths.add(OutputPath.of(prefix + "d" + index + "/f"));
        }

        assertAll(
                () -> assertThat(ledger.check("A", paths).isEmpty()).isTrue(),
                () -> assertThat(folds).hasValue(402),
                () -> assertThat(ancestors).hasValue(2_399));
    }

    @Test
    @Timeout(60)
    @DisplayName("deep distinct parents fold each shared segment only once")
    void foldsDeepDistinctParentSegmentsOnce() {
        final AtomicInteger foldedCharacters = new AtomicInteger();
        final CommitLedger ledger = new CommitLedger(_ -> null, path -> {
            foldedCharacters.addAndGet(path.length());
            return path;
        });
        final TreeSet<OutputPath> paths = new TreeSet<>();
        final String prefix = "a/".repeat(500);
        for (int index = 0; index < 100; index++) {
            paths.add(OutputPath.of(prefix + "d" + index + "/f"));
        }

        assertAll(
                () -> assertThat(ledger.check("A", paths).isEmpty()).isTrue(),
                () -> assertThat(foldedCharacters).as("characters handed to the path folder").hasValueLessThan(2_000));
    }

    @Test
    @DisplayName("target reservation reasons precede other collision checks")
    void detectsReservedPath() {
        final CommitLedger ledger = new CommitLedger(path -> path.value().startsWith(".aether-nodes")
                ? "metadata is reserved" : null);
        assertThat(messages(ledger.check("A", paths(".aether-nodes/x"))))
                .containsExactly("invalid output path `.aether-nodes/x`: metadata is reserved");
    }

    @Test
    @DisplayName("a rejected transaction registers none of its paths")
    void rejectedTransactionRegistersNothing() {
        final CommitLedger ledger = new CommitLedger(_ -> null);
        final DiagnosticList rejected = ledger.check("A", paths("Foo", "foo", "free"));
        assertThat(rejected.isEmpty()).isFalse();
        assertAll(
                () -> assertThat(ledger.check("B", paths("Foo")).isEmpty()).isTrue(),
                () -> assertThat(ledger.check("B", paths("free")).isEmpty()).isTrue());
    }

    /**
     * Creates a ledger whose identity folder counts the ASCII-only work fixtures.
     *
     * @param folds fold-call counter
     * @return empty counting ledger
     */
    @NotNull
    private static CommitLedger countingLedger(@NotNull final AtomicInteger folds) {
        return new CommitLedger(_ -> null, path -> {
            folds.incrementAndGet();
            return path;
        });
    }

    /**
     * Creates naturally sorted output paths from literal spellings.
     *
     * @param values path spellings
     * @return sorted set
     */
    @NotNull
    private static SortedSet<OutputPath> paths(@NotNull final String @NotNull ... values) {
        final TreeSet<OutputPath> paths = new TreeSet<>();
        for (final String value : values) {
            paths.add(OutputPath.of(value));
        }
        return paths;
    }

    /**
     * Returns plain diagnostic messages.
     *
     * @param diagnostics diagnostic list
     * @return messages in order
     */
    @NotNull
    private static List<String> messages(@NotNull final DiagnosticList diagnostics) {
        return diagnostics.all().stream().map(diagnostic -> diagnostic.message().toPlainString()).toList();
    }
}
