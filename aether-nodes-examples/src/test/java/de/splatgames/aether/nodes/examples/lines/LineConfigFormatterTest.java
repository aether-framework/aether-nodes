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

package de.splatgames.aether.nodes.examples.lines;

import de.splatgames.aether.nodes.LanguageResult;
import de.splatgames.aether.nodes.format.cst.FormatResult;
import de.splatgames.aether.nodes.syntax.SyntaxProblem;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.testkit.corpus.GoldenDirectory;
import de.splatgames.aether.nodes.testkit.junit.AetherDynamicTests;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs the line-language formatter against committed end-to-end snapshots.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LineConfigFormatterTest {

    @Test
    @DisplayName("a comment inside a valid header survives formatting")
    void preservesDanglingHeaderComment() {
        final FormatResult result = LineConfigFormatter.formatter().format(
                Objects.requireNonNull(parse("[s # c\n]\n").value(), "tree"));

        assertTrue(result.text().contains("# c"), "formatted header must retain its comment");
        assertTrue(result.succeeded(), "retained header comment must not report a formatter bug: " + result.problems());
    }

    @Test
    @DisplayName("comments between an entry key, assignment and value retain the entry verbatim")
    void preservesCommentsInsideEntries() {
        final FormatResult emptyValue = LineConfigFormatter.formatter().format(
                Objects.requireNonNull(parse("b# c\n=").value(), "tree"));
        final FormatResult beforeAssignment = LineConfigFormatter.formatter().format(
                Objects.requireNonNull(parse("a# c\n=b\n").value(), "tree"));
        final FormatResult afterKey = LineConfigFormatter.formatter().format(
                Objects.requireNonNull(parse("a # c\n= 1\n").value(), "tree"));

        assertAll(
                () -> assertEquals("b# c\n=\n", emptyValue.text()),
                () -> assertTrue(emptyValue.succeeded(),
                        "empty value must retain its comment: " + emptyValue.problems()),
                () -> assertEquals("a# c\n=b\n", beforeAssignment.text()),
                () -> assertTrue(beforeAssignment.succeeded(),
                        "comment before assignment must retain its tokens: " + beforeAssignment.problems()),
                () -> assertEquals("a # c\n= 1\n", afterKey.text()),
                () -> assertTrue(afterKey.succeeded(),
                        "comment after key must retain its tokens: " + afterKey.problems()));
    }

    @Test
    @DisplayName("leading file trivia survives a direct file recovery node")
    void preservesLeadingTriviaWithDirectFileRecovery() {
        final FormatResult leadingComment = LineConfigFormatter.formatter().format(
                Objects.requireNonNull(parse("# lead\n= x\n").value(), "tree"));
        final FormatResult leadingBlankLines = LineConfigFormatter.formatter().format(
                Objects.requireNonNull(parse("\n\n= x\n# tail\n").value(), "tree"));

        assertAll(
                () -> assertEquals("# lead\n= x\n", leadingComment.text()),
                () -> assertFalse(leadingComment.problems().stream()
                        .anyMatch(problem -> problem.code().id().equals("AN0901"))),
                () -> assertEquals("\n\n= x\n# tail\n", leadingBlankLines.text()),
                () -> assertFalse(leadingBlankLines.problems().stream()
                        .anyMatch(problem -> problem.code().id().equals("AN0901"))));
    }

    @Test
    @DisplayName("error regions that share a line keep their original token boundaries")
    void preservesSharedLineErrorRegions() {
        final String input = "k = ${# c\n1}\n";
        final SyntaxTree tree = Objects.requireNonNull(parse(input).value(), "tree");
        final FormatResult result = LineConfigFormatter.formatter().format(tree);

        assertEquals(input, result.text());
        assertTrue(result.problems().stream().anyMatch(problem -> problem.code().id().equals("AN0903")));
        assertFalse(result.problems().stream().anyMatch(problem -> problem.code().id().equals("AN0905")));
    }

    @Test
    @DisplayName("a long nested value formats iteratively without materializing discarded child text")
    void formatsDeepNestedValueWithoutDiscardedCopies() throws InterruptedException {
        final String input = "x = ${1" + " + 1".repeat(50_000) + "}\n";
        final SyntaxTree tree = Objects.requireNonNull(parse(input).value(), "tree");
        final AtomicReference<FormatResult> result = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                result.set(LineConfigFormatter.formatter().format(tree));
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        }, "line-config-deep-value", 256L * 1024L);
        thread.setDaemon(true);

        thread.start();
        thread.join(60_000L);

        assertFalse(thread.isAlive(), "deep value formatter thread ended within five seconds");
        assertTrue(failure.get() == null, "deep value formatter failed: " + failure.get());
        assertEquals(input, Objects.requireNonNull(result.get(), "result").text());
    }

    @TestFactory
    @DisplayName("line-language formatter inputs match snapshots and remain stable")
    @NotNull
    Stream<DynamicNode> golden() {
        final GoldenDirectory directory = GoldenDirectory.of(
                        Path.of("src/test/resources/examples/lines-format"), ".lines")
                .snapshot("formatted", LineConfigFormatterTest::formatSnapshot)
                .check((name, input) -> {
                    final LanguageResult<SyntaxTree> parsed = parse(input);
                    final SyntaxTree tree = Objects.requireNonNull(parsed.value(), "tree");
                    final FormatResult first = LineConfigFormatter.formatter().format(tree);
                    final FormatResult again = LineConfigFormatter.formatter()
                            .format(LineConfigFormatter.reparse(first.text()));
                    assertEquals(first.text(), again.text(), "formatted output must be idempotent");
                    assertFalse(first.problems().stream()
                                    .anyMatch(problem -> problem.code().id().equals("AN0904")),
                            "formatter verification must not report instability");
                    if (!parsed.hasErrors()) {
                        assertTrue(first.succeeded(), "clean input must format successfully");
                    }
                    if (name.endsWith("crlf.lines")) {
                        assertTrue(input.contains("\r\n"), "CRLF corpus input was converted");
                    }
                });
        return AetherDynamicTests.golden(directory);
    }

    /**
     * Produces formatted text followed by formatter problems when any exist.
     *
     * @param input complete source contents
     * @return deterministic formatter snapshot
     */
    @NotNull
    private static String formatSnapshot(@NotNull final String input) {
        final SyntaxTree tree = Objects.requireNonNull(parse(input).value(), "tree");
        final FormatResult result = LineConfigFormatter.formatter().format(tree);
        if (result.problems().isEmpty()) {
            return result.text();
        }
        final StringBuilder snapshot = new StringBuilder(result.text());
        if (!snapshot.isEmpty() && snapshot.charAt(snapshot.length() - 1) != '\n'
                && snapshot.charAt(snapshot.length() - 1) != '\r') {
            snapshot.append('\n');
        }
        snapshot.append("---\n");
        for (final SyntaxProblem problem : result.problems()) {
            snapshot.append(problem).append('\n');
        }
        return snapshot.toString();
    }

    /**
     * Parses one corpus input under its stable display name.
     *
     * @param input complete source contents
     * @return the finished tree result
     */
    @NotNull
    private static LanguageResult<SyntaxTree> parse(@NotNull final String input) {
        return LineConfigLanguage.parse("<input>", input);
    }
}
