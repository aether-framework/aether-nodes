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

package de.splatgames.aether.nodes.format;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies group fitting, fills, suffixes, whitespace, positions, cancellation, and deep iterative printing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DocPrinterTest {

    @Test
    @DisplayName("a bracketed call breaks at width 20 and stays flat at width 80")
    void bracketedCallChoosesByWidth() {
        final Doc call = printCall();
        assertAll(
                () -> assertThat(printer(20).print(call)).isEqualTo(
                        "print(\n    alpha,\n    beta,\n    gamma\n)"),
                () -> assertThat(printer(80).print(call)).isEqualTo("print(alpha, beta, gamma)"));
    }

    @Test
    @DisplayName("an identified group selects a trailing comma only when broken")
    void identifiedGroupControlsIfBreak() {
        final GroupId id = GroupId.create("array");
        final Doc array = Docs.group(id,
                Docs.text("["),
                Docs.indent(
                        Docs.softLine(),
                        Docs.join(Docs.concat(Docs.text(","), Docs.line()),
                                List.of(Docs.text("one"), Docs.text("two"), Docs.text("three"))),
                        Docs.ifBreak(Docs.text(","), Docs.empty(), id)),
                Docs.softLine(),
                Docs.text("]"));

        assertAll(
                () -> assertThat(printer(10).print(array))
                        .isEqualTo("[\n    one,\n    two,\n    three,\n]"),
                () -> assertThat(printer(80).print(array)).isEqualTo("[one, two, three]"));
    }

    @Test
    @DisplayName("fill packs words independently at widths 20 and 10")
    void fillPacksWords() {
        final Doc fill = Docs.fill(List.of(
                Docs.text("lorem"), Docs.line(), Docs.text("ipsum"), Docs.line(), Docs.text("dolor"),
                Docs.line(), Docs.text("sit"), Docs.line(), Docs.text("amet"), Docs.line(),
                Docs.text("consectetur")));
        assertAll(
                () -> assertThat(printer(20).print(fill))
                        .isEqualTo("lorem ipsum dolor\nsit amet consectetur"),
                () -> assertThat(printer(10).print(fill))
                        .isEqualTo("lorem\nipsum\ndolor sit\namet\nconsectetur"),
                () -> assertThat(printer(10).print(Docs.fill(List.of(
                        Docs.text("aa"), Docs.line(), Docs.text("bb"), Docs.line(),
                        Docs.text("cc"), Docs.line(), Docs.text("dd")))))
                        .isEqualTo("aa bb cc\ndd"));
    }

    @Test
    @DisplayName("fill accepts empty odd and even part counts")
    void fillAcceptsEveryPartCount() {
        assertAll(
                () -> assertThat(printer(80).print(Docs.fill(List.of()))).isEmpty(),
                () -> assertThat(printer(80).print(Docs.fill(List.of(Docs.text("a"))))).isEqualTo("a"),
                () -> assertThat(printer(80).print(Docs.fill(List.of(Docs.text("a"), Docs.line()))))
                        .isEqualTo("a "));
    }

    @Test
    @DisplayName("a hard line encountered flat makes the next group remeasure")
    void hardLineRemeasuresNextGroup() {
        final Doc doc = Docs.fill(List.of(
                Docs.concat(Docs.text("aa"), Docs.hardLine(), Docs.text("b")),
                Docs.line(),
                Docs.group(Docs.text("ccc"), Docs.line(), Docs.text("ddd"))));
        assertThat(printer(8).print(doc)).isEqualTo("aa\nb ccc\nddd");
    }

    @Test
    @DisplayName("group fitting accepts exact width and breaks one column beyond it")
    void exactWidthFits() {
        final Doc doc = Docs.group(Docs.text("ab"), Docs.line(), Docs.text("cd"));
        final Doc overWide = Docs.group(Docs.text("abcdef"), Docs.line(), Docs.text("x"));
        assertAll(
                () -> assertThat(printer(5).print(doc)).isEqualTo("ab cd"),
                () -> assertThat(printer(4).print(doc)).isEqualTo("ab\ncd"),
                () -> assertThat(printer(3).print(overWide)).isEqualTo("abcdef\nx"));
    }

    @Test
    @DisplayName("break propagation traverses the unused if-break branch")
    void ifBreakBranchesParticipateInPropagation() {
        final Doc doc = Docs.group(
                Docs.text("a"),
                Docs.ifBreak(Docs.text("B"), Docs.concat(Docs.text("f"), Docs.hardLine(), Docs.text("g"))),
                Docs.line(),
                Docs.text("z"));
        assertThat(printer(80).print(doc)).isEqualTo("aB\nz");
    }

    @Test
    @DisplayName("if-break resolves later missing flat and broken group identities")
    void ifBreakResolvesGroupModes() {
        final GroupId later = GroupId.create("later");
        final GroupId flat = GroupId.create("flat");
        final GroupId broken = GroupId.create("broken");
        final Doc referencesLater = Docs.concat(
                Docs.ifBreak(Docs.text("broken"), Docs.text("flat"), later),
                Docs.group(later, Docs.text("x"), Docs.hardLine(), Docs.text("y")));
        final Doc referencesFlat = Docs.concat(
                Docs.group(flat, Docs.text("a")),
                Docs.ifBreak(Docs.text("B"), Docs.text("F"), flat));
        final Doc referencesBroken = Docs.concat(
                Docs.group(broken, Docs.text("abcd"), Docs.softLine()),
                Docs.ifBreak(Docs.text("B"), Docs.text("F"), broken));

        assertAll(
                () -> assertThat(printer(80).print(referencesLater)).isEqualTo("flatx\ny"),
                () -> assertThat(printer(80).print(referencesFlat)).isEqualTo("aF"),
                () -> assertThat(printer(3).print(referencesBroken)).isEqualTo("abcd\nB"));
    }

    @Test
    @DisplayName("line suffixes flush at end before a line and at a boundary in registration order")
    void lineSuffixesFlushInOrder() {
        final Doc atEnd = Docs.concat(Docs.text("a"), Docs.lineSuffix(Docs.text(" // c")));
        final Doc beforeLine = Docs.concat(Docs.text("a"), Docs.lineSuffix(Docs.text(" // c")),
                Docs.text(";"), Docs.hardLine(), Docs.text("b"));
        final Doc noSuffix = Docs.concat(Docs.text("a"), Docs.lineSuffixBoundary(), Docs.text("b"));
        final Doc atBoundary = Docs.concat(Docs.text("a"), Docs.lineSuffix(Docs.text(" // c")),
                Docs.lineSuffixBoundary(), Docs.text("b"));
        final Doc twoSuffixes = Docs.concat(Docs.text("a"), Docs.lineSuffix(Docs.text("1")),
                Docs.lineSuffix(Docs.text("2")), Docs.hardLine(), Docs.text("b"));

        assertAll(
                () -> assertThat(printer(80).print(atEnd)).isEqualTo("a // c"),
                () -> assertThat(printer(80).print(beforeLine)).isEqualTo("a; // c\nb"),
                () -> assertThat(printer(80).print(noSuffix)).isEqualTo("ab"),
                () -> assertThat(printer(80).print(atBoundary)).isEqualTo("a // c\nb"),
                () -> assertThat(printer(80).print(twoSuffixes)).isEqualTo("a12\nb"));
    }

    @Test
    @DisplayName("a suffix boundary inside a fitting group makes the group break")
    void suffixBoundaryPreventsFlatGroupFitting() {
        final Doc doc = Docs.concat(Docs.text("a"), Docs.lineSuffix(Docs.text("//c")),
                Docs.group(Docs.text("b"), Docs.line(), Docs.lineSuffixBoundary(), Docs.text("c")));

        assertThat(printer(80).print(doc)).isEqualTo("ab//c\nc");
    }

    @Test
    @DisplayName("generated whitespace is dropped before lines and retained at end")
    void generatedWhitespaceHasDeferredSemantics() {
        assertAll(
                () -> assertThat(printer(80).print(Docs.indent(
                        Docs.text("x"), Docs.hardLine(), Docs.hardLine(), Docs.text("y"))))
                        .isEqualTo("x\n\n    y"),
                () -> assertThat(printer(80).print(Docs.indent(
                        Docs.hardLine(), Docs.text(""), Docs.hardLine(), Docs.text("x"))))
                        .isEqualTo("\n\n    x"),
                () -> assertThat(printer(80).print(Docs.group(
                        Docs.text("a "), Docs.hardLine(), Docs.text("b"))))
                        .isEqualTo("a \nb"),
                () -> assertThat(printer(80).print(Docs.group(Docs.text("a"), Docs.line())))
                        .isEqualTo("a "),
                () -> assertThat(printer(80).print(Docs.indent(Docs.text("a"), Docs.hardLine())))
                        .isEqualTo("a\n    "));
    }

    @Test
    @DisplayName("nested forced groups propagate and literal lines return to column zero")
    void forcedGroupsAndLiteralLines() {
        final Doc forced = Docs.group(Docs.text("a"), Docs.line(),
                Docs.breakingGroup(Docs.text("b"), Docs.line(), Docs.text("c")));
        final Doc literal = Docs.indent(Docs.text("a"), Docs.hardLine(), Docs.text("b"),
                Docs.literalLine(), Docs.text("c"), Docs.hardLine(), Docs.text("d"));

        assertAll(
                () -> assertThat(printer(80).print(forced)).isEqualTo("a\nb\nc"),
                () -> assertThat(printer(80).print(literal)).isEqualTo("a\n    b\nc\n    d"),
                () -> assertThat(printer(80).print(Docs.indent(Docs.literalText("a\nb"))))
                        .isEqualTo("a\nb"));
    }

    @Test
    @DisplayName("nested groups independently stay flat or break")
    void nestedGroupsChooseIndependently() {
        final Doc doc = Docs.group(
                Docs.text("f("),
                Docs.indent(Docs.softLine(), Docs.group(
                        Docs.text("g("),
                        Docs.indent(Docs.softLine(), Docs.text("aaaa"), Docs.text(","),
                                Docs.line(), Docs.text("bbbb")),
                        Docs.softLine(), Docs.text(")"))),
                Docs.softLine(), Docs.text(")"));

        assertAll(
                () -> assertThat(printer(10).print(doc))
                        .isEqualTo("f(\n    g(\n        aaaa,\n        bbbb\n    )\n)"),
                () -> assertThat(printer(20).print(doc)).isEqualTo("f(g(aaaa, bbbb))"));
    }

    @Test
    @DisplayName("tab and alignment nesting renders the documented indentation forms")
    void tabsAndAlignsRender() {
        final PrintOptions tabs = PrintOptions.defaults().withTabs(true).withTabWidth(4);
        final Doc trailingAlign = Docs.indent(Docs.indent(Docs.align(2,
                Docs.concat(Docs.hardLine(), Docs.text("x")))));
        final Doc pendingAlign = Docs.align(2, Docs.indent(
                Docs.concat(Docs.hardLine(), Docs.text("x"))));
        final Doc spaces = Docs.indent(Docs.align(2, Docs.indent(
                Docs.concat(Docs.hardLine(), Docs.text("x")))));

        assertAll(
                () -> assertThat(DocPrinter.create(tabs).print(trailingAlign)).isEqualTo("\n\t\t  x"),
                () -> assertThat(DocPrinter.create(tabs).print(pendingAlign)).isEqualTo("\n\t\tx"),
                () -> assertThat(printer(80).print(spaces)).isEqualTo("\n          x"));
    }

    @Test
    @DisplayName("column measures can change group decisions")
    void columnMeasuresChangeLayout() {
        final Doc doc = Docs.group(Docs.text("日本日本"), Docs.line(), Docs.text("x"));
        final PrintOptions codePoints = PrintOptions.defaults().withLineWidth(9);
        final PrintOptions terminal = codePoints.withColumnWidth(ColumnWidth.terminal(4));
        assertAll(
                () -> assertThat(DocPrinter.create(codePoints).print(doc)).isEqualTo("日本日本 x"),
                () -> assertThat(DocPrinter.create(terminal).print(doc)).isEqualTo("日本日本\nx"));
    }

    @Test
    @DisplayName("start indent participates in fitting and is emitted after non-literal breaks")
    void startIndentParticipatesInLayout() {
        final Doc doc = Docs.group(Docs.text("abc"), Docs.line(), Docs.text("de"));
        final StringBuilder atFour = new StringBuilder();
        final StringBuilder atFive = new StringBuilder();
        final StringBuilder annotated = new StringBuilder();
        final ArrayList<String> events = new ArrayList<>();
        printer(10).print(doc, atFour, 4, DocPrintListener.none(), Cancellation.NONE);
        printer(10).print(doc, atFive, 5, DocPrintListener.none(), Cancellation.NONE);
        printer(80).print(Docs.concat(Docs.text("a"), Docs.hardLine(),
                Docs.annotated("X", Docs.text("b"))), annotated, 4, listener(events), Cancellation.NONE);

        assertAll(
                () -> assertThat(atFour).hasToString("abc de"),
                () -> assertThat(atFive).hasToString("abc\n     de"),
                () -> assertThat(annotated).hasToString("a\n    b"),
                () -> assertThat(events).containsExactly("enter X @6(1:4)", "exit X @7(1:5)"),
                () -> {
                    final StringBuilder literal = new StringBuilder();
                    printer(80).print(Docs.indent(Docs.text("a"), Docs.hardLine(), Docs.text("b"),
                            Docs.literalLine(), Docs.text("c")), literal, 4,
                            DocPrintListener.none(), Cancellation.NONE);
                    assertThat(literal).hasToString("a\n        b\nc");
                });
    }

    @Test
    @DisplayName("listener events are nested and use output-relative UTF-16 coordinates")
    void listenerCoordinatesAreOutputRelative() {
        final StringBuilder output = new StringBuilder();
        final ArrayList<String> events = new ArrayList<>();
        final Doc doc = Docs.concat(Docs.text("x = "), Docs.annotated("value", Docs.text("42")), Docs.text(";"));
        printer(80).print(doc, output, 0, listener(events), Cancellation.NONE);

        final StringBuilder suffixOutput = new StringBuilder();
        final ArrayList<String> suffixEvents = new ArrayList<>();
        final Doc suffix = Docs.concat(Docs.text("a"),
                Docs.lineSuffix(Docs.annotated("S", Docs.text("//c"))),
                Docs.text("b"), Docs.hardLine(), Docs.text("d"));
        printer(80).print(suffix, suffixOutput, 0, listener(suffixEvents), Cancellation.NONE);

        assertAll(
                () -> assertThat(output).hasToString("x = 42;"),
                () -> assertThat(events).containsExactly("enter value @4(0:4)", "exit value @6(0:6)"),
                () -> assertThat(suffixOutput).hasToString("ab//c\nd"),
                () -> assertThat(suffixEvents).containsExactly("enter S @2(0:2)", "exit S @5(0:5)"));
    }

    @Test
    @DisplayName("an annotation starts after whitespace pending before it but includes its own flat space")
    void listenerEnterDefersOnlyExistingWhitespace() {
        final StringBuilder output = new StringBuilder();
        final ArrayList<String> events = new ArrayList<>();
        final Doc doc = Docs.indent(Docs.text("a"), Docs.hardLine(), Docs.group(
                Docs.annotated("X", Docs.concat(Docs.line(), Docs.text("b")))));

        printer(80).print(doc, output, 0, listener(events), Cancellation.NONE);

        assertAll(
                () -> assertThat(output).hasToString("a\n     b"),
                () -> assertThat(events).containsExactly("enter X @6(1:4)", "exit X @8(1:6)"));
    }

    @Test
    @DisplayName("CRLF and CR separators preserve configured text and reset listener columns")
    void separatorsAreExact() {
        final Doc doc = Docs.concat(Docs.text("a"), Docs.hardLine(), Docs.annotated("X", Docs.text("b")));
        final ArrayList<String> events = new ArrayList<>();
        final StringBuilder crlf = new StringBuilder();
        DocPrinter.create(PrintOptions.defaults().withLineSeparator("\r\n"))
                .print(doc, crlf, 0, listener(events), Cancellation.NONE);

        assertAll(
                () -> assertThat(crlf).hasToString("a\r\nb"),
                () -> assertThat(events).containsExactly("enter X @3(1:0)", "exit X @4(1:1)"),
                () -> assertThat(DocPrinter.create(PrintOptions.defaults().withLineSeparator("\r")).print(doc))
                        .isEqualTo("a\rb"));
    }

    @Test
    @DisplayName("string and appendable overloads produce identical deterministic output")
    void overloadsAreEquivalentAndDeterministic() {
        final DocPrinter printer = printer(20);
        final Doc doc = printCall();
        final String first = printer.print(doc);
        final String second = printer.print(doc, Cancellation.NONE);
        final StringBuilder appended = new StringBuilder();
        printer.print(doc, appended, 0, DocPrintListener.none(), Cancellation.NONE);

        assertAll(
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(appended).hasToString(first),
                () -> assertThat(printer.print(doc)).isEqualTo(first),
                () -> assertThat(printer).hasToString("DocPrinter[" + printer.options() + "]"));
    }

    @Test
    @DisplayName("shared documents print once per occurrence and emit one listener pair per occurrence")
    void sharedDocumentsRemainOccurrenceBased() {
        final Doc annotated = Docs.annotated("X", Docs.text("a"));
        final Doc doc = Docs.concat(annotated, annotated);
        final ArrayList<String> events = new ArrayList<>();
        final StringBuilder output = new StringBuilder();
        printer(80).print(doc, output, 0, listener(events), Cancellation.NONE);

        assertAll(
                () -> assertThat(output).hasToString("aa"),
                () -> assertThat(events).containsExactly(
                        "enter X @0(0:0)", "exit X @1(0:1)",
                        "enter X @1(0:1)", "exit X @2(0:2)"));
    }

    @Test
    @DisplayName("invalid arguments are rejected before the destination is touched")
    void invalidArgumentsAreAtomic() {
        final StringBuilder output = new StringBuilder("prefix");
        final DocPrinter printer = printer(80);
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> printer.print(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> printer.print(Docs.empty(), null)),
                () -> assertThatNullPointerException().isThrownBy(() -> printer.print(
                        null, output, 0, DocPrintListener.none(), Cancellation.NONE)).withMessage("doc"),
                () -> assertThatNullPointerException().isThrownBy(() -> printer.print(
                        Docs.empty(), null, 0, DocPrintListener.none(), Cancellation.NONE)).withMessage("out"),
                () -> assertThatNullPointerException().isThrownBy(() -> printer.print(
                        Docs.empty(), output, 0, null, Cancellation.NONE)).withMessage("listener"),
                () -> assertThatNullPointerException().isThrownBy(() -> printer.print(
                        Docs.empty(), output, 0, DocPrintListener.none(), null)).withMessage("cancellation"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> printer.print(
                        Docs.empty(), output, -1, DocPrintListener.none(), Cancellation.NONE))
                        .withMessage("startIndent must be in [0, 10000]: -1"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> printer.print(
                        Docs.empty(), output, 10_001, DocPrintListener.none(), Cancellation.NONE))
                        .withMessage("startIndent must be in [0, 10000]: 10001"),
                () -> assertThat(output).hasToString("prefix"));
    }

    @Test
    @DisplayName("negative column widths fail and measure exceptions propagate unchanged")
    void brokenColumnMeasuresFail() {
        final ColumnWidth negative = _ -> -1;
        final RuntimeException failure = new RuntimeException("measure failed");
        final ColumnWidth throwing = _ -> {
            throw failure;
        };
        final Doc doc = Docs.group(Docs.text("x"), Docs.line(), Docs.text("y"));

        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> DocPrinter.create(
                                PrintOptions.defaults().withColumnWidth(negative)).print(doc))
                        .withMessageContaining("returned negative width: -1"),
                () -> assertThatThrownBy(() -> DocPrinter.create(
                        PrintOptions.defaults().withColumnWidth(throwing)).print(doc)).isSameAs(failure));
    }

    @Test
    @DisplayName("listener exceptions propagate unchanged")
    void listenerExceptionPropagates() {
        final RuntimeException failure = new RuntimeException("listener failed");
        final DocPrintListener listener = new DocPrintListener() {
            @Override
            public void enter(@NotNull final Object annotation, @NotNull final PrintPosition position) {
                throw failure;
            }
        };
        assertThatThrownBy(() -> printer(80).print(Docs.annotated("x", Docs.text("a")),
                new StringBuilder(), 0, listener, Cancellation.NONE)).isSameAs(failure);
    }

    @Test
    @DisplayName("appendable I/O exceptions are wrapped with their original cause")
    void appendableExceptionIsWrapped() {
        final IOException failure = new IOException("rejected");
        final Appendable out = new Appendable() {
            @NotNull
            @Override
            public Appendable append(@NotNull final CharSequence sequence) throws IOException {
                throw failure;
            }

            @NotNull
            @Override
            public Appendable append(@NotNull final CharSequence sequence, final int start, final int end)
                    throws IOException {
                throw failure;
            }

            @NotNull
            @Override
            public Appendable append(final char character) throws IOException {
                throw failure;
            }
        };
        assertThatThrownBy(() -> printer(80).print(Docs.text("x"), out, 0,
                DocPrintListener.none(), Cancellation.NONE))
                .isInstanceOf(UncheckedIOException.class)
                .hasCause(failure);
    }

    @Test
    @DisplayName("already requested cancellation occurs before output")
    void cancellationBeforeWorkLeavesOutputEmpty() {
        final StringBuilder output = new StringBuilder();
        assertThatThrownBy(() -> printer(80).print(Docs.text("x"), output, 0,
                DocPrintListener.none(), () -> true)).isInstanceOf(CancelledException.class);
        assertThat(output).isEmpty();
    }

    @Test
    @DisplayName("cancellation is observed within the next 1024 traversal steps")
    void cancellationIsPolledDuringTraversal() {
        final ArrayList<Doc> parts = new ArrayList<>();
        for (int index = 0; index < 100_000; index++) {
            parts.add(Docs.text("x"));
        }
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> polls.incrementAndGet() >= 2;

        assertThatThrownBy(() -> printer(80).print(Docs.concat(parts), cancellation))
                .isInstanceOf(CancelledException.class);
        assertThat(polls).hasValue(2);
    }

    @Test
    @DisplayName("cancellation requested while printing is observed at the print-loop cadence")
    void cancellationIsPolledDuringPrinting() {
        final ArrayList<Doc> parts = new ArrayList<>();
        for (int index = 0; index < 100_000; index++) {
            parts.add(Docs.text("x"));
        }
        final AtomicBoolean cancelled = new AtomicBoolean();
        final ColumnWidth measure = text -> {
            cancelled.set(true);
            return text.length();
        };
        final DocPrinter printer = DocPrinter.create(PrintOptions.defaults().withColumnWidth(measure));
        final StringBuilder output = new StringBuilder();

        assertThatThrownBy(() -> printer.print(Docs.concat(parts), output, 0,
                DocPrintListener.none(), cancelled::get)).isInstanceOf(CancelledException.class);
        assertThat(output).isNotEmpty().hasSizeLessThan(100_000);
    }

    @Test
    @DisplayName("one printer can serve two threads concurrently")
    void printerIsThreadSafe() throws InterruptedException {
        final DocPrinter printer = printer(6);
        final Doc firstDoc = Docs.group(Docs.text("aa"), Docs.line(), Docs.text("bb"));
        final Doc secondDoc = Docs.group(Docs.text("cccc"), Docs.line(), Docs.text("d"));
        final AtomicReference<String> first = new AtomicReference<>();
        final AtomicReference<String> second = new AtomicReference<>();
        final Thread firstThread = new Thread(() -> first.set(printer.print(firstDoc)), "format-first");
        final Thread secondThread = new Thread(() -> second.set(printer.print(secondDoc)), "format-second");

        firstThread.start();
        secondThread.start();
        firstThread.join(60_000L);
        secondThread.join(60_000L);

        assertAll(
                () -> assertThat(firstThread.isAlive()).isFalse(),
                () -> assertThat(secondThread.isAlive()).isFalse(),
                () -> assertThat(first).hasValue(printer.print(firstDoc)),
                () -> assertThat(second).hasValue(printer.print(secondDoc)));
    }

    @Test
    @DisplayName("one hundred thousand nested indents print on a small thread stack")
    void deepIndentPrintingIsIterative() throws InterruptedException {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                Doc doc = Docs.text("x");
                for (int depth = 0; depth < 100_000; depth++) {
                    doc = new Doc.Indent(doc);
                }
                assertThat(printer(80).print(doc)).isEqualTo("x");
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        }, "deep-doc-print", 256L * 1_024L);

        thread.start();
        thread.join(60_000L);

        assertAll(
                () -> assertThat(thread.isAlive()).as("deep print thread finished").isFalse(),
                () -> assertThat(failure.get()).isNull());
    }

    @Test
    @DisplayName("one hundred thousand nested groups and concats print on a small thread stack")
    void deepGroupAndConcatPrintingIsIterative() throws InterruptedException {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                Doc groups = Docs.text("x");
                Doc concats = Docs.text("x");
                for (int depth = 0; depth < 100_000; depth++) {
                    groups = new Doc.Group(groups, false, null);
                    concats = new Doc.Concat(List.of(concats));
                }
                final Doc nestedGroups = groups;
                final Doc nestedConcats = concats;
                assertAll(
                        () -> assertThat(printer(80).print(nestedGroups)).isEqualTo("x"),
                        () -> assertThat(printer(80).print(nestedConcats)).isEqualTo("x"));
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        }, "deep-group-concat-print", 256L * 1_024L);

        thread.start();
        thread.join(60_000L);

        assertAll(
                () -> assertThat(thread.isAlive()).as("deep print thread finished").isFalse(),
                () -> assertThat(failure.get()).isNull());
    }

    @Test
    @DisplayName("known flat widths traverse annotated aligned and indented contents")
    void knownFlatWidthsTraverseStructuralWrappers() {
        final Doc doc = Docs.group(Docs.annotated("wide", Docs.align(2,
                Docs.indent(Docs.text("x".repeat(81))))));

        assertThat(printer(80).print(doc)).hasSize(81);
    }

    @Test
    @DisplayName("known flat widths reuse one shared structural subtree")
    void knownFlatWidthsReuseSharedSubtrees() {
        final Doc shared = Docs.indent(Docs.text("x".repeat(81)));
        final Doc doc = Docs.group(Docs.concat(shared, shared));

        assertThat(printer(80).print(doc)).hasSize(162);
    }

    @Test
    @DisplayName("a group known to fit an empty line still measures the remaining width")
    void knownFlatWidthsStillMeasureRemainingSpace() {
        final Doc doc = Docs.concat(Docs.text("a"),
                Docs.group(Docs.text("b"), Docs.line(), Docs.text("c")));

        assertThat(printer(3).print(doc)).isEqualTo("ab\nc");
    }

    @Test
    @DisplayName("flat widths cap one column beyond the configured line width")
    void knownFlatWidthsCapBeyondTheLineWidth() {
        final Doc doc = Docs.group(Docs.concat(Docs.text("x".repeat(81)), Docs.text("ignored")));

        assertThat(printer(80).print(doc)).hasSize(88).endsWith("ignored");
    }

    @Test
    @DisplayName("the fitting command budget breaks a deeply wrapped group")
    void fittingBudgetBreaksDeeplyWrappedGroup() {
        Doc contents = Docs.text("b");
        for (int depth = 0; depth < 100_000; depth++) {
            contents = Docs.indent(contents);
        }
        final Doc doc = Docs.group(Docs.text("a"), Docs.line(), contents);

        assertThat(printer(80).print(doc)).isEqualTo("a\nb");
    }

    @Test
    @Timeout(60)
    @DisplayName("a one-megabyte over-wide text wrapped in nested groups remains linear")
    void deeplyNestedOverWideGroupsRemainLinear() {
        Doc doc = Docs.text("x".repeat(1_000_000));
        for (int depth = 0; depth < 100_000; depth++) {
            doc = new Doc.Group(doc, false, null);
        }

        assertThat(printer(80).print(doc)).hasSize(1_000_000);
    }

    @Test
    @Timeout(60)
    @DisplayName("a fill of one hundred thousand words remains linear")
    void largeFillRemainsLinear() {
        final ArrayList<Doc> parts = new ArrayList<>(199_999);
        for (int word = 0; word < 100_000; word++) {
            if (word > 0) {
                parts.add(Docs.line());
            }
            parts.add(Docs.text("w" + word % 10));
        }

        final String result = printer(80).print(Docs.fill(parts));

        assertAll(
                () -> assertThat(result).hasSize(299_999),
                () -> assertThat(result.lines()).hasSize(3_704),
                () -> assertThat(result).startsWith("w0 w1 w2").endsWith("w7 w8 w9"));
    }

    /**
     * Builds the shared bracketed-call scenario.
     *
     * @return the call document
     */
    @NotNull
    private static Doc printCall() {
        return Docs.concat(
                Docs.text("print"),
                Docs.bracketed("(", Docs.join(Docs.concat(Docs.text(","), Docs.line()),
                        List.of(Docs.text("alpha"), Docs.text("beta"), Docs.text("gamma"))), ")"));
    }

    /**
     * Creates a printer with one line width and otherwise default settings.
     *
     * @param width the line width
     * @return the configured printer
     */
    @NotNull
    private static DocPrinter printer(final int width) {
        return DocPrinter.create(PrintOptions.defaults().withLineWidth(width));
    }

    /**
     * Creates a listener that stores compact literal event strings.
     *
     * @param events the destination event list
     * @return a listener writing into {@code events}
     */
    @NotNull
    private static DocPrintListener listener(@NotNull final ArrayList<String> events) {
        return new DocPrintListener() {
            @Override
            public void enter(@NotNull final Object annotation, @NotNull final PrintPosition position) {
                events.add("enter " + annotation + " @" + coordinates(position));
            }

            @Override
            public void exit(@NotNull final Object annotation, @NotNull final PrintPosition position) {
                events.add("exit " + annotation + " @" + coordinates(position));
            }
        };
    }

    /**
     * Formats one listener position for literal expectations.
     *
     * @param position the event position
     * @return offset followed by line and column
     */
    @NotNull
    private static String coordinates(@NotNull final PrintPosition position) {
        return position.offset() + "(" + position.line() + ":" + position.column() + ")";
    }
}
