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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.format.ColumnWidth;
import de.splatgames.aether.nodes.format.Doc;
import de.splatgames.aether.nodes.format.DocPrintListener;
import de.splatgames.aether.nodes.format.DocPrinter;
import de.splatgames.aether.nodes.format.Docs;
import de.splatgames.aether.nodes.format.PrintOptions;
import de.splatgames.aether.nodes.format.PrintPosition;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes document printing against direct printer output and annotation events.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CodeWriterPrintFuzzTest {

    /**
     * Text leaves available to the bounded document generator.
     */
    @NotNull
    private static final List<String> TEXTS = List.of("a", "bb", " ", "\t", "é", "😀", "");

    /**
     * Prelude fragments that exercise writer normalization and pending CR state.
     */
    @NotNull
    private static final List<String> PRELUDES = List.of("", "x", "\r", "\n", "\r\n", "日本", "😀", "\t");

    /**
     * Source-unit id reserved for annotations inside generated documents.
     */
    private static final int PRINT_UNIT = 7;

    /**
     * Source-unit id reserved for caller regions surrounding a print.
     */
    private static final int CALLER_UNIT = 8;

    @FuzzTest
    @DisplayName("random prints agree with direct printer output mappings and writer coordinates")
    void randomPrints(@NotNull final FuzzedDataProvider data) {
        exercise(new Input(data.consumeRemainingAsBytes()));
    }

    @Test
    @DisplayName("committed fuzz seeds reach a print with at least one mapping")
    void committedSeedsReachMappedPrints() throws IOException {
        for (final String seed : List.of("flat", "broken-crlf", "tabs-and-annotations", "pending-cr")) {
            final String resource = "/de/splatgames/aether/nodes/emit/"
                    + "CodeWriterPrintFuzzTestInputs/randomPrints/" + seed;
            try (InputStream input = Objects.requireNonNull(
                    CodeWriterPrintFuzzTest.class.getResourceAsStream(resource), resource)) {
                final PrintResult result = exercise(new Input(input.readAllBytes()));
                assertThat(result.mappingCount()).as(seed).isGreaterThan(1);
                assertSeedShape(seed, result);
            }
        }
    }

    /**
     * Proves that one committed input reaches the shape captured by its filename.
     *
     * @param seed the committed seed basename
     * @param result the completed scenario details
     */
    private static void assertSeedShape(@NotNull final String seed, @NotNull final PrintResult result) {
        switch (seed) {
            case "flat" -> assertThat(result.raw()).doesNotContain("\r", "\n");
            case "broken-crlf" -> {
                assertThat(result.printerSeparator()).isEqualTo("\r\n");
                assertThat(result.raw()).contains("\r\n");
            }
            case "tabs-and-annotations" -> assertThat(result.raw()).contains("\t");
            case "pending-cr" -> {
                assertThat(result.forcesPendingCr()).isTrue();
                assertThat(result.raw()).contains("\n");
            }
            default -> throw new AssertionError("unrecognized committed seed: " + seed);
        }
    }

    /**
     * Executes one bounded differential scenario.
     *
     * @param data the fuzz input provider
     * @return details used by seed replay to prove its intended generated shape
     */
    @NotNull
    private static PrintResult exercise(@NotNull final Input data) {
        final String indentUnit = data.nextBoolean() ? "  " : "\t";
        final String writerSeparator = data.nextBoolean() ? "\n" : "\r\n";
        final CodeWriterOptions writerOptions = CodeWriterOptions.defaults()
                .withIndentUnit(indentUnit)
                .withLineSeparator(writerSeparator);
        final CodeWriter writer = CodeWriter.create(writerOptions);
        final boolean forcesPendingCr = applyPrelude(writer, data);

        final ArrayList<Span> callerSpans = new ArrayList<>();
        final ArrayList<MappedRegion> callerRegions = new ArrayList<>();
        final int callerCount = data.nextInt(0, 4);
        for (int index = 0; index < callerCount; index++) {
            final Span span = Span.of(CALLER_UNIT, index, index + 1);
            callerSpans.add(span);
            callerRegions.add(writer.mapped(span, data.nextBoolean() ? "caller" + index : null));
        }

        final GeneratedDoc generated = generateDoc(data);
        final String printerSeparator = switch (data.nextInt(0, 2)) {
            case 0 -> "\n";
            case 1 -> "\r\n";
            default -> "\r";
        };
        final ColumnWidth columnWidth = data.nextBoolean()
                ? ColumnWidth.codePoints()
                : ColumnWidth.terminal(4);
        final PrintOptions printOptions = PrintOptions.defaults()
                .withLineWidth(data.nextInt(1, 40))
                .withLineSeparator(printerSeparator)
                .withTabs(data.nextBoolean())
                .withColumnWidth(columnWidth);
        final DocPrinter printer = DocPrinter.create(printOptions);

        final WriterSnapshot before = snapshot(writer);
        final int startColumn = startColumn(before, writerOptions, columnWidth);
        final StringBuilder raw = new StringBuilder();
        final RawListener listener = new RawListener();
        printer.print(generated.doc(), raw, startColumn, listener, Cancellation.NONE);
        final int keptLength = keptLength(raw, printerSeparator);
        final String translated = raw.substring(0, keptLength).replace(printerSeparator, writerSeparator);
        final boolean startsAtLine = atLineStart(before.text(), writerSeparator);
        final boolean firstLineHasContent = keptLength > 0 && !raw.toString().startsWith(printerSeparator);
        final String expectedIndentation = startsAtLine && firstLineHasContent
                ? indentUnit.repeat(before.indentLevel())
                : "";
        final String expected = before.text() + expectedIndentation + translated;

        try {
            writer.print(generated.doc(), printer, Cancellation.NONE);
        } catch (final RuntimeException failure) {
            if (!snapshot(writer).equals(before)) {
                throw new AssertionError("failed print changed writer state", failure);
            }
            throw failure;
        }
        if (!writer.toString().equals(expected)) {
            throw new AssertionError("writer output disagreed with translated direct printer output");
        }
        assertPosition(writer);

        while (!callerRegions.isEmpty()) {
            callerRegions.removeLast().close();
        }
        final OutputSourceMap sourceMap = writer.sourceMap();
        final ArrayList<Mapping> printedMappings = mappingsFor(sourceMap.mappings(), listener.regions());
        if (printedMappings.size() != listener.regions().size()) {
            throw new AssertionError("printed mapping count disagreed with recognized listener regions");
        }
        assertPrintedMappings(
                sourceMap.text(), printedMappings, listener.regions(), raw.toString(), keptLength,
                printerSeparator, writerSeparator, callerCount);
        assertCallerContainment(sourceMap.mappings(), printedMappings, callerSpans);
        return new PrintResult(printedMappings.size(), raw.toString(), printerSeparator, forcesPendingCr);
    }

    /**
     * Applies bounded random writer operations before the printed document begins.
     *
     * @param writer the writer receiving the prelude
     * @param data the fuzz input provider
     * @return whether the final prelude operation deliberately leaves one CR pending
     */
    private static boolean applyPrelude(@NotNull final CodeWriter writer, @NotNull final Input data) {
        final int operations = data.nextInt(0, 12);
        for (int operation = 0; operation < operations; operation++) {
            switch (data.nextInt(0, 2)) {
                case 0 -> writer.write(PRELUDES.get(data.nextInt(0, PRELUDES.size() - 1)));
                case 1 -> {
                    if (writer.indentLevel() < 8) {
                        writer.indent();
                    }
                }
                default -> {
                    if (writer.indentLevel() > 0) {
                        writer.dedent();
                    }
                }
            }
        }
        final boolean forcesPendingCr = data.nextBoolean();
        if (forcesPendingCr) {
            writer.write("\r");
        }
        return forcesPendingCr;
    }

    /**
     * Builds an iterative document graph of at most 64 nodes and depth at most eight.
     *
     * @param data the fuzz input provider
     * @return the generated root document
     */
    @NotNull
    private static GeneratedDoc generateDoc(@NotNull final Input data) {
        final ArrayList<DocNode> pool = new ArrayList<>();
        pool.add(new DocNode(Docs.text(randomText(data)), 1));
        int nextSpan = 0;
        final int additions = data.nextInt(0, 62);
        for (int addition = 0; addition < additions; addition++) {
            final DocNode first = pool.get(data.nextInt(0, pool.size() - 1));
            final DocNode second = pool.get(data.nextInt(0, pool.size() - 1));
            final int choice = data.nextInt(0, 11);
            final DocNode candidate = switch (choice) {
                case 0 -> new DocNode(Docs.text(randomText(data)), 1);
                case 1 -> new DocNode(Docs.line(), 1);
                case 2 -> new DocNode(Docs.softLine(), 1);
                case 3 -> new DocNode(Docs.hardLine(), 1);
                case 4 -> new DocNode(Docs.literalLine(), 1);
                case 5 -> wrap(Docs.group(first.doc()), first.depth());
                case 6 -> wrap(Docs.indent(first.doc()), first.depth());
                case 7 -> wrap(Docs.align(data.nextInt(1, 3), first.doc()), first.depth());
                case 8 -> combine(Docs.concat(first.doc(), second.doc()), first, second);
                case 9 -> combine(Docs.fill(List.of(first.doc(), second.doc())), first, second);
                case 10 -> wrap(Docs.lineSuffix(first.doc()), first.depth());
                default -> {
                    final int annotationKind = data.nextInt(0, 2);
                    if (annotationKind == 2) {
                        yield wrap(Docs.annotated("foreign", first.doc()), first.depth());
                    }
                    final Span span = Span.of(PRINT_UNIT, nextSpan, nextSpan + 1);
                    nextSpan++;
                    final Object annotation = annotationKind == 0
                            ? span
                            : new EmitAnnotation(span, data.nextBoolean() ? "n" + nextSpan : null);
                    yield wrap(Docs.annotated(annotation, first.doc()), first.depth());
                }
            };
            pool.add(candidate.depth() <= 7 ? candidate : new DocNode(Docs.text(randomText(data)), 1));
        }
        final DocNode selected = pool.getLast();
        final Span innerSpan = Span.of(PRINT_UNIT, nextSpan, nextSpan + 1);
        nextSpan++;
        final Span rootSpan = Span.of(PRINT_UNIT, nextSpan, nextSpan + 1);
        final Doc root = Docs.annotated(
                new EmitAnnotation(rootSpan, "root"), Docs.annotated(innerSpan, selected.doc()));
        return new GeneratedDoc(root);
    }

    /**
     * Chooses one bounded text leaf.
     *
     * @param data the fuzz input provider
     * @return one immutable text choice
     */
    @NotNull
    private static String randomText(@NotNull final Input data) {
        return TEXTS.get(data.nextInt(0, TEXTS.size() - 1));
    }

    /**
     * Wraps one child and increments its depth.
     *
     * @param doc the wrapped document
     * @param childDepth the child depth
     * @return the wrapper node
     */
    @NotNull
    private static DocNode wrap(@NotNull final Doc doc, final int childDepth) {
        return new DocNode(doc, childDepth + 1);
    }

    /**
     * Combines two child depths under one parent.
     *
     * @param doc the combined document
     * @param first the first child
     * @param second the second child
     * @return the combined node
     */
    @NotNull
    private static DocNode combine(@NotNull final Doc doc, @NotNull final DocNode first,
                                   @NotNull final DocNode second) {
        return new DocNode(doc, Math.max(first.depth(), second.depth()) + 1);
    }

    /**
     * Measures the reference starting column from externally visible writer state.
     *
     * @param before the pre-print state
     * @param options the writer options
     * @param columnWidth the printer width policy
     * @return the printer starting column
     */
    private static int startColumn(@NotNull final WriterSnapshot before, @NotNull final CodeWriterOptions options,
                                   @NotNull final ColumnWidth columnWidth) {
        final String separator = options.lineSeparator();
        final boolean lineStart = atLineStart(before.text(), separator);
        final int separatorAt = before.text().lastIndexOf(separator);
        final int currentLineStart = separatorAt < 0 ? 0 : separatorAt + separator.length();
        final String currentLine = before.text().substring(currentLineStart);
        final String measured = lineStart
                ? currentLine + options.indentUnit().repeat(before.indentLevel())
                : currentLine;
        return columnWidth.width(measured);
    }

    /**
     * Reports whether externally visible writer text ends at a line boundary.
     *
     * @param text normalized writer text
     * @param separator the writer separator
     * @return {@code true} for an empty writer or text ending in the separator
     */
    private static boolean atLineStart(@NotNull final String text, @NotNull final String separator) {
        return text.isEmpty() || text.endsWith(separator);
    }

    /**
     * Applies the writer's final printer-indentation removal rule.
     *
     * @param raw complete direct printer output
     * @param separator the printer separator
     * @return the retained prefix length
     */
    private static int keptLength(@NotNull final CharSequence raw, @NotNull final String separator) {
        final String text = raw.toString();
        final int separatorAt = text.lastIndexOf(separator);
        if (separatorAt < 0) {
            return text.length();
        }
        final int suffixStart = separatorAt + separator.length();
        if (suffixStart == text.length()) {
            return text.length();
        }
        for (int index = suffixStart; index < text.length(); index++) {
            final char character = text.charAt(index);
            if (character != ' ' && character != '\t') {
                return text.length();
            }
        }
        return suffixStart;
    }

    /**
     * Selects mappings whose span occurred in a recognized listener region.
     *
     * @param mappings all writer mappings
     * @param regions recognized printed regions
     * @return printed mappings in source-map order
     */
    @NotNull
    private static ArrayList<Mapping> mappingsFor(@NotNull final List<Mapping> mappings,
                                                   @NotNull final List<RawRegion> regions) {
        final ArrayList<Mapping> result = new ArrayList<>();
        for (final Mapping mapping : mappings) {
            for (final RawRegion region : regions) {
                if (mapping.span().equals(region.span())) {
                    result.add(mapping);
                    break;
                }
            }
        }
        return result;
    }

    /**
     * Matches every listener region to one mapping by source data, nesting, and translated text.
     *
     * @param output final writer text
     * @param mappings mappings produced by the print
     * @param regions recognized direct-printer regions
     * @param raw complete direct printer output
     * @param keptLength retained raw prefix length
     * @param printerSeparator separator in direct printer output
     * @param writerSeparator separator in final output
     * @param callerCount number of caller regions surrounding the print
     */
    private static void assertPrintedMappings(@NotNull final String output,
            @NotNull final List<Mapping> mappings,
            @NotNull final List<RawRegion> regions,
            @NotNull final String raw,
            final int keptLength,
            @NotNull final String printerSeparator,
            @NotNull final String writerSeparator,
            final int callerCount) {
        final boolean[] used = new boolean[mappings.size()];
        for (final RawRegion region : regions) {
            final int start = Math.min(region.start(), keptLength);
            final int end = Math.min(region.end(), keptLength);
            final String expectedText = raw.substring(start, end).replace(printerSeparator, writerSeparator);
            boolean matched = false;
            for (int index = 0; index < mappings.size(); index++) {
                final Mapping mapping = mappings.get(index);
                if (!used[index]
                        && mapping.span().equals(region.span())
                        && Objects.equals(mapping.name(), region.name())
                        && mapping.nesting() == callerCount + region.depth()
                        && mapping.start() >= 0
                        && mapping.start() <= mapping.end()
                        && mapping.end() <= output.length()
                        && output.substring(mapping.start(), mapping.end()).equals(expectedText)) {
                    used[index] = true;
                    matched = true;
                    break;
                }
            }
            if (!matched) {
                throw new AssertionError("no printed mapping matched a recognized listener region");
            }
        }
    }

    /**
     * Checks that every caller mapping contains every mapping created by the print.
     *
     * @param allMappings all mappings after callers close
     * @param printedMappings mappings produced by the print
     * @param callerSpans spans reserved for caller regions
     */
    private static void assertCallerContainment(@NotNull final List<Mapping> allMappings,
            @NotNull final List<Mapping> printedMappings,
            @NotNull final List<Span> callerSpans) {
        for (final Span callerSpan : callerSpans) {
            Mapping caller = null;
            for (final Mapping candidate : allMappings) {
                if (candidate.span().equals(callerSpan)) {
                    caller = candidate;
                    break;
                }
            }
            if (caller == null) {
                throw new AssertionError("caller region did not produce a mapping");
            }
            for (final Mapping printed : printedMappings) {
                if (caller.start() > printed.start() || caller.end() < printed.end()) {
                    throw new AssertionError("printed mapping escaped a caller region");
                }
            }
        }
    }

    /**
     * Recounts the writer end independently from its coordinate fields.
     *
     * @param writer the writer whose coordinates are checked
     */
    private static void assertPosition(@NotNull final CodeWriter writer) {
        final String text = writer.toString();
        int line = 0;
        int lineStart = 0;
        for (int index = 0; index < text.length(); index++) {
            final char character = text.charAt(index);
            if (character == '\r') {
                if (index + 1 < text.length() && text.charAt(index + 1) == '\n') {
                    index++;
                }
                line++;
                lineStart = index + 1;
            } else if (character == '\n') {
                line++;
                lineStart = index + 1;
            }
        }
        final OutputPosition position = writer.position();
        if (position.offset() != text.length()
                || position.line() != line
                || position.column() != text.length() - lineStart) {
            throw new AssertionError("writer position disagreed with a direct text recount");
        }
    }

    /**
     * Captures visible writer state before a potentially failing print.
     *
     * @param writer the writer to capture
     * @return immutable writer state
     */
    @NotNull
    private static WriterSnapshot snapshot(@NotNull final CodeWriter writer) {
        return new WriterSnapshot(writer.toString(), writer.position(), writer.openRegions(), writer.indentLevel());
    }

    /**
     * Consumes booleans from the front and bounded integers from the end of one fuzz input.
     *
     * <p>The split cursor keeps committed seed replay identical to fuzz execution while preserving the provider's
     * end-first integer behavior.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Input {

        /**
         * Immutable fuzz bytes owned by this input.
         */
        @NotNull
        private final byte[] bytes;

        /**
         * Next front byte consumed by a boolean.
         */
        private int front;

        /**
         * Exclusive end cursor consumed by bounded integers.
         */
        private int back;

        /**
         * Copies one fuzz input for deterministic split-cursor consumption.
         *
         * @param bytes the raw fuzz bytes
         */
        private Input(@NotNull final byte[] bytes) {
            this.bytes = bytes.clone();
            this.back = bytes.length;
        }

        /**
         * Consumes one low bit from the front or returns {@code false} when exhausted.
         *
         * @return the next bounded boolean
         */
        private boolean nextBoolean() {
            if (this.front >= this.back) {
                return false;
            }
            return (this.bytes[this.front++] & 1) != 0;
        }

        /**
         * Consumes up to four bytes from the end and maps them into an inclusive range.
         *
         * @param minimum the inclusive lower bound
         * @param maximum the inclusive upper bound
         * @return a value in {@code [minimum, maximum]}
         */
        private int nextInt(final int minimum, final int maximum) {
            int value = 0;
            for (int index = 0; index < Integer.BYTES && this.front < this.back; index++) {
                value = value << Byte.SIZE | (this.bytes[--this.back] & 0xff);
            }
            final long range = (long) maximum - minimum + 1L;
            return minimum + (int) (Integer.toUnsignedLong(value) % range);
        }
    }

    /**
     * Stores seed-replay evidence collected from one successful print.
     *
     * @param mappingCount the number of mappings emitted by document annotations
     * @param raw the direct printer output before writer separator translation
     * @param printerSeparator the direct printer separator
     * @param forcesPendingCr whether the prelude ended by deliberately writing a lone CR
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record PrintResult(int mappingCount,
            @NotNull String raw,
            @NotNull String printerSeparator,
            boolean forcesPendingCr) {
    }

    /**
     * Stores the generated root document.
     *
     * @param doc the generated root document
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record GeneratedDoc(@NotNull Doc doc) {
    }

    /**
     * Stores one generated document and its bounded structural depth.
     *
     * @param doc the generated document
     * @param depth the structural depth
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record DocNode(@NotNull Doc doc, int depth) {
    }

    /**
     * Captures externally visible writer state for atomicity checks.
     *
     * @param text generated text
     * @param position generated coordinates
     * @param openRegions number of caller regions awaiting close
     * @param indentLevel current lazy-indentation level
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record WriterSnapshot(@NotNull String text,
            @NotNull OutputPosition position,
            int openRegions,
            int indentLevel) {
    }

    /**
     * Records recognized direct-printer annotation regions in enter order.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RawListener implements DocPrintListener {

        /**
         * Recognized regions in entry order.
         */
        @NotNull
        private final ArrayList<RawRegion> regions = new ArrayList<>();

        /**
         * Region indices in recognized nesting order.
         */
        @NotNull
        private final ArrayList<Integer> open = new ArrayList<>();

        /**
         * Records one recognized region start.
         *
         * @param annotation the direct-printer annotation
         * @param position the printer-relative start position
         */
        @Override
        public void enter(@NotNull final Object annotation, @NotNull final PrintPosition position) {
            final AnnotationData data = annotationData(annotation);
            if (data == null) {
                return;
            }
            final int index = this.regions.size();
            this.regions.add(new RawRegion(
                    data.span(), data.name(), position.offset(), this.open.size()));
            this.open.add(index);
        }

        /**
         * Records one recognized region end.
         *
         * @param annotation the direct-printer annotation
         * @param position the printer-relative exclusive end position
         */
        @Override
        public void exit(@NotNull final Object annotation, @NotNull final PrintPosition position) {
            if (annotationData(annotation) == null) {
                return;
            }
            final int index = this.open.removeLast();
            this.regions.get(index).close(position.offset());
        }

        /**
         * Returns recognized regions in entry order.
         *
         * @return the mutable regions after direct printing has finished
         */
        @NotNull
        private List<RawRegion> regions() {
            return this.regions;
        }
    }

    /**
     * Stores one recognized direct-printer annotation occurrence.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RawRegion {

        /**
         * Source span carried by the annotation.
         */
        @NotNull
        private final Span span;

        /**
         * Optional source-map name carried by the annotation.
         */
        @Nullable
        private final String name;

        /**
         * Printer-relative entry offset.
         */
        private final int start;

        /**
         * Number of recognized enclosing annotation regions.
         */
        private final int depth;

        /**
         * Printer-relative exit offset assigned by the matching callback.
         */
        private int end = -1;

        /**
         * Creates one open reference region.
         *
         * @param span the recognized source span
         * @param name the optional source-map name
         * @param start the printer-relative entry offset
         * @param depth the recognized enclosing depth
         */
        private RawRegion(@NotNull final Span span, @Nullable final String name, final int start, final int depth) {
            this.span = span;
            this.name = name;
            this.start = start;
            this.depth = depth;
        }

        /**
         * Records the matching exclusive end.
         *
         * @param value the printer-relative exit offset
         */
        private void close(final int value) {
            this.end = value;
        }

        /**
         * Returns the mapped source span.
         *
         * @return the source span
         */
        @NotNull
        private Span span() {
            return this.span;
        }

        /**
         * Returns the optional source-map name.
         *
         * @return the name or {@code null}
         */
        @Nullable
        private String name() {
            return this.name;
        }

        /**
         * Returns the printer-relative entry offset.
         *
         * @return the entry offset
         */
        private int start() {
            return this.start;
        }

        /**
         * Returns the printer-relative exclusive end offset.
         *
         * @return the exit offset
         */
        private int end() {
            return this.end;
        }

        /**
         * Returns the number of recognized enclosing regions.
         *
         * @return mapped nesting before caller regions
         */
        private int depth() {
            return this.depth;
        }
    }

    /**
     * Extracts source-map data from a recognized annotation.
     *
     * @param annotation the printer annotation
     * @return annotation data or {@code null} for a foreign annotation
     */
    @Nullable
    private static AnnotationData annotationData(@NotNull final Object annotation) {
        return switch (annotation) {
            case Span span -> new AnnotationData(span, null);
            case EmitAnnotation emit -> new AnnotationData(emit.span(), emit.name());
            default -> null;
        };
    }

    /**
     * Stores source-map data extracted from one recognized annotation.
     *
     * @param span the source span
     * @param name the optional symbol name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record AnnotationData(@NotNull Span span, @Nullable String name) {
    }
}
