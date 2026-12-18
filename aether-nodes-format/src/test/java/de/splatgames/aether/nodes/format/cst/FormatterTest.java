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

package de.splatgames.aether.nodes.format.cst;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.format.Doc;
import de.splatgames.aether.nodes.format.DocPrinter;
import de.splatgames.aether.nodes.format.Docs;
import de.splatgames.aether.nodes.format.FormatCodes;
import de.splatgames.aether.nodes.format.PrintOptions;
import de.splatgames.aether.nodes.format.comment.CommentTestLanguage;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindRegistry;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import de.splatgames.aether.nodes.syntax.green.GreenTrivia;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies end-to-end formatter output, error policies and output verification.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FormatterTest {

    @Test
    @DisplayName("entries, expressions and capped blank lines receive stable layout")
    void formatsEntriesAndBlankLines() {
        final Formatter formatter = formatter(new TestFormatter());

        assertAll(
                () -> assertThat(formatter.format(CommentTestLanguage.parse("a   =   1 + 2")).text())
                        .isEqualTo("a = 1 + 2\n"),
                () -> assertThat(formatter.format(CommentTestLanguage.parse("a=1\n\n\n\nb=2")).text())
                        .isEqualTo("a = 1\n\nb = 2\n"));
    }

    @Test
    @DisplayName("leading, same-line trailing and own-line tail comments remain exactly once")
    void formatsCommentPlacements() {
        final String input = "# lead\na=1 # same\n\n# tail\n";
        final FormatResult result = formatter(new TestFormatter()).format(CommentTestLanguage.parse(input));

        assertAll(
                () -> assertThat(result.text()).isEqualTo("# lead\na = 1 # same\n\n# tail\n"),
                () -> assertThat(result.problems()).isEmpty(),
                () -> assertThat(result.succeeded()).isTrue());
    }

    @Test
    @DisplayName("comment verification follows documents retained by the root callback")
    void verifiesCommentsFromTheFinalDocument() {
        final SyntaxTree tree = CommentTestLanguage.parse("# c\na=1");
        final TestFormatter delegate = new TestFormatter();
        final NodeFormatter duplicate = (node, context) -> {
            if (node.parent() == null) {
                final SyntaxNode child = node.firstChild();
                return Docs.concat(context.doc(child), context.doc(child));
            }
            return delegate.format(node, context);
        };
        final NodeFormatter dropBuiltDocument = (node, context) -> {
            if (node.parent() == null) {
                context.doc(node.firstChild());
                return Docs.empty();
            }
            return delegate.format(node, context);
        };

        final FormatResult duplicated = formatter(duplicate).format(tree);
        final FormatResult dropped = formatter(dropBuiltDocument).format(tree);

        assertAll(
                () -> assertThat(codes(duplicated)).containsExactly("AN0902"),
                () -> assertThat(codes(dropped)).containsExactly("AN0901"));
    }

    @Test
    @DisplayName("verbatim regions mark comments inside their semantic ranges as emitted")
    void marksCommentsInsideVerbatimRegions() {
        final GreenTrivia space = CommentTestLanguage.trivia(
                CommentTestLanguage.kind(CommentTestLanguage.Kind.WHITESPACE), " ");
        final GreenTrivia comment = CommentTestLanguage.trivia(
                CommentTestLanguage.kind(CommentTestLanguage.Kind.COMMENT), "/* c */");
        final SyntaxTree tree = CommentTestLanguage.tree(List.of(CommentTestLanguage.node(
                CommentTestLanguage.Kind.ERROR,
                List.of(
                        CommentTestLanguage.token(
                                CommentTestLanguage.Kind.UNKNOWN, "?", List.of(), List.of()),
                        CommentTestLanguage.token(
                                CommentTestLanguage.Kind.UNKNOWN, "!", List.of(space, comment, space), List.of())))));

        final FormatResult result = formatter(new TestFormatter()).format(tree);

        assertAll(
                () -> assertThat(result.text()).isEqualTo("? /* c */ !\n"),
                () -> assertThat(codes(result)).containsExactly("AN0903"));
    }

    @Test
    @DisplayName("comment-only and empty files retain their exact empty-boundary behaviour")
    void formatsCommentOnlyAndEmptyFiles() {
        final Formatter formatter = formatter(new TestFormatter());

        assertAll(
                () -> assertThat(formatter.format(CommentTestLanguage.parse("# c\n")).text())
                        .isEqualTo("# c\n"),
                () -> assertThat(formatter.format(CommentTestLanguage.parse("")).text()).isEmpty());
    }

    @Test
    @DisplayName("list groups stay flat at width eighty and break at width ten")
    void formatsListsAtConfiguredWidths() {
        final SyntaxTree tree = CommentTestLanguage.parse("a=[1,2,3]");
        final FormatOptions wide = FormatOptions.builder(CommentTestLanguage.comments())
                .print(PrintOptions.defaults().withLineWidth(80))
                .build();
        final FormatOptions narrow = FormatOptions.builder(CommentTestLanguage.comments())
                .print(PrintOptions.defaults().withLineWidth(10))
                .build();

        assertAll(
                () -> assertThat(Formatter.create(new TestFormatter(), wide).format(tree).text())
                        .isEqualTo("a = [1, 2, 3]\n"),
                () -> assertThat(Formatter.create(new TestFormatter(), narrow).format(tree).text())
                        .isEqualTo("a = [\n    1,\n    2,\n    3\n]\n"));
    }

    @Test
    @DisplayName("list formatting never supplies a missing bracket or drops a trailing comma")
    void preservesMissingListTokens() {
        final FormatOptions options = FormatOptions.builder(CommentTestLanguage.comments())
                .verifyWith(CommentTestLanguage::parse)
                .build();
        final Formatter formatter = Formatter.create(new TestFormatter(), options);
        final FormatResult missingBracket = formatter.format(CommentTestLanguage.parse("a=[1"));
        final FormatResult trailingComma = formatter.format(CommentTestLanguage.parse("a=[1,"));

        assertAll(
                () -> assertThat(missingBracket.text()).isEqualTo("a = [1\n"),
                () -> assertThat(codes(missingBracket)).doesNotContain("AN0905"),
                () -> assertThat(trailingComma.text()).isEqualTo("a = [1,\n"),
                () -> assertThat(codes(trailingComma)).doesNotContain("AN0905"));
    }

    @Test
    @DisplayName("printer line-separator settings control translated source and output")
    void formatsCrLfWithConfiguredSeparator() {
        final SyntaxTree tree = CommentTestLanguage.parse("a=1\r\nb=2\r\n");
        final FormatOptions lf = FormatOptions.builder(CommentTestLanguage.comments()).build();
        final FormatOptions cr = FormatOptions.builder(CommentTestLanguage.comments())
                .print(PrintOptions.defaults().withLineSeparator("\r"))
                .build();

        assertAll(
                () -> assertThat(Formatter.create(new TestFormatter(), lf).format(tree).text())
                        .isEqualTo("a = 1\nb = 2\n"),
                () -> assertThat(Formatter.create(new TestFormatter(), cr).format(tree).text())
                        .isEqualTo("a = 1\rb = 2\r"));
    }

    @Test
    @DisplayName("attached CRLF input supplies whole-line edits that recreate formatter output")
    void suppliesApplicableCrLfEdits() {
        final String input = "a=1\r\nb=2\r\n";
        final FormatResult result = formatter(new TestFormatter()).format(CommentTestLanguage.parse(input));

        assertAll(
                () -> assertThat(TextDiffTest.apply(input, result.edits())).isEqualTo(result.text()),
                () -> assertThat(result.edits()).isNotEmpty(),
                () -> assertThat(result.edits()).allSatisfy(edit -> {
                    assertThat(isLineStart(input, edit.span().start())).isTrue();
                    assertThat(isLineStart(input, edit.span().end())).isTrue();
                    assertThat(splitsCrLf(input, edit.span().start())).isFalse();
                    assertThat(splitsCrLf(input, edit.span().end())).isFalse();
                }));
    }

    @Test
    @DisplayName("verbatim policy preserves each error region and reports one information problem")
    void preservesErrorRegionsVerbatim() {
        final String input = "a = +\nb=2";
        final SyntaxTree tree = CommentTestLanguage.parse(input);
        final RecordingFormatter recording = new RecordingFormatter(new TestFormatter());
        final FormatResult result = formatter(recording).format(tree);

        assertAll(
                () -> assertThat(result.text()).isEqualTo("a = +\nb = 2\n"),
                () -> assertThat(recording.calls().stream().map(node -> node.kind().name()).toList())
                        .containsExactly("LITERAL", "ENTRY", "FILE"),
                () -> assertThat(result.problems()).hasSize(1),
                () -> assertThat(result.problems().getFirst().code()).isSameAs(FormatCodes.VERBATIM_ERRORS),
                () -> assertThat(result.problems().getFirst().message())
                        .isEqualTo("formatting kept 1 region with syntax errors unchanged"),
                () -> assertThat(result.succeeded()).isTrue());
    }

    @Test
    @DisplayName("two disjoint error regions report a plural count and the first region range")
    void reportsMultipleErrorRegions() {
        final SyntaxTree tree = CommentTestLanguage.parse("a=+\nb=+");
        final List<SyntaxNode> entries = tree.root().children();
        final FormatResult result = formatter(new TestFormatter()).format(tree);

        assertAll(
                () -> assertThat(result.problems()).hasSize(1),
                () -> assertThat(result.problems().getFirst().message())
                        .isEqualTo("formatting kept 2 regions with syntax errors unchanged"),
                () -> assertThat(result.problems().getFirst().range()).isEqualTo(entries.getFirst().range()));
    }

    @Test
    @DisplayName("skip-file policy returns only AN0906 without invoking callbacks")
    void skipsWholeErroneousFile() {
        final SyntaxTree tree = CommentTestLanguage.parse("= x");
        final AtomicInteger nodeCalls = new AtomicInteger();
        final AtomicInteger ruleCalls = new AtomicInteger();
        final AtomicInteger verifierCalls = new AtomicInteger();
        final FormatOptions options = FormatOptions.builder(CommentTestLanguage.comments())
                .errorPolicy(SyntaxErrorPolicy.SKIP_FILE)
                .commentRule(context -> {
                    ruleCalls.incrementAndGet();
                    return null;
                })
                .verifyWith(text -> {
                    verifierCalls.incrementAndGet();
                    return CommentTestLanguage.parse(text);
                })
                .build();
        final Formatter formatter = Formatter.create((node, context) -> {
            nodeCalls.incrementAndGet();
            return Docs.empty();
        }, options);

        final FormatResult result = formatter.format(tree);

        assertAll(
                () -> assertThat(result.text()).isEqualTo("= x"),
                () -> assertThat(result.changed()).isFalse(),
                () -> assertThat(result.edits()).isEmpty(),
                () -> assertThat(codes(result)).containsExactly("AN0906"),
                () -> assertThat(result.succeeded()).isFalse(),
                () -> assertThat(nodeCalls).hasValue(0),
                () -> assertThat(ruleCalls).hasValue(0),
                () -> assertThat(verifierCalls).hasValue(0));
    }

    @Test
    @DisplayName("skip-file policy formats a missing-token tree because it has no error kind")
    void missingTokenDoesNotTriggerErrorPolicy() {
        final SyntaxTree tree = CommentTestLanguage.parse("a 1");
        final FormatOptions options = FormatOptions.builder(CommentTestLanguage.comments())
                .errorPolicy(SyntaxErrorPolicy.SKIP_FILE)
                .build();
        final FormatResult result = Formatter.create(new TestFormatter(), options).format(tree);

        assertAll(
                () -> assertThat(tree.root().containsError()).isFalse(),
                () -> assertThat(result.text()).isEqualTo("a 1\n"),
                () -> assertThat(codes(result)).doesNotContain("AN0906"));
    }

    @Test
    @DisplayName("a root callback retains direct error tokens that do not form a verbatim region")
    void formatsDirectRootErrorToken() {
        final SyntaxTree tree = CommentTestLanguage.tree(List.of(
                CommentTestLanguage.node(
                        CommentTestLanguage.Kind.ENTRY,
                        List.of(
                                CommentTestLanguage.token(
                                        CommentTestLanguage.Kind.IDENT, "a", List.of(), List.of()),
                                CommentTestLanguage.token(
                                        CommentTestLanguage.Kind.EQ, "=", List.of(), List.of()),
                                CommentTestLanguage.node(
                                        CommentTestLanguage.Kind.LITERAL,
                                        List.of(CommentTestLanguage.token(
                                                CommentTestLanguage.Kind.NUMBER, "1", List.of(), List.of()))))),
                CommentTestLanguage.token(CommentTestLanguage.Kind.UNKNOWN, "@", List.of(), List.of()),
                CommentTestLanguage.token(CommentTestLanguage.Kind.EOF, "", List.of(), List.of())));
        final FormatOptions options = FormatOptions.builder(CommentTestLanguage.comments()).build();

        final FormatResult result = Formatter.create(new TestFormatter(), options).format(tree);

        assertAll(
                () -> assertThat(tree.root().containsError()).isTrue(),
                () -> assertThat(result.text()).isEqualTo("a = 1@\n"),
                () -> assertThat(result.problems()).isEmpty());
    }

    @Test
    @DisplayName("detached trees format but cannot expose edits under either error policy")
    void formatsDetachedTreesWithoutEdits() {
        final SyntaxTree valid = CommentTestLanguage.parse("a=1").withUnit(null);
        final SyntaxTree erroneous = CommentTestLanguage.parse("= x").withUnit(null);
        final FormatOptions skip = FormatOptions.builder(CommentTestLanguage.comments())
                .errorPolicy(SyntaxErrorPolicy.SKIP_FILE)
                .build();
        final FormatResult formatted = formatter(new TestFormatter()).format(valid);
        final FormatResult skipped = Formatter.create(new TestFormatter(), skip).format(erroneous);

        assertAll(
                () -> assertThat(formatted.text()).isEqualTo("a = 1\n"),
                () -> assertThatThrownBy(formatted::edits).isInstanceOf(IllegalStateException.class),
                () -> assertThatThrownBy(skipped::edits).isInstanceOf(IllegalStateException.class));
    }

    @Test
    @DisplayName("verification reports the first changed token and skips the second formatting pass")
    void reportsChangedTokensAndSkipsIdempotence() {
        final AtomicInteger calls = new AtomicInteger();
        final TestFormatter delegate = new TestFormatter();
        final NodeFormatter dropping = (node, context) -> {
            calls.incrementAndGet();
            if (node.kind().equals(CommentTestLanguage.kind(CommentTestLanguage.Kind.LITERAL))) {
                return Docs.empty();
            }
            return delegate.format(node, context);
        };
        final FormatOptions options = FormatOptions.builder(CommentTestLanguage.comments())
                .verifyWith(CommentTestLanguage::parse)
                .build();
        final FormatResult result = Formatter.create(dropping, options)
                .format(CommentTestLanguage.parse("a=1"));

        assertAll(
                () -> assertThat(codes(result)).containsExactly("AN0905"),
                () -> assertThat(result.problems().getFirst().range().start()).isEqualTo(2),
                () -> assertThat(result.problems().getFirst().message())
                        .contains("expected number `1`, found end of input"),
                () -> assertThat(calls).hasValue(3));
    }

    @Test
    @DisplayName("verification reports foreign token kinds without formatting the foreign tree")
    void reportsForeignRegistryTokensWithoutIdempotence() {
        final EnumKinds<CommentTestLanguage.Kind> foreignKinds = KindRegistry.create()
                .register("foreign-comment-test", CommentTestLanguage.Kind.class);
        final SyntaxTree foreignTree = SyntaxTree.detached(GreenNode.of(
                foreignKinds.kind(CommentTestLanguage.Kind.FILE),
                List.of(GreenToken.of(
                        foreignKinds.kind(CommentTestLanguage.Kind.IDENT), "a", List.of(), List.of()))));
        final FormatOptions options = FormatOptions.builder(CommentTestLanguage.comments())
                .verifyWith(text -> foreignTree)
                .build();

        final FormatResult result = Formatter.create(new TestFormatter(), options)
                .format(CommentTestLanguage.parse("a=1"));

        assertThat(codes(result)).containsExactly("AN0905");
    }

    @Test
    @DisplayName("verification reports the first line changed by an unstable formatter")
    void reportsNonIdempotentOutput() {
        final TestFormatter delegate = new TestFormatter();
        final NodeFormatter unstable = (node, context) -> {
            if (!node.kind().equals(CommentTestLanguage.kind(CommentTestLanguage.Kind.FILE))) {
                return delegate.format(node, context);
            }
            final ArrayList<Doc> parts = new ArrayList<>();
            final List<SyntaxNode> children = node.children();
            for (int index = 0; index < children.size(); index++) {
                final SyntaxNode child = children.get(index);
                if (index > 0) {
                    parts.add(context.separatorBefore(child));
                    parts.add(Docs.hardLine());
                }
                parts.add(context.doc(child));
            }
            parts.add(Docs.hardLine());
            return Docs.concat(parts);
        };
        final FormatOptions options = FormatOptions.builder(CommentTestLanguage.comments())
                .maxBlankLines(5)
                .verifyWith(CommentTestLanguage::parse)
                .build();
        final FormatResult result = Formatter.create(unstable, options)
                .format(CommentTestLanguage.parse("a = 1\nb = 2\n"));

        assertAll(
                () -> assertThat(result.text()).isEqualTo("a = 1\n\nb = 2\n"),
                () -> assertThat(codes(result)).containsExactly("AN0904"),
                () -> assertThat(result.problems().getFirst().message())
                        .isEqualTo("formatter output is not stable: formatting it again changes line 3"));
    }

    @Test
    @DisplayName("verification parser null and exceptions propagate with their specified identities")
    void propagatesVerifierFailures() {
        final IllegalArgumentException failure = new IllegalArgumentException("parse failure");
        final FormatOptions returnsNull = FormatOptions.builder(CommentTestLanguage.comments())
                .verifyWith(text -> null)
                .build();
        final FormatOptions throwsFailure = FormatOptions.builder(CommentTestLanguage.comments())
                .verifyWith(text -> {
                    throw failure;
                })
                .build();

        assertAll(
                () -> assertThatThrownBy(() -> Formatter.create(new TestFormatter(), returnsNull)
                        .format(CommentTestLanguage.parse("a=1")))
                        .isInstanceOf(NullPointerException.class)
                        .hasMessage("verification parser returned null"),
                () -> assertThatThrownBy(() -> Formatter.create(new TestFormatter(), throwsFailure)
                        .format(CommentTestLanguage.parse("a=1")))
                        .isSameAs(failure));
    }

    @Test
    @DisplayName("comment, token and verbatim-region problems retain their fixed order")
    void ordersProblems() {
        final FormatOptions options = FormatOptions.builder(CommentTestLanguage.comments())
                .verifyWith(CommentTestLanguage::parse)
                .build();
        final Formatter formatter = Formatter.create((node, context) -> Docs.empty(), options);

        final FormatResult result = formatter.format(CommentTestLanguage.parse("# c\na=+"));

        assertThat(codes(result)).containsExactly("AN0901", "AN0905", "AN0903");
    }

    @Test
    @DisplayName("short and cancellable overloads agree and toDoc prints the same text")
    void overloadsAndDocumentAgree() {
        final SyntaxTree tree = CommentTestLanguage.parse("a=1\nb=2");
        final Formatter formatter = formatter(new TestFormatter());
        final FormatResult shortResult = formatter.format(tree);
        final FormatResult explicit = formatter.format(tree, Cancellation.NONE);
        final Doc document = formatter.toDoc(tree, Cancellation.NONE);

        assertAll(
                () -> assertThat(shortResult.text()).isEqualTo(explicit.text()),
                () -> assertThat(shortResult.problems()).isEqualTo(explicit.problems()),
                () -> assertThat(DocPrinter.defaults().print(document)).isEqualTo(shortResult.text()));
    }

    @Test
    @DisplayName("toDoc returns complete literal input when skip-file policy sees an error kind")
    void toDocPreservesSkippedInput() {
        final SyntaxTree tree = CommentTestLanguage.parse("= x\r\n");
        final FormatOptions options = FormatOptions.builder(CommentTestLanguage.comments())
                .errorPolicy(SyntaxErrorPolicy.SKIP_FILE)
                .build();
        final Formatter formatter = Formatter.create((node, context) -> {
            throw new AssertionError("node formatter must not run");
        }, options);

        assertThat(DocPrinter.create(PrintOptions.defaults().withLineSeparator("\r\n"))
                .print(formatter.toDoc(tree, Cancellation.NONE)))
                .isEqualTo("= x\r\n");
    }

    @Test
    @DisplayName("node formatter null and exceptions propagate unchanged")
    void propagatesNodeFormatterFailures() {
        final IllegalArgumentException failure = new IllegalArgumentException("format failure");
        final Formatter returnsNull = formatter((node, context) -> null);
        final Formatter throwsFailure = formatter((node, context) -> {
            throw failure;
        });

        assertAll(
                () -> assertThatThrownBy(() -> returnsNull.format(CommentTestLanguage.parse("a=1")))
                        .isInstanceOf(NullPointerException.class)
                        .hasMessageContaining("node formatter returned null for"),
                () -> assertThatThrownBy(() -> throwsFailure.format(CommentTestLanguage.parse("a=1")))
                        .isSameAs(failure));
    }

    @Test
    @DisplayName("factories and formatter operations require every reference argument")
    void rejectsNullArguments() {
        final FormatOptions options = FormatOptions.builder(CommentTestLanguage.comments()).build();
        final Formatter formatter = Formatter.create(new TestFormatter(), options);

        assertAll(
                () -> assertThatThrownBy(() -> Formatter.create(null, options))
                        .isInstanceOf(NullPointerException.class).hasMessage("formatter"),
                () -> assertThatThrownBy(() -> Formatter.create(new TestFormatter(), null))
                        .isInstanceOf(NullPointerException.class).hasMessage("options"),
                () -> assertThatThrownBy(() -> formatter.format(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("tree"),
                () -> assertThatThrownBy(() -> formatter.format(CommentTestLanguage.parse(""), null))
                        .isInstanceOf(NullPointerException.class).hasMessage("cancellation"),
                () -> assertThatThrownBy(() -> formatter.toDoc(null, Cancellation.NONE))
                        .isInstanceOf(NullPointerException.class).hasMessage("tree"),
                () -> assertThatThrownBy(() -> formatter.toDoc(CommentTestLanguage.parse(""), null))
                        .isInstanceOf(NullPointerException.class).hasMessage("cancellation"));
    }

    @Test
    @DisplayName("formatting rejects comment kinds from another registry")
    void rejectsForeignCommentKindRegistry() {
        final KindSet foreignComments = KindSet.empty(KindRegistry.create());
        final FormatOptions options = FormatOptions.builder(foreignComments).build();
        final Formatter formatter = Formatter.create(new TestFormatter(), options);

        assertThatThrownBy(() -> formatter.format(CommentTestLanguage.parse("a=1")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("commentKinds belongs to another kind registry than the tree");
    }

    @Test
    @DisplayName("the formatter summary contains only deterministic options")
    void rendersBoundedSummary() {
        assertThat(formatter(new TestFormatter()).toString())
                .isEqualTo("Formatter[options=FormatOptions[width=80, maxBlankLines=1,"
                        + " errorPolicy=VERBATIM, verify=false]]");
    }

    /**
     * Reports whether an offset is the start of a source line or the text end.
     *
     * @param text source text whose line boundary is inspected
     * @param offset candidate UTF-16 offset
     * @return whether the offset begins a line or equals the text length
     */
    private static boolean isLineStart(@NotNull final String text, final int offset) {
        return offset == 0 || offset == text.length()
                || text.charAt(offset - 1) == '\n' || text.charAt(offset - 1) == '\r';
    }

    /**
     * Reports whether an offset separates the two UTF-16 units of a CRLF terminator.
     *
     * @param text source text whose terminator is inspected
     * @param offset candidate UTF-16 offset
     * @return whether the offset lies between CR and LF
     */
    private static boolean splitsCrLf(@NotNull final String text, final int offset) {
        return offset > 0 && offset < text.length()
                && text.charAt(offset - 1) == '\r' && text.charAt(offset) == '\n';
    }

    /**
     * Builds one formatter with shared defaults.
     *
     * @param nodeFormatter callback under test
     * @return configured formatter
     */
    @NotNull
    private static Formatter formatter(@NotNull final NodeFormatter nodeFormatter) {
        return Formatter.create(
                nodeFormatter, FormatOptions.builder(CommentTestLanguage.comments()).build());
    }

    /**
     * Returns formatter problem identifiers in their stable order.
     *
     * @param result completed formatter result
     * @return code ids in problem order
     */
    @NotNull
    private static List<String> codes(@NotNull final FormatResult result) {
        return result.problems().stream().map(problem -> problem.code().id()).toList();
    }
}
