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

package de.splatgames.aether.nodes.emit;

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.format.ColumnWidth;
import de.splatgames.aether.nodes.format.Doc;
import de.splatgames.aether.nodes.format.DocPrinter;
import de.splatgames.aether.nodes.format.Docs;
import de.splatgames.aether.nodes.format.PrintOptions;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies document printing through writer normalization and mapped-region state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CodeWriterPrintTest {

    /**
     * Span used by scenarios that need one mapped annotation.
     */
    @NotNull
    private static final Span SPAN = Span.of(0, 0, 1);

    @Test
    @DisplayName("print rejects null documents printers and cancellation tokens")
    void rejectsNullArguments() {
        final CodeWriter writer = CodeWriter.create();
        final Doc doc = Docs.empty();
        final DocPrinter printer = DocPrinter.defaults();

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> writer.print(null, printer))
                        .withMessage("doc"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> writer.print(doc, null))
                        .withMessage("printer"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> writer.print(null, printer, Cancellation.NONE))
                        .withMessage("doc"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> writer.print(doc, null, Cancellation.NONE))
                        .withMessage("printer"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> writer.print(doc, printer, null))
                        .withMessage("cancellation"));
    }

    @Test
    @DisplayName("print maps a span by listener offsets when starting at column eight")
    void printsAtColumnEightWithSpanMapping() {
        final Span span = Span.of(2, 3, 8);
        final Doc doc = Docs.concat(
                Docs.text("x = "), Docs.annotated(span, Docs.text("value")), Docs.text(";"));
        final CodeWriter writer = CodeWriter.create().write("12345678");

        writer.print(doc, DocPrinter.defaults());
        final OutputSourceMap map = writer.sourceMap();

        assertAll(
                () -> assertThat(map.text()).isEqualTo("12345678x = value;"),
                () -> assertThat(map.mappings()).containsExactly(new Mapping(12, 17, span, null, 0)));
    }

    @Test
    @DisplayName("print lays out and maps annotated calls after lazy indentation")
    void printsAtLineStartAfterLazyIndentation() {
        final Span function = Span.of(0, 0, 14);
        final Span alpha = Span.of(0, 2, 7);
        final Span beta = Span.of(0, 9, 13);
        final Doc call = callDoc(function, alpha, beta);
        final CodeWriter narrow = CodeWriter.create().line("function main() {").indent();
        final CodeWriter wide = CodeWriter.create().line("function main() {").indent();

        narrow.print(call, printer(16, "\n", ColumnWidth.codePoints()));
        wide.print(call, printer(80, "\n", ColumnWidth.codePoints()));
        final OutputSourceMap narrowMap = narrow.sourceMap();
        final OutputSourceMap wideMap = wide.sourceMap();

        assertAll(
                () -> assertThat(narrowMap.text()).isEqualTo(
                        "function main() {\n    f(\n        alpha,\n        beta\n    );"),
                () -> assertThat(narrowMap.mappings()).containsExactly(
                        new Mapping(22, 59, function, "f", 0),
                        new Mapping(33, 38, alpha, null, 1),
                        new Mapping(48, 52, beta, null, 1)),
                () -> assertThat(wideMap.text()).isEqualTo("function main() {\n    f(alpha, beta);"),
                () -> assertThat(wideMap.mappings()).containsExactly(
                        new Mapping(22, 37, function, "f", 0),
                        new Mapping(24, 29, alpha, null, 1),
                        new Mapping(31, 35, beta, null, 1)));
    }

    @Test
    @DisplayName("print maps a deferred enter event at its reported offset")
    void mapsLaggingEnterByEventOffset() {
        final Doc doc = Docs.group(
                Docs.text("a"), Docs.line(), Docs.annotated(SPAN, Docs.concat(Docs.line(), Docs.text("b"))));
        final CodeWriter writer = CodeWriter.create();

        writer.print(doc, DocPrinter.defaults());

        assertAll(
                () -> assertThat(writer.toString()).isEqualTo("a  b"),
                () -> assertThat(writer.sourceMap().mappings())
                        .containsExactly(new Mapping(2, 4, SPAN, null, 0)));
    }

    @Test
    @DisplayName("print drops indentation left after a final printed break")
    void dropsTrailingIndentationOfFinalBreak() {
        final CodeWriter writer = CodeWriter.create().indent();

        writer.print(Docs.concat(Docs.text("a;"), Docs.hardLine()), DocPrinter.defaults());

        assertAll(
                () -> assertThat(writer.toString()).isEqualTo("    a;\n"),
                () -> assertThat(writer.position()).isEqualTo(new OutputPosition(7, 1, 0)));
        writer.dedent().line("}");
        assertThat(writer.toString()).isEqualTo("    a;\n}\n");
    }

    @Test
    @DisplayName("regions inside dropped final whitespace resolve after later lazy indentation")
    void resolvesRegionsInsideDroppedWhitespaceAtLineStart() {
        final CodeWriter writer = CodeWriter.create().indent();
        final Doc doc = Docs.concat(
                Docs.text("a"), Docs.hardLine(), Docs.annotated(SPAN, Docs.text("  ")));

        writer.print(doc, DocPrinter.defaults()).write("b");

        assertAll(
                () -> assertThat(writer.toString()).isEqualTo("    a\n    b"),
                () -> assertThat(writer.sourceMap().mappings())
                        .containsExactly(new Mapping(10, 10, SPAN, null, 0)));
    }

    @Test
    @DisplayName("print retains non-final and content-bearing whitespace")
    void keepsNonFinalAndUserWhitespace() {
        final CodeWriter beforeBreak = CodeWriter.create();
        final CodeWriter finalContent = CodeWriter.create();
        final CodeWriter noBreak = CodeWriter.create().write("prefix:");

        beforeBreak.print(
                Docs.concat(Docs.text("a  "), Docs.hardLine(), Docs.text("b")), DocPrinter.defaults());
        finalContent.print(
                Docs.concat(Docs.text("a"), Docs.hardLine(), Docs.text("  x  ")), DocPrinter.defaults());
        noBreak.print(Docs.text("x  "), DocPrinter.defaults());

        assertAll(
                () -> assertThat(beforeBreak.toString()).isEqualTo("a  \nb"),
                () -> assertThat(finalContent.toString()).isEqualTo("a\n  x  "),
                () -> assertThat(noBreak.toString()).isEqualTo("prefix:x  "));
    }

    @Test
    @DisplayName("print translates a CR separator without leaving pending CR state")
    void neverLeavesPendingCr() {
        final CodeWriter writer = CodeWriter.create();
        final DocPrinter crPrinter = printer(80, "\r", ColumnWidth.codePoints());

        writer.print(Docs.concat(Docs.text("a"), Docs.hardLine()), crPrinter).write("\nb");

        assertThat(writer.toString()).isEqualTo("a\n\nb");
    }

    @Test
    @DisplayName("print never merges its first content with an earlier pending CR")
    void neverMergesWithEarlierPendingCr() {
        final CodeWriter leadingBreak = CodeWriter.create().write("x\r");
        final CodeWriter leadingText = CodeWriter.create().write("x\r");

        leadingBreak.print(Docs.concat(Docs.hardLine(), Docs.text("a")), DocPrinter.defaults());
        leadingText.print(Docs.text("a"), DocPrinter.defaults()).write("\n");

        assertAll(
                () -> assertThat(leadingBreak.toString()).isEqualTo("x\n\na"),
                () -> assertThat(leadingText.toString()).isEqualTo("x\na\n"));
    }

    @Test
    @DisplayName("an empty print preserves every writer coordinate and pending CR")
    void emptyOutputLeavesWriterUnchanged() {
        final CodeWriter writer = CodeWriter.create().indent().write("x\r");
        final WriterSnapshot before = snapshot(writer);

        writer.print(Docs.empty(), DocPrinter.defaults());

        assertThat(snapshot(writer)).isEqualTo(before);
        writer.write("\n");
        assertThat(writer.toString()).isEqualTo("    x\n");
    }

    @Test
    @DisplayName("an empty annotation follows a caller region pending at a line start")
    void emptyAnnotationFollowsPendingRegionStart() {
        final Span outer = Span.of(0, 0, 2);
        final Span inner = Span.of(0, 1, 2);
        final CodeWriter writer = CodeWriter.create().indent();

        try (MappedRegion ignored = writer.mapped(outer)) {
            writer.print(Docs.annotated(inner, Docs.empty()), DocPrinter.defaults()).write("x");
        }

        assertThat(writer.sourceMap().mappings()).containsExactly(
                new Mapping(4, 5, outer, null, 0),
                new Mapping(4, 4, inner, null, 1));
    }

    @Test
    @DisplayName("a leading printed break leaves the first line blank without writer indentation")
    void leadingBreakLeavesFirstLineBlank() {
        final CodeWriter writer = CodeWriter.create().indent().indent();

        writer.print(Docs.concat(Docs.hardLine(), Docs.text("x")), DocPrinter.defaults());

        assertThat(writer.toString()).isEqualTo("\n        x");
    }

    @Test
    @DisplayName("a printed literal line resumes at column zero")
    void literalLineResumesAtColumnZero() {
        final CodeWriter writer = CodeWriter.create().indent().indent();

        writer.print(
                Docs.concat(Docs.text("a"), Docs.literalLine(), Docs.text("b")), DocPrinter.defaults());

        assertThat(writer.toString()).isEqualTo("        a\nb");
    }

    @Test
    @DisplayName("print measures the starting column with the printer column-width policy")
    void measuresStartColumnWithPrinterColumnWidth() {
        final Doc doc = Docs.group(Docs.text("ab"), Docs.line(), Docs.text("cdef"));
        final CodeWriter terminal = CodeWriter.create().write("日本");
        final CodeWriter codePoints = CodeWriter.create().write("日本");

        terminal.print(doc, printer(10, "\n", ColumnWidth.terminal(4)));
        codePoints.print(doc, printer(10, "\n", ColumnWidth.codePoints()));

        assertAll(
                () -> assertThat(terminal.toString()).isEqualTo("日本ab\n    cdef"),
                () -> assertThat(codePoints.toString()).isEqualTo("日本ab cdef"));
    }

    @Test
    @DisplayName("tab writer indentation uses the measured display column and printer root spaces")
    void tabIndentUnitUsesMeasuredColumn() {
        final CodeWriter writer = CodeWriter.create(
                CodeWriterOptions.defaults().withIndentUnit("\t")).indent().indent();
        final Doc doc = blockDoc(SPAN);

        writer.print(doc, printer(80, "\n", ColumnWidth.terminal(4)));

        assertThat(writer.toString()).isEqualTo("\t\t{\n            stmt;\n        }");
    }

    @Test
    @DisplayName("print rejects a measured starting column above ten thousand atomically")
    void rejectsStartColumnOverTenThousand() {
        final CodeWriter writer = CodeWriter.create().write("x".repeat(10_001));
        final WriterSnapshot before = snapshot(writer);

        assertThatIllegalStateException()
                .isThrownBy(() -> writer.print(Docs.text("y"), DocPrinter.defaults()))
                .withMessage("cannot print a document at column 10001: "
                        + "the document printer accepts start columns up to 10000");

        assertThat(snapshot(writer)).isEqualTo(before);
    }

    @Test
    @DisplayName("failed starting-column checks preserve a pending CR")
    void failedStartColumnChecksPreservePendingCr() {
        final CodeWriter tooWide = CodeWriter.create().write("x\r");
        final CodeWriter negative = CodeWriter.create().write("x\r");

        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> tooWide.print(Docs.text("y"), printer(80, "\n", value -> 10_001)))
                        .withMessage("cannot print a document at column 10001: "
                                + "the document printer accepts start columns up to 10000"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> negative.print(Docs.text("y"), printer(80, "\n", value -> -1)))
                        .withMessage("column measure returned a negative width: -1"));
        tooWide.write("\nb");
        negative.write("\nb");

        assertAll(
                () -> assertThat(tooWide.toString()).isEqualTo("x\nb"),
                () -> assertThat(negative.toString()).isEqualTo("x\nb"));
    }

    @Test
    @DisplayName("print accepts a measured starting column of exactly ten thousand")
    void acceptsStartColumnTenThousand() {
        final CodeWriter writer = CodeWriter.create().write("x".repeat(10_000));

        writer.print(Docs.text("y"), DocPrinter.defaults());

        assertThat(writer.toString()).isEqualTo("x".repeat(10_000) + "y");
    }

    @Test
    @DisplayName("print rejects a negative starting-column measure before mutation")
    void rejectsNegativeColumnMeasure() {
        final AtomicInteger calls = new AtomicInteger();
        final ColumnWidth negative = value -> {
            calls.incrementAndGet();
            return -1;
        };
        final CodeWriter writer = CodeWriter.create().write("x");
        final WriterSnapshot before = snapshot(writer);

        assertThatIllegalStateException()
                .isThrownBy(() -> writer.print(Docs.text("y"), printer(80, "\n", negative)))
                .withMessage("column measure returned a negative width: -1");

        assertAll(
                () -> assertThat(calls).hasValue(1),
                () -> assertThat(snapshot(writer)).isEqualTo(before));
    }

    @Test
    @DisplayName("print enforces exact maximum length after separator translation")
    void enforcesMaxLengthOnTranslatedText() {
        final CodeWriter exact = CodeWriter.create(
                CodeWriterOptions.defaults().withMaxLength(10)).write("12345");
        final CodeWriter translated = CodeWriter.create(
                CodeWriterOptions.defaults().withMaxLength(10));

        exact.print(Docs.text("67890"), DocPrinter.defaults());
        final WriterSnapshot beforeFailure = snapshot(exact);
        assertThatIllegalStateException()
                .isThrownBy(() -> exact.print(Docs.text("x"), DocPrinter.defaults()))
                .withMessage("generated text would exceed the maximum length of 10 chars");
        translated.print(
                Docs.concat(
                        Docs.text("abc"), Docs.hardLine(), Docs.text("def"), Docs.hardLine(), Docs.text("gh")),
                printer(80, "\r\n", ColumnWidth.codePoints()));

        assertAll(
                () -> assertThat(exact.toString()).isEqualTo("1234567890"),
                () -> assertThat(snapshot(exact)).isEqualTo(beforeFailure),
                () -> assertThat(translated.toString()).isEqualTo("abc\ndef\ngh"));
    }

    @Test
    @DisplayName("a failed print preserves pending CR and caller regions at a line start")
    void failedPrintPreservesPendingCrAndCallerRegionStarts() {
        final Span outer = Span.of(0, 0, 1);
        final CodeWriter writer = CodeWriter.create(
                CodeWriterOptions.defaults().withMaxLength(12)).indent().write("x\r");

        try (MappedRegion ignored = writer.mapped(outer)) {
            final WriterSnapshot before = snapshot(writer);

            assertThatIllegalStateException()
                    .isThrownBy(() -> writer.print(Docs.text("12345"), DocPrinter.defaults()))
                    .withMessage("generated text would exceed the maximum length of 12 chars");

            assertThat(snapshot(writer)).isEqualTo(before);
            writer.write("\nb");
        }

        assertAll(
                () -> assertThat(writer.toString()).isEqualTo("    x\n    b"),
                () -> assertThat(writer.sourceMap().mappings())
                        .containsExactly(new Mapping(10, 11, outer, null, 0)));
    }

    @Test
    @DisplayName("print accepts exactly the maximum mapped nesting depth")
    void acceptsMaximumNestedRegions() {
        final CodeWriter writer = CodeWriter.create();
        final ArrayList<MappedRegion> open = new ArrayList<>(65_530);
        for (int index = 0; index < 65_530; index++) {
            open.add(writer.mapped(SPAN));
        }
        Doc nested = Docs.text("x");
        for (int depth = 0; depth < 5; depth++) {
            nested = Docs.annotated(SPAN, nested);
        }

        writer.print(nested, DocPrinter.defaults());

        assertAll(
                () -> assertThat(writer.toString()).isEqualTo("x"),
                () -> assertThat(writer.openRegions()).isEqualTo(65_530));
        while (!open.isEmpty()) {
            open.removeLast().close();
        }
    }

    @Test
    @DisplayName("print rejects mapped nesting beyond the open-region limit without mutation")
    void rejectsTooManyNestedRegionsAtomically() {
        final CodeWriter writer = CodeWriter.create().write("x\r");
        final ArrayList<MappedRegion> open = new ArrayList<>(65_530);
        for (int index = 0; index < 65_530; index++) {
            open.add(writer.mapped(SPAN));
        }
        Doc nested = Docs.text("x");
        for (int depth = 0; depth < 6; depth++) {
            nested = Docs.annotated(SPAN, nested);
        }
        final Doc tooDeep = nested;
        final WriterSnapshot before = snapshot(writer);

        assertThatIllegalStateException()
                .isThrownBy(() -> writer.print(tooDeep, DocPrinter.defaults()))
                .withMessage("at most 65535 mapped regions may be open at once");

        assertThat(snapshot(writer)).isEqualTo(before);
        writer.write("\nb");
        assertThat(writer.toString()).isEqualTo("x\nb");
        while (!open.isEmpty()) {
            open.removeLast().close();
        }
    }

    @Test
    @DisplayName("print observes cancellation before measuring the starting column")
    void cancelsBeforeMeasuring() {
        final AtomicInteger calls = new AtomicInteger();
        final ColumnWidth counting = value -> {
            calls.incrementAndGet();
            return value.length();
        };
        final CancellationSource source = CancellationSource.create();
        source.cancel();
        final CodeWriter writer = CodeWriter.create().write("x\r");
        final WriterSnapshot before = snapshot(writer);

        assertThatThrownBy(() -> writer.print(Docs.text("x"), printer(80, "\n", counting), source.token()))
                .isInstanceOf(CancelledException.class);

        assertAll(
                () -> assertThat(calls).hasValue(0),
                () -> assertThat(snapshot(writer)).isEqualTo(before));
        writer.write("\nb");
        assertThat(writer.toString()).isEqualTo("x\nb");
    }

    @Test
    @DisplayName("cancellation requested during printer measurement leaves the writer unchanged")
    void cancelsMidPrintAtomically() {
        final CancellationSource source = CancellationSource.create();
        final AtomicInteger calls = new AtomicInteger();
        final ColumnWidth cancelling = value -> {
            if (calls.incrementAndGet() == 2) {
                source.cancel();
            }
            return ColumnWidth.codePoints().width(value);
        };
        final Doc doc = Docs.group(Docs.text("a"), Docs.line(), Docs.text("b"));
        final CodeWriter writer = CodeWriter.create().write("x\r");
        final WriterSnapshot before = snapshot(writer);

        assertThatThrownBy(() -> writer.print(doc, printer(8, "\n", cancelling), source.token()))
                .isInstanceOf(CancelledException.class);

        assertAll(
                () -> assertThat(calls.get()).isGreaterThanOrEqualTo(2),
                () -> assertThat(snapshot(writer)).isEqualTo(before));
        writer.write("\nb");
        assertThat(writer.toString()).isEqualTo("x\nb");
    }

    @Test
    @DisplayName("a printer column-measure failure propagates without writer mutation")
    void propagatesColumnMeasureFailureAtomically() {
        final AtomicInteger calls = new AtomicInteger();
        final IllegalArgumentException failure = new IllegalArgumentException("measure failed");
        final ColumnWidth throwing = value -> {
            if (calls.incrementAndGet() == 2) {
                throw failure;
            }
            return ColumnWidth.codePoints().width(value);
        };
        final Doc doc = Docs.group(Docs.text("a"), Docs.line(), Docs.text("b"));
        final CodeWriter writer = CodeWriter.create().write("x\r");
        final WriterSnapshot before = snapshot(writer);

        assertThatThrownBy(() -> writer.print(doc, printer(8, "\n", throwing)))
                .isSameAs(failure);

        assertThat(snapshot(writer)).isEqualTo(before);
        writer.write("\nb");
        assertThat(writer.toString()).isEqualTo("x\nb");
    }

    @Test
    @DisplayName("print ignores foreign annotations and counts only mapped annotation nesting")
    void ignoresForeignAnnotations() {
        final Span outer = Span.of(0, 0, 2);
        final Span inner = Span.of(0, 1, 2);
        final Doc doc = Docs.annotated("foreign", Docs.annotated(outer,
                Docs.annotated(42, Docs.annotated(inner, Docs.text("ab")))));
        final CodeWriter writer = CodeWriter.create();

        writer.print(doc, DocPrinter.defaults());

        assertThat(writer.sourceMap().mappings()).containsExactly(
                new Mapping(0, 2, outer, null, 0),
                new Mapping(0, 2, inner, null, 1));
    }

    @Test
    @DisplayName("print keeps empty null and absent emission annotation names distinct")
    void keepsEmitAnnotationNames() {
        final Span emptyName = Span.of(0, 0, 1);
        final Span nullName = Span.of(0, 1, 2);
        final Span bare = Span.of(0, 2, 3);
        final Doc doc = Docs.concat(
                Docs.annotated(new EmitAnnotation(emptyName, ""), Docs.text("a")),
                Docs.annotated(new EmitAnnotation(nullName, null), Docs.text("b")),
                Docs.annotated(bare, Docs.text("c")));
        final CodeWriter writer = CodeWriter.create();

        writer.print(doc, DocPrinter.defaults());

        assertThat(writer.sourceMap().mappings()).containsExactly(
                new Mapping(0, 1, emptyName, "", 0),
                new Mapping(1, 2, nullName, null, 0),
                new Mapping(2, 3, bare, null, 0));
    }

    @Test
    @DisplayName("a shared annotated document occurrence creates a mapping each time")
    void mapsSharedAnnotatedDocTwice() {
        final Doc annotated = Docs.annotated(SPAN, Docs.text("x"));
        final CodeWriter writer = CodeWriter.create();

        writer.print(Docs.concat(annotated, annotated), DocPrinter.defaults());

        assertThat(writer.sourceMap().mappings()).containsExactly(
                new Mapping(0, 1, SPAN, null, 0),
                new Mapping(1, 2, SPAN, null, 0));
    }

    @Test
    @DisplayName("printed mappings nest inside a caller region open across the call")
    void nestsInsideCallerRegions() {
        final Span caller = Span.of(0, 0, 2);
        final CodeWriter writer = CodeWriter.create().write("p");

        try (MappedRegion ignored = writer.mapped(caller)) {
            writer.print(Docs.annotated(SPAN, Docs.text("x")), DocPrinter.defaults());
        }

        assertThat(writer.sourceMap().mappings()).containsExactly(
                new Mapping(1, 2, caller, null, 0),
                new Mapping(1, 2, SPAN, null, 1));
    }

    @Test
    @DisplayName("source-map snapshots remain available after printing")
    void snapshotsAfterPrint() {
        final CodeWriter writer = CodeWriter.create();
        writer.print(Docs.annotated(SPAN, Docs.text("x")), DocPrinter.defaults());

        final OutputSourceMap first = writer.sourceMap();
        writer.write("y");
        final OutputSourceMap second = writer.sourceMap();

        assertAll(
                () -> assertThat(first.text()).isEqualTo("x"),
                () -> assertThat(first.mappings()).containsExactly(new Mapping(0, 1, SPAN, null, 0)),
                () -> assertThat(second.text()).isEqualTo("xy"),
                () -> assertThat(second.mappings()).containsExactly(new Mapping(0, 1, SPAN, null, 0)));
    }

    @Test
    @DisplayName("writer coordinates count translated printed line separators")
    void countsLinesOfPrintedText() {
        final CodeWriter writer = CodeWriter.create().indent();

        writer.print(blockDoc(SPAN), DocPrinter.defaults());

        assertAll(
                () -> assertThat(writer.toString()).isEqualTo("    {\n        stmt;\n    }"),
                () -> assertThat(writer.position()).isEqualTo(new OutputPosition(25, 2, 5)));
    }

    @Test
    @DisplayName("print translates LF CRLF and CR separators while retaining mapping offsets")
    void translatesSeparators() {
        final CodeWriter crlfToLf = CodeWriter.create().indent();
        final CodeWriter lfToCrlf = CodeWriter.create(
                CodeWriterOptions.defaults().withLineSeparator("\r\n")).indent();
        final CodeWriter crToLf = CodeWriter.create().indent();
        final Doc block = blockDoc(SPAN);

        crlfToLf.print(block, printer(80, "\r\n", ColumnWidth.codePoints()));
        lfToCrlf.print(block, printer(80, "\n", ColumnWidth.codePoints()));
        crToLf.print(block, printer(80, "\r", ColumnWidth.codePoints()));

        assertAll(
                () -> assertThat(crlfToLf.toString()).isEqualTo("    {\n        stmt;\n    }"),
                () -> assertThat(crlfToLf.sourceMap().mappings())
                        .containsExactly(new Mapping(14, 19, SPAN, null, 0)),
                () -> assertThat(lfToCrlf.toString()).isEqualTo("    {\r\n        stmt;\r\n    }"),
                () -> assertThat(lfToCrlf.sourceMap().mappings())
                        .containsExactly(new Mapping(15, 20, SPAN, null, 0)),
                () -> assertThat(crToLf.toString()).isEqualTo("    {\n        stmt;\n    }"),
                () -> assertThat(crToLf.sourceMap().mappings())
                        .containsExactly(new Mapping(14, 19, SPAN, null, 0)));
    }

    @Test
    @Timeout(60)
    @DisplayName("print transfer CPU work scales with mapped annotation count")
    void transfersManyMappedAnnotationsLinearly() {
        final int smallerCount = 80_000;
        final int largerCount = 320_000;
        final Doc annotation = Docs.annotated(SPAN, Docs.text("x"));
        final Doc warmup = Docs.concat(Collections.nCopies(10_000, annotation));
        final Doc smaller = Docs.concat(Collections.nCopies(smallerCount, annotation));
        final Doc larger = Docs.concat(Collections.nCopies(largerCount, annotation));
        final DocPrinter printer = printer(10_000, "\n", ColumnWidth.codePoints());
        CodeWriter.create().print(warmup, printer);
        for (int iteration = 0; iteration < 3; iteration++) {
            CodeWriter.create().print(smaller, printer);
            CodeWriter.create().print(larger, printer);
        }
        final AtomicReference<CodeWriter> smallerWriter = new AtomicReference<>();
        final AtomicReference<CodeWriter> largerWriter = new AtomicReference<>();

        // The least of several alternating samples: collector and compiler interruptions only ever add CPU time.
        long smallerCpuNanos = Long.MAX_VALUE;
        long largerCpuNanos = Long.MAX_VALUE;
        for (int sample = 0; sample < 5; sample++) {
            smallerCpuNanos = Math.min(smallerCpuNanos, cpuNanos(() -> {
                final CodeWriter writer = CodeWriter.create();
                writer.print(smaller, printer);
                smallerWriter.set(writer);
            }));
            largerCpuNanos = Math.min(largerCpuNanos, cpuNanos(() -> {
                final CodeWriter writer = CodeWriter.create();
                writer.print(larger, printer);
                largerWriter.set(writer);
            }));
        }
        final long smallerWork = smallerCpuNanos;
        final long largerWork = largerCpuNanos;

        assertAll(
                () -> assertThat(smallerWriter.get().length()).isEqualTo(smallerCount),
                () -> assertThat(largerWriter.get().toString()).isEqualTo("x".repeat(largerCount)),
                () -> assertThat(largerWriter.get().openRegions()).isZero(),
                () -> assertThat(largerWork)
                        .as("CPU work for four times as many mapped annotations")
                        .isLessThan(smallerWork * 9L));
    }

    @Test
    @DisplayName("print stops buffering after retained output cannot fit")
    void stopsBufferingOnceOutputCannotFit() {
        final AtomicBoolean measuredTail = new AtomicBoolean();
        final ColumnWidth recording = value -> {
            if (value.toString().contains("TAIL")) {
                measuredTail.set(true);
            }
            return ColumnWidth.codePoints().width(value);
        };
        final CodeWriter writer = CodeWriter.create(CodeWriterOptions.defaults().withMaxLength(8));
        final Doc doc = Docs.concat(Docs.text("0123456789".repeat(4)), Docs.group(Docs.text("TAIL")));

        assertThatIllegalStateException()
                .isThrownBy(() -> writer.print(doc, printer(80, "\n", recording)))
                .withMessage("generated text would exceed the maximum length of 8 chars");

        assertAll(
                () -> assertThat(measuredTail).isFalse(),
                () -> assertThat(writer.toString()).isEmpty());
    }

    @Test
    @DisplayName("print stops buffering before an unseparated trailing whitespace run can exhaust memory")
    void stopsBufferingForTrailingWhitespaceWithoutSeparator() {
        final AtomicBoolean measuredTail = new AtomicBoolean();
        final ColumnWidth recording = value -> {
            if (value.toString().contains("TAIL")) {
                measuredTail.set(true);
            }
            return ColumnWidth.codePoints().width(value);
        };
        final CodeWriter writer = CodeWriter.create(CodeWriterOptions.defaults().withMaxLength(8));
        final Doc doc = Docs.concat(Docs.text("x"), Docs.text(" ".repeat(40)), Docs.group(Docs.text("TAIL")));

        assertThatIllegalStateException()
                .isThrownBy(() -> writer.print(doc, printer(80, "\n", recording)))
                .withMessage("generated text would exceed the maximum length of 8 chars");

        assertAll(
                () -> assertThat(measuredTail).isFalse(),
                () -> assertThat(writer.toString()).isEmpty());
    }

    /**
     * Builds the mapped call used by narrow and wide layout assertions.
     *
     * @param function the enclosing call span
     * @param alpha the first argument span
     * @param beta the second argument span
     * @return an annotated grouped call document
     */
    @NotNull
    private static Doc callDoc(@NotNull final Span function, @NotNull final Span alpha, @NotNull final Span beta) {
        final Doc arguments = Docs.join(Docs.concat(Docs.text(","), Docs.line()), List.of(
                Docs.annotated(alpha, Docs.text("alpha")),
                Docs.annotated(beta, Docs.text("beta"))));
        return Docs.annotated(new EmitAnnotation(function, "f"), Docs.group(
                Docs.text("f("), Docs.indent(Docs.softLine(), arguments), Docs.softLine(), Docs.text(");")));
    }

    /**
     * Measures current-thread CPU work without using elapsed wall time.
     *
     * @param action work to measure
     * @return consumed current-thread CPU nanoseconds of one run
     * @throws AssertionError if current-thread CPU accounting is unavailable
     */
    private static long cpuNanos(@NotNull final Runnable action) {
        final ThreadMXBean bean = ManagementFactory.getThreadMXBean();
        if (!bean.isCurrentThreadCpuTimeSupported()) {
            throw new AssertionError("current-thread CPU accounting is unavailable");
        }
        if (!bean.isThreadCpuTimeEnabled()) {
            bean.setThreadCpuTimeEnabled(true);
        }
        // The CPU clock of Windows advances in steps of about 16 ms. The work repeats until it spans five steps.
        final long first = bean.getCurrentThreadCpuTime();
        long started = first;
        while (started == first) {
            started = bean.getCurrentThreadCpuTime();
        }
        final long enough = (started - first) * 5L;
        long runs = 0L;
        long spent;
        do {
            action.run();
            runs++;
            spent = bean.getCurrentThreadCpuTime() - started;
        } while (spent < enough);
        return spent / runs;
    }

    /**
     * Builds a hard-line block with one mapped statement.
     *
     * @param span the statement span
     * @return the block document
     */
    @NotNull
    private static Doc blockDoc(@NotNull final Span span) {
        return Docs.concat(
                Docs.text("{"),
                Docs.indent(Docs.hardLine(), Docs.annotated(span, Docs.text("stmt;"))),
                Docs.hardLine(),
                Docs.text("}"));
    }

    /**
     * Creates a printer for one width, separator, and column measure.
     *
     * @param width the line width
     * @param separator the printer separator
     * @param columnWidth the display-width policy
     * @return a new printer
     */
    @NotNull
    private static DocPrinter printer(final int width, @NotNull final String separator,
                                      @NotNull final ColumnWidth columnWidth) {
        return DocPrinter.create(PrintOptions.defaults()
                .withLineWidth(width)
                .withLineSeparator(separator)
                .withColumnWidth(columnWidth));
    }

    /**
     * Captures all externally observable writer state available while regions may remain open.
     *
     * @param writer the writer to capture
     * @return an immutable state value
     */
    @NotNull
    private static WriterSnapshot snapshot(@NotNull final CodeWriter writer) {
        return new WriterSnapshot(
                writer.toString(), writer.position(), writer.openRegions(), writer.indentLevel());
    }

    /**
     * Captures writer state for all-or-nothing assertions.
     *
     * @param text the generated text
     * @param position the generated coordinates
     * @param openRegions the number of open regions
     * @param indentLevel the current lazy-indentation level
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record WriterSnapshot(@NotNull String text,
            @NotNull OutputPosition position,
            int openRegions,
            int indentLevel) {
    }
}
