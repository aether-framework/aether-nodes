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

package de.splatgames.aether.nodes.testkit.dump;

import de.splatgames.aether.nodes.LanguageResult;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.kind.KindRegistry;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.LexCodes;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.TriviaDisplay;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Constructor;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies literal tree, parse, token and diagnostic dump contracts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DumpsTest {

    @Test
    @DisplayName("tree renders ranges, sibling trivia and a final newline by default")
    void treeUsesDefaultFormat() {
        final SyntaxTree tree = TinyLanguage.parse("a + b").valueOrThrow();

        assertThat(Dumps.tree(tree)).isEqualTo("""
                ROOT@0..5
                  IDENT@0..1 "a"
                  WHITESPACE@1..2 " "
                  PLUS@2..3 "+"
                  WHITESPACE@3..4 " "
                  IDENT@4..5 "b"
                  EOF@5..5 ""
                """);
    }

    @Test
    @DisplayName("tree can hide trivia without changing semantic ranges")
    void treeCanHideTrivia() {
        final SyntaxTree tree = Objects.requireNonNull(TinyLanguage.parse("a + ?\n").value(), "tree");

        assertThat(Dumps.tree(tree, TreeDumpOptions.defaults().withTrivia(false))).isEqualTo("""
                ROOT@0..6
                  IDENT@0..1 "a"
                  PLUS@2..3 "+"
                  ERROR@4..6
                    UNKNOWN@4..5 "?"
                  EOF@6..6 ""
                """);
    }

    @Test
    @DisplayName("tree can attach trivia to carrying tokens")
    void treeCanAttachTrivia() {
        final SyntaxTree tree = Objects.requireNonNull(TinyLanguage.parse("a + ?\n").value(), "tree");

        assertThat(Dumps.tree(tree, TreeDumpOptions.defaults().withTrivia(TriviaDisplay.ATTACHED))).isEqualTo("""
                ROOT@0..6
                  IDENT@0..1 "a"
                    trailing WHITESPACE@1..2 " "
                  PLUS@2..3 "+"
                    trailing WHITESPACE@3..4 " "
                  ERROR@4..6
                    UNKNOWN@4..5 "?"
                      trailing WHITESPACE@5..6 "\\n"
                  EOF@6..6 ""
                """);
    }

    @Test
    @DisplayName("tree removes only ranges while preserving token text containing at signs")
    void treeCanRemoveRanges() {
        final SyntaxTree tree = TinyLanguage.parse("a + b").valueOrThrow();

        assertThat(Dumps.tree(tree, TreeDumpOptions.defaults().withRanges(false))).isEqualTo("""
                ROOT
                  IDENT "a"
                  WHITESPACE " "
                  PLUS "+"
                  WHITESPACE " "
                  IDENT "b"
                  EOF ""
                """);
    }

    @Test
    @DisplayName("range removal preserves attached trivia prefixes")
    void rangeRemovalPreservesAttachedTrivia() {
        final SyntaxTree tree = Objects.requireNonNull(TinyLanguage.parse("a + ?\n").value(), "tree");
        final TreeDumpOptions options = TreeDumpOptions.defaults()
                .withRanges(false)
                .withTrivia(TriviaDisplay.ATTACHED);

        assertThat(Dumps.tree(tree, options)).isEqualTo("""
                ROOT
                  IDENT "a"
                    trailing WHITESPACE " "
                  PLUS "+"
                    trailing WHITESPACE " "
                  ERROR
                    UNKNOWN "?"
                      trailing WHITESPACE "\\n"
                  EOF ""
                """);
    }

    @Test
    @DisplayName("range removal does not alter an at sign in token text")
    void rangeRemovalPreservesAtSignInText() {
        final GreenToken token = GreenToken.of(TinyLanguage.kind(TinyLanguage.TinyKind.IDENT), "a@b");
        final GreenNode root = GreenNode.of(TinyLanguage.kind(TinyLanguage.TinyKind.ROOT), List.of(token));

        assertThat(Dumps.tree(SyntaxTree.detached(root), TreeDumpOptions.defaults().withRanges(false)))
                .isEqualTo("ROOT\n  IDENT \"a@b\"\n");
    }

    @Test
    @DisplayName("empty input still renders root and EOF lines")
    void treeRendersEmptyInput() {
        assertThat(Dumps.tree(TinyLanguage.parse("").valueOrThrow())).isEqualTo("""
                ROOT@0..0
                  EOF@0..0 ""
                """);
    }

    @Test
    @DisplayName("detached trees render without source attachment")
    void treeRendersDetachedTree() {
        assertThat(Dumps.tree(TinyLanguage.detached(1))).isEqualTo("""
                NODE@0..1
                  IDENT@0..1 "x"
                """);
    }

    @Test
    @DisplayName("S-expression omits trivia, EOF and the trailing newline")
    void sexprHasNoTrailingNewline() {
        final String dump = Dumps.sexpr(TinyLanguage.parse("a + b").valueOrThrow());

        assertAll(
                () -> assertThat(dump).isEqualTo("(ROOT (IDENT \"a\") (PLUS \"+\") (IDENT \"b\"))"),
                () -> assertThat(dump).doesNotEndWith("\n"),
                () -> assertThat(Dumps.sexpr(TinyLanguage.parse("").valueOrThrow())).isEqualTo("(ROOT)"));
    }

    @Test
    @DisplayName("parse appends escaped lexer and parser diagnostics after the tree")
    void parseAppendsDiagnostics() {
        final LanguageResult<SyntaxTree> result = TinyLanguage.parse("a + ?");

        assertThat(Dumps.parse(result)).isEqualTo("""
                ROOT@0..5
                  IDENT@0..1 "a"
                  WHITESPACE@1..2 " "
                  PLUS@2..3 "+"
                  WHITESPACE@3..4 " "
                  ERROR@4..5
                    UNKNOWN@4..5 "?"
                  EOF@5..5 ""
                error[AN0100]@4..5: unexpected character `?`
                error[AN0201]@4..5: stray token
                """);
    }

    @Test
    @DisplayName("parse without diagnostics is byte-identical to tree")
    void parseWithoutDiagnosticsEqualsTree() {
        final SyntaxTree tree = TinyLanguage.parse("a + b").valueOrThrow();

        assertAll(
                () -> assertThat(Dumps.parse(TinyLanguage.parse("a + b"))).isEqualTo(Dumps.tree(tree)),
                () -> assertThat(Dumps.parse(tree, DiagnosticList.empty())).isEqualTo(Dumps.tree(tree)));
    }

    @Test
    @DisplayName("parse uses stable single-token names for every severity")
    void parseUsesStableSeverityNames() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("severity", "x"));
        final Span span = unit.span(0, 1);
        final DiagnosticList diagnostics = DiagnosticList.of(List.of(
                coded(Severity.HINT, span, "hint"),
                coded(Severity.INFO, span, "info"),
                coded(Severity.WARNING, span, "warning"),
                coded(Severity.ERROR, span, "error"),
                coded(Severity.BUG, span, "bug")));

        assertThat(Dumps.parse(TinyLanguage.detached(0), diagnostics)).isEqualTo("""
                ROOT@0..1
                  IDENT@0..1 "x"
                hint[AN0100]@0..1: hint
                info[AN0100]@0..1: info
                warning[AN0100]@0..1: warning
                error[AN0100]@0..1: error
                bug[AN0100]@0..1: bug
                """);
    }

    @Test
    @DisplayName("parse omits absent code and location fields independently")
    void parseOmitsAbsentFields() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("fields", "x"));
        final Span span = unit.span(0, 1);
        final DiagnosticList diagnostics = DiagnosticList.of(List.of(
                Diagnostic.error(span, "code absent"),
                Diagnostic.builder(LexCodes.UNEXPECTED_CHARACTER, Message.text("location absent")).build(),
                Diagnostic.builder(Severity.ERROR, Message.text("both absent")).build()));

        assertThat(Dumps.parse(TinyLanguage.detached(0), diagnostics)).endsWith("""
                error@0..1: code absent
                error[AN0100]: location absent
                error: both absent
                """);
    }

    @Test
    @DisplayName("parse escapes quotes and line terminators so each diagnostic stays on one line")
    void parseEscapesDiagnosticMessage() {
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("line \"one\"\ntwo")).build();
        final String dump = Dumps.parse(TinyLanguage.detached(0), DiagnosticList.of(List.of(diagnostic)));

        assertAll(
                () -> assertThat(dump).endsWith("error: line \\\"one\\\"\\ntwo\n"),
                () -> assertThat(dump.lines()).hasSize(3));
    }

    @Test
    @DisplayName("parse marks a missing language-result tree before retained diagnostics")
    void parseMarksMissingTree() {
        final LanguageResult<SyntaxTree> result = TinyLanguage.parseWithoutTree("too long");
        final String dump = Dumps.parse(result);

        assertAll(
                () -> assertThat(result.value()).isNull(),
                () -> assertThat(dump).startsWith("<no tree>\nerror[AN0011]"),
                () -> assertThat(dump).endsWith("\n"));
    }

    @Test
    @DisplayName("parse of a null value with no diagnostics is exactly the marker line")
    void parseMarksMissingTreeWithoutDiagnostics() {
        final LanguageResult<SyntaxTree> result = TinyLanguage.nullValueWithoutDiagnostics();

        assertAll(
                () -> assertThat(result.value()).isNull(),
                () -> assertThat(result.diagnostics()).isEmpty(),
                () -> assertThat(Dumps.parse(result)).isEqualTo("<no tree>\n"));
    }

    @Test
    @DisplayName("parse preserves diagnostic list order rather than sorting by location")
    void parsePreservesDiagnosticOrder() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("order", "0123456789"));
        final DiagnosticList diagnostics = DiagnosticList.of(List.of(
                Diagnostic.error(unit.span(9, 10), "nine"),
                Diagnostic.error(unit.span(1, 2), "one"),
                Diagnostic.error(unit.span(5, 6), "five")));

        assertThat(Dumps.parse(TinyLanguage.detached(0), diagnostics)).endsWith("""
                error@9..10: nine
                error@1..2: one
                error@5..6: five
                """);
    }

    @Test
    @DisplayName("token dump delegates all fields, flags and attached lexer diagnostics")
    void tokensDelegateToCoreFormat() {
        assertThat(Dumps.tokens(TinyLanguage.tokens("a + ?\n"))).isEqualTo("""
                IDENT@0..1 "a" [AT_LINE_START]
                WHITESPACE@1..2 " "
                PLUS@2..3 "+"
                WHITESPACE@3..4 " "
                UNKNOWN@4..5 "?"
                  error[AN0100] {char="?"} @#0:4..5
                WHITESPACE@5..6 "\\n"
                EOF@6..6 "" [PRECEDED_BY_NEWLINE,AT_LINE_START]
                """);
    }

    @Test
    @DisplayName("token dump retains core's forty-unit excerpt limit")
    void tokensRetainExcerptLimit() {
        final String text = "x".repeat(60);

        assertThat(Dumps.tokens(TinyLanguage.tokens(text))).startsWith(
                "IDENT@0..60 \"xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx...\"");
    }

    @Test
    @DisplayName("raw diagnostics include source names, physical locations and raw messages")
    void diagnosticsDelegateToRawRenderer() {
        final LanguageResult<SyntaxTree> result = TinyLanguage.parse("a + ?\n");

        assertThat(Dumps.diagnostics(result.sources(), result.diagnostics())).isEqualTo("""
                cfg.tiny:1:5-1:6: error AN0100 {char="?"}
                cfg.tiny:1:5-1:6: error AN0201 {message="stray token"}
                """);
    }

    @Test
    @DisplayName("raw diagnostics render an empty list as an empty string")
    void diagnosticsRenderEmptyList() {
        final String dump = Dumps.diagnostics(SourceMap.create(), DiagnosticList.empty());

        assertAll(
                () -> assertThat(dump).isEmpty(),
                () -> assertThat(dump).isNotSameAs(""));
    }

    @Test
    @DisplayName("indented dumps retain ambiguous simple kind names from different namespaces")
    void treeRetainsAmbiguousSimpleKindNames() {
        final KindRegistry registry = KindRegistry.create();
        final SyntaxKind rootKind = registry.register("one", "ROOT", KindSpec.node());
        final SyntaxKind firstKind = registry.register("one", "NAME", KindSpec.token());
        final SyntaxKind secondKind = registry.register("two", "NAME", KindSpec.token());
        final GreenNode root = GreenNode.of(rootKind, List.of(
                GreenToken.of(firstKind, "a"), GreenToken.of(secondKind, "b")));

        assertThat(Dumps.tree(SyntaxTree.detached(root))).isEqualTo("""
                ROOT@0..2
                  NAME@0..1 "a"
                  NAME@1..2 "b"
                """);
    }

    @Test
    @DisplayName("every cancellation overload checks an already-cancelled token at entry")
    void cancellationOverloadsCheckAtEntry() {
        final Cancellation cancelled = () -> true;
        final LanguageResult<SyntaxTree> result = TinyLanguage.parse("");
        final SyntaxTree tree = result.valueOrThrow();

        assertAll(
                () -> assertThatThrownBy(() -> Dumps.tree(tree, TreeDumpOptions.defaults(), cancelled))
                        .isInstanceOf(CancelledException.class),
                () -> assertThatThrownBy(() -> Dumps.parse(result, cancelled))
                        .isInstanceOf(CancelledException.class),
                () -> assertThatThrownBy(() -> Dumps.parse(tree, DiagnosticList.empty(), cancelled))
                        .isInstanceOf(CancelledException.class),
                () -> assertThatThrownBy(() -> Dumps.sexpr(tree, cancelled))
                        .isInstanceOf(CancelledException.class),
                () -> assertThatThrownBy(() -> Dumps.tokens(result.tokens(), cancelled))
                        .isInstanceOf(CancelledException.class),
                () -> assertThatThrownBy(() -> Dumps.diagnostics(result.sources(), DiagnosticList.empty(), cancelled))
                        .isInstanceOf(CancelledException.class));
    }

    @Test
    @DisplayName("tree observes cancellation during a deep iterative traversal")
    void treeChecksCancellationMidTraversal() {
        final SyntaxTree tree = TinyLanguage.detached(5_000);
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> polls.incrementAndGet() >= 3;

        assertAll(
                () -> assertThatThrownBy(() -> Dumps.tree(tree, TreeDumpOptions.defaults(), cancellation))
                        .isInstanceOf(CancelledException.class),
                () -> assertThat(polls).hasValue(3));
    }

    @Test
    @DisplayName("S-expression and token dumps forward cancellation during traversal")
    void sexprAndTokensCheckCancellationMidTraversal() {
        final SyntaxTree tree = TinyLanguage.detached(5_000);
        final AtomicInteger sexprPolls = new AtomicInteger();
        final Cancellation sexprCancellation = () -> sexprPolls.incrementAndGet() >= 2;
        final TokenBuffer tokens = TinyLanguage.tokens("a ".repeat(32_768) + "a");
        final AtomicInteger tokenPolls = new AtomicInteger();
        final Cancellation tokenCancellation = () -> tokenPolls.incrementAndGet() >= 3;

        assertAll(
                () -> assertThatThrownBy(() -> Dumps.sexpr(tree, sexprCancellation))
                        .isInstanceOf(CancelledException.class),
                () -> assertThat(sexprPolls).hasValue(2),
                () -> assertThatThrownBy(() -> Dumps.tokens(tokens, tokenCancellation))
                        .isInstanceOf(CancelledException.class),
                () -> assertThat(tokenPolls).hasValue(3));
    }

    @Test
    @DisplayName("range removal checks cancellation after 1024 rendered lines")
    void treeChecksCancellationDuringRangeRemoval() {
        final SyntaxTree tree = TinyLanguage.detached(1_024);
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> polls.incrementAndGet() >= 3;

        assertAll(
                () -> assertThatThrownBy(
                                () -> Dumps.tree(tree, TreeDumpOptions.defaults().withRanges(false), cancellation))
                        .isInstanceOf(CancelledException.class),
                () -> assertThat(polls).hasValue(3));
    }

    @Test
    @DisplayName("compact and raw diagnostic rendering check cancellation after 256 entries")
    void diagnosticLoopsCheckCancellationPeriodically() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("diagnostics", "x"));
        final Diagnostic diagnostic = coded(Severity.ERROR, unit.span(0, 1), "error");
        final DiagnosticList diagnostics = DiagnosticList.of(Collections.nCopies(257, diagnostic));
        final AtomicInteger parsePolls = new AtomicInteger();
        final AtomicInteger rawPolls = new AtomicInteger();
        final Cancellation parseCancellation = () -> parsePolls.incrementAndGet() >= 4;
        final Cancellation rawCancellation = () -> rawPolls.incrementAndGet() >= 3;

        assertAll(
                () -> assertThatThrownBy(() -> Dumps.parse(TinyLanguage.detached(0), diagnostics, parseCancellation))
                        .isInstanceOf(CancelledException.class),
                () -> assertThat(parsePolls).hasValue(4),
                () -> assertThatThrownBy(() -> Dumps.diagnostics(sources, diagnostics, rawCancellation))
                        .isInstanceOf(CancelledException.class),
                () -> assertThat(rawPolls).hasValue(3));
    }

    @Test
    @Tag("deep-nesting")
    @DisplayName("tree and S-expression dump a 5000-deep chain on a 256 KiB stack")
    void deepDumpsAreIterative() throws InterruptedException {
        final SyntaxTree tree = TinyLanguage.detached(5_000);
        final int[] lengths = new int[2];
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                lengths[0] = Dumps.tree(tree).length();
                lengths[1] = Dumps.sexpr(tree).length();
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        }, "deep-dump", 256 * 1_024);

        thread.start();
        thread.join();

        assertAll(
                () -> assertThat(failure.get()).isNull(),
                () -> assertThat(lengths[0]).isEqualTo(25_055_015),
                () -> assertThat(lengths[1]).isEqualTo(25_030_011));
    }

    @Test
    @DisplayName("public dump methods reject null arguments by parameter name")
    void rejectsNullArguments() {
        final LanguageResult<SyntaxTree> result = TinyLanguage.parse("");
        final SyntaxTree tree = result.valueOrThrow();
        final SourceMap sources = result.sources();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> Dumps.tree(null)).withMessage("tree"),
                () -> assertThatNullPointerException().isThrownBy(() -> Dumps.tree(tree, null))
                        .withMessage("options"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Dumps.tree(tree, TreeDumpOptions.defaults(), null))
                        .withMessage("cancellation"),
                () -> assertThatNullPointerException().isThrownBy(() -> Dumps.parse((LanguageResult<SyntaxTree>) null))
                        .withMessage("result"),
                () -> assertThatNullPointerException().isThrownBy(() -> Dumps.parse(result, null))
                        .withMessage("cancellation"),
                () -> assertThatNullPointerException().isThrownBy(() -> Dumps.parse((SyntaxTree) null,
                                DiagnosticList.empty())).withMessage("tree"),
                () -> assertThatNullPointerException().isThrownBy(() -> Dumps.parse(tree, null))
                        .withMessage("diagnostics"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Dumps.parse(tree, DiagnosticList.empty(), null))
                        .withMessage("cancellation"),
                () -> assertThatNullPointerException().isThrownBy(() -> Dumps.sexpr(null)).withMessage("tree"),
                () -> assertThatNullPointerException().isThrownBy(() -> Dumps.sexpr(tree, null))
                        .withMessage("cancellation"),
                () -> assertThatNullPointerException().isThrownBy(() -> Dumps.tokens(null)).withMessage("tokens"),
                () -> assertThatNullPointerException().isThrownBy(() -> Dumps.tokens(result.tokens(), null))
                        .withMessage("cancellation"),
                () -> assertThatNullPointerException().isThrownBy(() -> Dumps.diagnostics(null,
                                DiagnosticList.empty())).withMessage("sources"),
                () -> assertThatNullPointerException().isThrownBy(() -> Dumps.diagnostics(sources, null))
                        .withMessage("diagnostics"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Dumps.diagnostics(sources, DiagnosticList.empty(), null))
                        .withMessage("cancellation"));
    }

    @Test
    @DisplayName("utility class is final with one private constructor")
    void utilityShapeIsClosed() {
        final Constructor<?>[] constructors = Dumps.class.getDeclaredConstructors();

        assertAll(
                () -> assertThat(Modifier.isFinal(Dumps.class.getModifiers())).isTrue(),
                () -> assertThat(constructors).hasSize(1),
                () -> assertThat(Modifier.isPrivate(constructors[0].getModifiers())).isTrue());
    }

    /**
     * Creates one coded diagnostic with a caller-selected effective severity.
     *
     * @param severity the effective severity
     * @param span the primary location
     * @param text the literal message
     * @return the immutable coded diagnostic
     */
    @NotNull
    private static Diagnostic coded(@NotNull final Severity severity, @NotNull final Span span,
                                    @NotNull final String text) {
        return Diagnostic.builder(LexCodes.UNEXPECTED_CHARACTER, Message.text(text))
                .primary(span, null)
                .build()
                .withSeverity(severity);
    }
}
