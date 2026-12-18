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

package de.splatgames.aether.nodes.benchmarks.kits;

import de.splatgames.aether.nodes.benchmarks.inputs.BenchmarkInputs;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kit.lines.Continuation;
import de.splatgames.aether.nodes.kit.lines.LineFormat;
import de.splatgames.aether.nodes.kit.lines.LineLimits;
import de.splatgames.aether.nodes.kit.lines.LogicalLine;
import de.splatgames.aether.nodes.kit.lines.LogicalLineReader;
import de.splatgames.aether.nodes.kit.lines.lexing.LogicalText;
import de.splatgames.aether.nodes.kit.lines.shape.CommentSyntax;
import de.splatgames.aether.nodes.kit.lines.shape.EntrySyntax;
import de.splatgames.aether.nodes.kit.lines.shape.LineClassifier;
import de.splatgames.aether.nodes.kit.lines.shape.LineProblemSink;
import de.splatgames.aether.nodes.kit.lines.shape.LineShape;
import de.splatgames.aether.nodes.kit.lines.shape.SectionSyntax;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Measures logical-line reading, classification and joined-text construction over configuration-shaped text.
 * One invocation reads or transforms a complete prepared document. Input generation, continuation insertion,
 * {@link SourceText} line-map construction and the classification input array are outside the measured operations.
 * Setup also materializes every prepared line's text, so classification excludes logical-line text assembly.
 *
 * <p>The scores are milliseconds per document. Throughput in millions of UTF-16 units per second is
 * {@code units / 1e6 / (score_ms / 1e3)}. {@link #readNone()} and {@link #classify()} consume
 * {@link #plainText()}; {@link #readBackslash()} and {@link #logicalText()} consume {@link #backslashText()};
 * {@link #readIndentation()} consumes {@link #indentationText()}.
 *
 * <p>The state is read-only after {@link #setUp()} and is safe for concurrent benchmark invocations. Setup itself is
 * confined to the JMH lifecycle.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LogicalLineReader
 * @see LogicalText
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class LinesBenchmark {

    /**
     * Requested UTF-16 units of the generated plain document.
     */
    @Param({"10485760"})
    public int size;

    /**
     * Plain configuration-shaped text prepared for reading and classification.
     */
    @NotNull
    private String plainText = "";

    /**
     * Plain text with deterministic backslash continuations inserted.
     */
    @NotNull
    private String backslashText = "";

    /**
     * Plain text with deterministic indentation continuations inserted.
     */
    @NotNull
    private String indentationText = "";

    /**
     * Source unit for the plain input, including its prepared line map.
     */
    @NotNull
    private SourceUnit plainUnit = SourceUnit.standalone(SourceText.of("bench.conf", ""));

    /**
     * Source unit for the backslash-continuation input, including its prepared line map.
     */
    @NotNull
    private SourceUnit backslashUnit = SourceUnit.standalone(SourceText.of("bench.conf", ""));

    /**
     * Source unit for the indentation-continuation input, including its prepared line map.
     */
    @NotNull
    private SourceUnit indentationUnit = SourceUnit.standalone(SourceText.of("bench.conf", ""));

    /**
     * Classifier configured for the generated configuration-shaped lines.
     */
    @NotNull
    private LineClassifier classifier = lineFormat().classifier();

    /**
     * Plain logical lines prepared outside the classification measurement.
     */
    @NotNull
    private LogicalLine[] lines = new LogicalLine[0];

    /**
     * No-continuation policy used by the plain reader.
     */
    @NotNull
    private Continuation none = Continuation.none();

    /**
     * Backslash-continuation policy used by its reader and joined-text benchmark.
     */
    @NotNull
    private Continuation backslash = Continuation.backslash();

    /**
     * Indentation-continuation policy used by its reader.
     */
    @NotNull
    private Continuation indentation = Continuation.indentation();

    /**
     * Creates benchmark state for JMH.
     */
    public LinesBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Generates all documents, warms their cached line maps and materializes the classifier input text.
     */
    @Setup(Level.Trial)
    public void setUp() {
        this.plainText = BenchmarkInputs.config(this.size);
        this.backslashText = continued(this.plainText, true);
        this.indentationText = continued(this.plainText, false);

        this.plainUnit = SourceUnit.standalone(SourceText.of("bench.conf", this.plainText));
        this.backslashUnit = SourceUnit.standalone(SourceText.of("bench.conf", this.backslashText));
        this.indentationUnit = SourceUnit.standalone(SourceText.of("bench.conf", this.indentationText));
        this.plainUnit.text().lines();
        this.backslashUnit.text().lines();
        this.indentationUnit.text().lines();

        this.classifier = lineFormat().classifier();
        this.none = Continuation.none();
        this.backslash = Continuation.backslash();
        this.indentation = Continuation.indentation();

        final List<LogicalLine> prepared = new ArrayList<>();
        final LogicalLineReader reader = LogicalLineReader.open(
                this.plainUnit,
                this.none,
                LineLimits.defaults(),
                Diagnostics.create());
        LogicalLine line;
        while ((line = reader.next()) != null) {
            prepared.add(line);
        }
        this.lines = prepared.toArray(LogicalLine[]::new);
        for (final LogicalLine preparedLine : this.lines) {
            preparedLine.text();
        }
    }

    /**
     * Reads the plain document without continuation recognition.
     *
     * @return the number of logical lines read
     */
    @Benchmark
    public int readNone() {
        return drain(this.plainUnit, this.none);
    }

    /**
     * Reads the prepared document with backslash continuation recognition.
     *
     * @return the number of logical lines read
     */
    @Benchmark
    public int readBackslash() {
        return drain(this.backslashUnit, this.backslash);
    }

    /**
     * Reads the prepared document with indentation continuation recognition.
     *
     * @return the number of logical lines read
     */
    @Benchmark
    public int readIndentation() {
        return drain(this.indentationUnit, this.indentation);
    }

    /**
     * Classifies every prepared plain logical line with text materialized during trial setup and consumes each result
     * through the entry count.
     *
     * @return the number of lines classified as entries
     */
    @Benchmark
    public int classify() {
        int entries = 0;
        for (final LogicalLine line : this.lines) {
            final LineShape shape = this.classifier.classify(line, LineProblemSink.ignoring());
            if (shape instanceof LineShape.Entry) {
                entries++;
            }
        }
        return entries;
    }

    /**
     * Builds the complete joined logical text for the backslash-continuation document.
     *
     * @return joined logical text with its offset mapping
     */
    @Benchmark
    @NotNull
    public LogicalText logicalText() {
        return LogicalText.of(
                this.backslashUnit,
                this.backslash,
                LineLimits.defaults(),
                Diagnostics.create());
    }

    /**
     * Inserts a continuation at the next assignment after each tenth physical line.
     * A final line without an LF remains without a trailing LF after insertion.
     *
     * @param base source text whose physical lines are transformed
     * @param backslash whether to emit a backslash marker rather than an indentation-only split
     * @return transformed text, or the empty string when {@code base} is empty
     * @throws NullPointerException if {@code base} is {@code null}
     */
    @Contract(pure = true)
    @NotNull
    static String continued(@NotNull final String base, final boolean backslash) {
        Objects.requireNonNull(base, "base");
        if (base.isEmpty()) {
            return "";
        }

        final long requestedCapacity = (long) base.length() + base.length() / 8L;
        final int capacity = (int) Math.min(requestedCapacity, Integer.MAX_VALUE);
        final StringBuilder result = new StringBuilder(capacity);
        int start = 0;
        int index = 0;
        boolean due = false;
        while (start < base.length()) {
            final int newline = base.indexOf('\n', start);
            final int end = newline < 0 ? base.length() : newline;
            due |= index % 10 == 0;
            final int equals = base.indexOf(" = ", start, end);
            if (due && equals >= 0) {
                if (backslash) {
                    result.append(base, start, equals + 3);
                    result.append('\\').append('\n').append("    ");
                } else {
                    result.append(base, start, equals + 2);
                    result.append('\n').append("    ");
                }
                result.append(base, equals + 3, end);
                if (newline >= 0) {
                    result.append('\n');
                }
                due = false;
            } else {
                result.append(base, start, newline < 0 ? end : newline + 1);
            }
            start = newline < 0 ? base.length() : newline + 1;
            index++;
        }
        return result.toString();
    }

    /**
     * Returns the generated plain text for deterministic smoke tests.
     *
     * @return generated plain text
     */
    @NotNull
    String plainText() {
        return this.plainText;
    }

    /**
     * Returns the generated backslash-continuation text for deterministic smoke tests.
     *
     * @return generated backslash-continuation text
     */
    @NotNull
    String backslashText() {
        return this.backslashText;
    }

    /**
     * Returns the generated indentation-continuation text for deterministic smoke tests.
     *
     * @return generated indentation-continuation text
     */
    @NotNull
    String indentationText() {
        return this.indentationText;
    }

    /**
     * Drains one reader so every read variant has the same measured loop and diagnostics allocation.
     *
     * @param unit prepared source unit
     * @param continuation continuation policy for the reader
     * @return the number of logical lines read
     */
    private static int drain(@NotNull final SourceUnit unit,
            @NotNull final Continuation continuation) {
        final LogicalLineReader reader = LogicalLineReader.open(
                unit,
                continuation,
                LineLimits.defaults(),
                Diagnostics.create());
        while (reader.next() != null) {
            // Reading is the operation under measurement.
        }
        return reader.count();
    }

    /**
     * Builds the classifier configuration shared by initial state and trial setup.
     *
     * @return line format for the generated configuration-shaped input
     */
    @NotNull
    private static LineFormat lineFormat() {
        return LineFormat.builder()
                .comments(CommentSyntax.lineComments("#"))
                .sections(SectionSyntax.brackets())
                .entries(EntrySyntax.builder().delimiter("=").quotes("\"").build())
                .build();
    }
}
