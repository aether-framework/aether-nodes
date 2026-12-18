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

package de.splatgames.aether.nodes.kit.lines;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.render.HumanRenderer;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kit.lines.shape.ClassifiedLine;
import de.splatgames.aether.nodes.kit.lines.shape.CommentSyntax;
import de.splatgames.aether.nodes.kit.lines.shape.EntrySyntax;
import de.splatgames.aether.nodes.kit.lines.shape.LineShape;
import de.splatgames.aether.nodes.kit.lines.shape.SectionSyntax;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies line-format defaults, indentation wiring, eager reads, diagnostics and cancellation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LineFormatTest {

    @Test
    @DisplayName("plain is shared and a default builder creates equivalent settings")
    void exposesPlainDefaults() {
        final LineFormat plain = LineFormat.plain();
        final LineFormat built = LineFormat.builder().build();

        assertAll(
                () -> assertThat(LineFormat.plain()).isSameAs(plain),
                () -> assertThat(plain.continuation()).isSameAs(Continuation.none()),
                () -> assertThat(plain.comments()).isNull(),
                () -> assertThat(plain.sections()).isNull(),
                () -> assertThat(plain.entries()).isNull(),
                () -> assertThat(plain.limits()).isEqualTo(LineLimits.defaults()),
                () -> assertThat(plain.classifier()).isEqualTo(built.classifier()),
                () -> assertThat(plain.toString()).contains("comments=none", "sections=none", "entries=none"));
    }

    @Test
    @DisplayName("a reusable builder creates independent format snapshots")
    void reusesBuilderForIndependentSnapshots() {
        final CommentSyntax comments = CommentSyntax.lineComments("#");
        final LineFormat.Builder builder = LineFormat.builder().comments(comments);
        final LineFormat first = builder.build();
        final LineFormat second = builder.entries(EntrySyntax.delimiters("=")).build();

        assertAll(
                () -> assertThat(first.comments()).isSameAs(comments),
                () -> assertThat(first.entries()).isNull(),
                () -> assertThat(second.comments()).isSameAs(comments),
                () -> assertThat(second.entries()).isEqualTo(EntrySyntax.delimiters("=")));
    }

    @Test
    @DisplayName("indentation without a head predicate requires entry syntax")
    void rejectsUnwiredIndentationWithoutEntries() {
        assertThatIllegalStateException()
                .isThrownBy(() -> LineFormat.builder().continuation(Continuation.indentation()).build())
                .withMessage("an indentation continuation needs a head predicate or an entry syntax");
    }

    @Test
    @DisplayName("entry syntax wires an absent indentation head predicate into an independent snapshot")
    void wiresIndentationEntryHeads() {
        final IndentationContinuation supplied = Continuation.indentation();
        final EntrySyntax entries = EntrySyntax.delimiters("=");
        final LineFormat format = LineFormat.builder()
                .continuation(supplied)
                .sections(SectionSyntax.brackets())
                .entries(entries)
                .build();
        final IndentationContinuation wired = (IndentationContinuation) format.continuation();
        final SourceUnit unit = SourceUnit.standalone(
                SourceText.of("x.conf", "k = a\n  b\n[s]\n  c = d"));
        final LogicalLineReader reader = format.reader(unit, Diagnostics.create());
        final List<String> texts = readTexts(reader);

        assertAll(
                () -> assertThat(wired).isNotSameAs(supplied),
                () -> assertThat(wired.headPredicate()).isNotNull(),
                () -> assertThat(Objects.requireNonNull(wired.headPredicate()).toString())
                        .isEqualTo("entry head predicate"),
                () -> assertThat(texts).containsExactly("k = a\nb", "[s]", "  c = d"));
    }

    @Test
    @DisplayName("an explicit indentation head predicate is retained and may join section text")
    void retainsExplicitIndentationPredicate() {
        final IndentationContinuation continuation = IndentationContinuation.builder()
                .headPredicate((@NotNull final String text, final int start, final int end) -> true)
                .build();
        final LineFormat format = LineFormat.builder()
                .continuation(continuation)
                .entries(EntrySyntax.delimiters("="))
                .build();
        final LogicalLineReader reader = format.reader(
                SourceUnit.standalone(SourceText.of("x.conf", "[s]\n  c = d")),
                Diagnostics.create());

        assertAll(
                () -> assertThat(format.continuation()).isSameAs(continuation),
                () -> assertThat(readTexts(reader)).containsExactly("[s]\nc = d"));
    }

    @Test
    @DisplayName("eager reading classifies a comment section and two entries in input order")
    void readsAllConfiguredShapes() {
        final CommentSyntax comments = CommentSyntax.builder()
                .lineComment("#")
                .lineComment(";")
                .inlineComment(";", CommentSyntax.InlineRule.AFTER_WHITESPACE)
                .build();
        final LineFormat format = LineFormat.builder()
                .continuation(Continuation.backslash())
                .comments(comments)
                .sections(SectionSyntax.brackets())
                .entries(EntrySyntax.builder().delimiter("=").inlineComments(comments).build())
                .build();
        final SourceUnit unit = SourceUnit.standalone(SourceText.of(
                "app.conf", "[server]\nhost = example.org\nport = 8080 ; default\n"));
        final Diagnostics diagnostics = Diagnostics.create();

        final List<ClassifiedLine> lines = format.readAll(unit, diagnostics);

        assertAll(
                () -> assertThat(lines).hasSize(3),
                () -> assertThat(lines.get(0).shape()).isInstanceOf(LineShape.Section.class),
                () -> assertThat(lines.get(1).shape()).isInstanceOf(LineShape.Entry.class),
                () -> assertThat(lines.get(2).shape()).isInstanceOf(LineShape.Entry.class),
                () -> assertThat(entryText(lines.get(1))).isEqualTo("host=example.org"),
                () -> assertThat(entryText(lines.get(2))).isEqualTo("port=8080"),
                () -> assertThatThrownBy(() -> lines.clear()).isInstanceOf(UnsupportedOperationException.class),
                () -> assertThat(diagnostics.finish().all()).isEmpty());
    }

    @Test
    @DisplayName("classification diagnostics map messages help and physical spans")
    void rendersClassificationDiagnostics() {
        final LineFormat format = LineFormat.builder()
                .sections(SectionSyntax.brackets())
                .entries(EntrySyntax.delimiters("="))
                .build();
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("app.conf", "[a\nk\n"));
        final Diagnostics diagnostics = Diagnostics.create();

        format.readAll(unit, diagnostics);
        final DiagnosticList result = diagnostics.finish();
        final String rendered = HumanRenderer.forTesting().renderToString(result, unit.map());

        assertAll(
                () -> assertThat(codeIds(result)).containsExactly("AN1005", "AN1009"),
                () -> assertThat(rendered).isEqualTo("""
                        error[AN1005]: unterminated section header
                         --> app.conf:1:1
                          |
                        1 | [a
                          | ^^
                          |
                          | = help: add `]`

                        error[AN1009]: k has no =
                         --> app.conf:2:1
                          |
                        2 | k
                          | ^
                          |
                          | = help: expected `=`

                        error: aborting due to 2 previous errors
                        """));
    }

    @Test
    @DisplayName("classification diagnostics retain every mapped message and contextual help")
    void mapsRemainingClassificationProblems() {
        final LineFormat format = LineFormat.builder()
                .sections(SectionSyntax.brackets())
                .entries(EntrySyntax.builder().delimiter("=").delimiter(":").quotes("\"").build())
                .build();
        final Diagnostics diagnostics = Diagnostics.create();

        format.readAll(SourceUnit.standalone(SourceText.of(
                "app.conf", "[]\n[a] x\n= v\nk = \"x\nbare\n")), diagnostics);
        final List<Diagnostic> reported = diagnostics.finish().all();

        assertAll(
                () -> assertThat(reported.stream().map(Diagnostic::code)
                        .map(code -> Objects.requireNonNull(code).id()).toList()).containsExactly(
                        "AN1007", "AN1006", "AN1008", "AN1011", "AN1009"),
                () -> assertThat(reported.get(0).message().toPlainString()).isEqualTo("empty section name"),
                () -> assertThat(reported.get(1).message().toPlainString())
                        .isEqualTo("unexpected text after section name"),
                () -> assertThat(reported.get(2).message().toPlainString()).isEqualTo("missing key before `=`"),
                () -> assertThat(reported.get(3).notes().getFirst().message().toPlainString())
                        .isEqualTo("add a closing `\"`"),
                () -> assertThat(reported.get(4).notes().getFirst().message().toPlainString())
                        .isEqualTo("expected one of `=`, `:`"));
    }

    @Test
    @DisplayName("continued key diagnostics retain the exact source key spelling")
    void mapsContinuedBareKeyMessage() {
        final IndentationContinuation continuation = IndentationContinuation.builder()
                .headPredicate((@NotNull final String text, final int start, final int end) -> true)
                .build();
        final LineFormat format = LineFormat.builder()
                .continuation(continuation)
                .entries(EntrySyntax.builder()
                        .delimiter("=")
                        .bareKeys(EntrySyntax.BareKeys.ALLOW)
                        .rejectContinuedBareKeys(true)
                        .build())
                .build();
        final Diagnostics diagnostics = Diagnostics.create();

        format.readAll(SourceUnit.standalone(SourceText.of("app.conf", "k\\ey\n  more")), diagnostics);
        final Diagnostic diagnostic = diagnostics.finish().all().getFirst();

        assertAll(
                () -> assertThat(Objects.requireNonNull(diagnostic.code()).id()).isEqualTo("AN1010"),
                () -> assertThat(diagnostic.message().toPlainString())
                        .isEqualTo("continuation line after `k\\ey` without a value"));
    }

    @Test
    @DisplayName("reader diagnostics precede classifier diagnostics for the same logical line")
    void ordersReaderBeforeClassifierDiagnostics() {
        final LineFormat format = LineFormat.builder()
                .continuation(Continuation.backslash())
                .sections(SectionSyntax.brackets())
                .build();
        final Diagnostics diagnostics = Diagnostics.create();

        format.readAll(
                SourceUnit.standalone(SourceText.of("app.conf", "x\\")), diagnostics);
        final DiagnosticList result = diagnostics.finish();

        assertThat(codeIds(result)).containsExactly("AN1000", "AN1013");
    }

    @Test
    @DisplayName("a joined comment-looking physical line remains entry value content unless the strategy skips it")
    void retainsJoinedCommentAsValueContent() {
        final LineFormat format = LineFormat.builder()
                .continuation(Continuation.backslash())
                .comments(CommentSyntax.lineComments("#"))
                .entries(EntrySyntax.delimiters("="))
                .build();
        final List<ClassifiedLine> lines = format.readAll(
                SourceUnit.standalone(SourceText.of("x.conf", "k = a\\\n# b")),
                Diagnostics.create());
        final ClassifiedLine line = lines.getFirst();
        final LineShape.Entry entry = (LineShape.Entry) line.shape();

        assertAll(
                () -> assertThat(line.line().text()).isEqualTo("k = a# b"),
                () -> assertThat(line.text(Objects.requireNonNull(entry.value()))).isEqualTo("a# b"));
    }

    @Test
    @DisplayName("eager reads propagate continuation strategy failures unchanged")
    void propagatesStrategyFailures() {
        final RuntimeException failure = new RuntimeException("strategy failed");
        final Continuation continuation = new Continuation() {
            /**
             * Reports no marker for the unreachable strategy path.
             *
             * @param line the physical line
             * @return {@link Continuation#NO_MARKER}
             */
            @Override
            public int markerStart(@NotNull final PhysicalLine line) {
                return NO_MARKER;
            }

            /**
             * Ends the unreachable strategy path.
             *
             * @param state the current state
             * @param next the next line
             * @return {@link Verdict#END}
             */
            @NotNull
            @Override
            public Verdict follow(@NotNull final ContinuationState state,
                    @NotNull final PhysicalLine next
            ) {
                return Verdict.END;
            }

            /**
             * Throws the strategy failure while a reader opens.
             *
             * @return no value
             * @throws RuntimeException always
             */
            @NotNull
            @Override
            public String joiner() {
                throw failure;
            }
        };
        final LineFormat format = LineFormat.builder().continuation(continuation).build();
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("x.conf", "x"));

        assertAll(
                () -> assertThatThrownBy(() -> format.readAll(unit, Diagnostics.create()))
                        .isSameAs(failure),
                () -> assertThatThrownBy(() -> format.readAll(
                        unit, Diagnostics.create(), Cancellation.NONE))
                        .isSameAs(failure));
    }

    @Test
    @DisplayName("cancellable eager reading keeps exactly the lines completed before a cancelled poll")
    void returnsPartialResultOnCancellation() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("x.conf", "a\n".repeat(2_000)));
        final CancellationSource source = CancellationSource.create();
        assertThat(source.cancel()).isTrue();
        final Diagnostics diagnostics = Diagnostics.create();

        final LineReadResult cancelled = LineFormat.plain().readAll(unit, diagnostics, source.token());
        final LineReadResult complete = LineFormat.plain().readAll(
                unit, Diagnostics.create(), Cancellation.NONE);
        source.close();

        assertAll(
                () -> assertThat(cancelled.isComplete()).isFalse(),
                () -> assertThat(cancelled.lines()).hasSize(1_023),
                () -> assertThat(complete.isComplete()).isTrue(),
                () -> assertThat(complete.lines()).hasSize(2_000));
    }

    @Test
    @DisplayName("empty input produces no line while one terminator produces one blank line")
    void handlesEmptyAndBlankInput() {
        final List<ClassifiedLine> empty = LineFormat.plain().readAll(
                SourceUnit.standalone(SourceText.of("empty.conf", "")), Diagnostics.create());
        final List<ClassifiedLine> blank = LineFormat.plain().readAll(
                SourceUnit.standalone(SourceText.of("blank.conf", "\n")), Diagnostics.create());

        assertAll(
                () -> assertThat(empty).isEmpty(),
                () -> assertThat(blank).hasSize(1),
                () -> assertThat(blank.getFirst().shape()).isEqualTo(new LineShape.Blank()));
    }

    @Test
    @DisplayName("a retained BOM is ordinary content and does not expose a section")
    void treatsRetainedBomAsContent() {
        final LineFormat format = LineFormat.builder().sections(SectionSyntax.brackets()).build();
        final Diagnostics diagnostics = Diagnostics.create();
        final List<ClassifiedLine> lines = format.readAll(
                SourceUnit.standalone(SourceText.of("x.conf", "﻿[a]")), diagnostics);

        assertAll(
                () -> assertThat(lines.getFirst().shape())
                        .isEqualTo(new LineShape.Unrecognized(
                                de.splatgames.aether.nodes.source.text.TextRange.of(0, 4))),
                () -> assertThat(codeIds(diagnostics.finish())).containsExactly("AN1013"));
    }

    @Test
    @DisplayName("a source loaded from UTF-8 bytes strips its BOM before section classification")
    void classifiesSectionAfterLoaderStripsBom() {
        final byte[] bytes = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF, '[', 'a', ']'};
        final LoadResult.Loaded loaded = (LoadResult.Loaded) SourceLoader.strict().decode("x.conf", bytes);
        final Diagnostics diagnostics = Diagnostics.create();
        final List<ClassifiedLine> lines = LineFormat.builder()
                .sections(SectionSyntax.brackets())
                .build()
                .readAll(SourceUnit.standalone(loaded.text()), diagnostics);
        final LineShape.Section section = (LineShape.Section) lines.getFirst().shape();

        assertAll(
                () -> assertThat(lines.getFirst().line().text()).isEqualTo("[a]"),
                () -> assertThat(lines.getFirst().text(section.name())).isEqualTo("a"),
                () -> assertThat(diagnostics.finish().all()).isEmpty());
    }

    @Test
    @DisplayName("builder and operation reference parameters reject null by public name")
    void rejectsNullReferences() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("x.conf", "x"));
        final Diagnostics diagnostics = Diagnostics.create();
        final LogicalLine line = Objects.requireNonNull(
                LineFormat.plain().reader(unit, Diagnostics.create()).next());

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> LineFormat.builder().continuation(null))
                        .withMessage("continuation"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> LineFormat.builder().comments(null))
                        .withMessage("comments"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> LineFormat.builder().sections(null))
                        .withMessage("sections"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> LineFormat.builder().entries(null))
                        .withMessage("entries"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> LineFormat.builder().limits(null))
                        .withMessage("limits"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> LineFormat.plain().readAll(null, diagnostics))
                        .withMessage("unit"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> LineFormat.plain().readAll(unit, null))
                        .withMessage("diagnostics"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> LineFormat.plain().readAll(
                                null, diagnostics, Cancellation.NONE))
                        .withMessage("unit"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> LineFormat.plain().readAll(
                                unit, null, Cancellation.NONE))
                        .withMessage("diagnostics"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> LineFormat.plain().readAll(unit, diagnostics, null))
                        .withMessage("cancellation"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> LineFormat.plain().reader(null, diagnostics))
                        .withMessage("unit"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> LineFormat.plain().reader(unit, null))
                        .withMessage("diagnostics"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> LineFormat.plain().reader(
                                null, diagnostics, Cancellation.NONE))
                        .withMessage("unit"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> LineFormat.plain().reader(
                                unit, null, Cancellation.NONE))
                        .withMessage("diagnostics"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> LineFormat.plain().reader(unit, diagnostics, null))
                        .withMessage("cancellation"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> LineFormat.plain().classify(null, diagnostics))
                        .withMessage("line"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> LineFormat.plain().classify(line, null))
                        .withMessage("diagnostics"));
    }

    /**
     * Drains one reader into logical text in input order.
     *
     * @param reader the reader to drain
     * @return the collected logical texts
     */
    @NotNull
    private static List<String> readTexts(@NotNull final LogicalLineReader reader) {
        final List<String> texts = new ArrayList<>();
        while (true) {
            final LogicalLine line = reader.next();
            if (line == null) {
                return texts;
            }
            texts.add(line.text());
        }
    }

    /**
     * Returns a compact key-value representation from one entry line.
     *
     * @param line the classified entry
     * @return key and value separated by an equals sign
     */
    @NotNull
    private static String entryText(@NotNull final ClassifiedLine line) {
        final LineShape.Entry entry = (LineShape.Entry) line.shape();
        return line.text(entry.key()) + '=' + line.text(Objects.requireNonNull(entry.value()));
    }

    /**
     * Extracts diagnostic code ids in emission order.
     *
     * @param diagnostics the finished diagnostics
     * @return the ordered stable ids
     */
    @NotNull
    private static List<String> codeIds(@NotNull final DiagnosticList diagnostics) {
        return diagnostics.all().stream()
                .map(Diagnostic::code)
                .map(code -> Objects.requireNonNull(code).id())
                .toList();
    }
}
