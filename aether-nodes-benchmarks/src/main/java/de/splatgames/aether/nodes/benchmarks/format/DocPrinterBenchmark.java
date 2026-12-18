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

package de.splatgames.aether.nodes.benchmarks.format;

import de.splatgames.aether.nodes.format.Doc;
import de.splatgames.aether.nodes.format.DocPrinter;
import de.splatgames.aether.nodes.format.Docs;
import de.splatgames.aether.nodes.format.PrintOptions;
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
import java.util.concurrent.TimeUnit;

/**
 * Measures pretty-printing of Java-like code, filled words and deeply nested groups at width 100.
 *
 * <p>Document construction and printer configuration are prepared outside the measurement. The production parameters
 * generate about one mebibyte of code, 100,000 words and 10,000 nested groups without nested indentation. Each
 * parameter belongs to the whole benchmark state, so adding a value multiplies all three benchmark methods. Immutable
 * documents and the printer are used by one JMH thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class DocPrinterBenchmark {

    /**
     * Number of Java-like methods in the code document.
     */
    @Param({"2407"})
    public int methods;

    /**
     * Number of words in the fill document.
     */
    @Param({"100000"})
    public int words;

    /**
     * Number of groups around the nested document's leaf.
     */
    @Param({"10000"})
    public int depth;

    /**
     * Width-100 printer shared by all three measured documents.
     */
    @NotNull
    private DocPrinter printer = DocPrinter.create(PrintOptions.defaults().withLineWidth(100));

    /**
     * Prepared Java-like source document.
     */
    @NotNull
    private Doc code = Docs.empty();

    /**
     * Prepared filled-word document.
     */
    @NotNull
    private Doc fill = Docs.empty();

    /**
     * Prepared deeply nested group document.
     */
    @NotNull
    private Doc nested = Docs.empty();

    /**
     * Creates state for the JMH harness.
     */
    public DocPrinterBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Builds all three immutable documents and the width-100 printer once per trial.
     */
    @Setup(Level.Trial)
    public void setUp() {
        this.printer = DocPrinter.create(PrintOptions.defaults().withLineWidth(100));
        this.code = code(this.methods);
        this.fill = fill(this.words);
        this.nested = nested(this.depth);
    }

    /**
     * Prints the prepared Java-like method document.
     *
     * @return the complete formatted source text
     */
    @NotNull
    @Benchmark
    public String printCode() {
        return this.printer.print(this.code);
    }

    /**
     * Prints the prepared width-sensitive word fill.
     *
     * @return the complete filled text
     */
    @NotNull
    @Benchmark
    public String printFill() {
        return this.printer.print(this.fill);
    }

    /**
     * Prints the prepared deeply nested group document.
     *
     * @return the complete nested text
     */
    @NotNull
    @Benchmark
    public String printNested() {
        return this.printer.print(this.nested);
    }

    /**
     * Builds a concatenation of deterministic Java-like methods.
     *
     * @param methods the non-negative number of methods
     * @return the immutable source document; empty when {@code methods} is zero
     * @throws IllegalArgumentException if {@code methods} is negative
     */
    @NotNull
    static Doc code(final int methods) {
        requireNonNegative("methods", methods);
        final List<Doc> documents = new ArrayList<>(methods);
        for (int index = 0; index < methods; index++) {
            documents.add(method(index));
        }
        return Docs.concat(documents);
    }

    /**
     * Builds a width-sensitive fill of deterministic words separated by line commands.
     *
     * @param words the non-negative number of words
     * @return the immutable fill document; empty when {@code words} is zero
     * @throws IllegalArgumentException if {@code words} is negative
     */
    @NotNull
    static Doc fill(final int words) {
        requireNonNegative("words", words);
        final List<Doc> parts = new ArrayList<>(words == 0 ? 0 : words * 2 - 1);
        for (int index = 0; index < words; index++) {
            if (index > 0) {
                parts.add(Docs.line());
            }
            parts.add(Docs.text("word" + index % 97));
        }
        return Docs.fill(parts);
    }

    /**
     * Wraps one leaf in nested groups without indentation.
     *
     * @param depth the non-negative number of surrounding groups
     * @return the immutable nested document
     * @throws IllegalArgumentException if {@code depth} is negative
     */
    @NotNull
    static Doc nested(final int depth) {
        requireNonNegative("depth", depth);
        Doc result = Docs.text("x");
        for (int index = 0; index < depth; index++) {
            result = Docs.group(
                    Docs.text("("), Docs.softLine(), result, Docs.softLine(), Docs.text(")"));
        }
        return result;
    }

    /**
     * Builds one Java-like method with width-sensitive parameters and statements.
     *
     * @param index the non-negative method index
     * @return the immutable method document
     */
    @NotNull
    private static Doc method(final int index) {
        final List<Doc> parameters = new ArrayList<>();
        for (int parameter = 0; parameter < index % 9; parameter++) {
            parameters.add(Docs.text("final int argument" + parameter));
        }
        final Doc commaLine = Docs.concat(Docs.text(","), Docs.line());
        final List<Doc> statements = new ArrayList<>();
        for (int statement = 0; statement < 3 + index % 5; statement++) {
            final List<Doc> arguments = List.of(
                    Docs.text("argument" + statement),
                    Docs.text("value" + index),
                    Docs.text("\"text " + statement + "\""));
            statements.add(Docs.hardLine());
            statements.add(Docs.group(
                    Docs.text("total = total + compute("),
                    Docs.indent(Docs.softLine(), Docs.join(commaLine, arguments)),
                    Docs.softLine(),
                    Docs.text(");")));
        }
        return Docs.concat(
                Docs.group(
                        Docs.text("public static long method" + index + "("),
                        Docs.indent(Docs.softLine(), Docs.join(commaLine, parameters)),
                        Docs.softLine(),
                        Docs.text(") {")),
                Docs.indent(Docs.concat(statements)),
                Docs.hardLine(),
                Docs.text("}"),
                Docs.hardLine(),
                Docs.hardLine());
    }

    /**
     * Rejects a negative generator parameter with its name and value.
     *
     * @param name the parameter name
     * @param value the value to validate
     * @throws IllegalArgumentException if {@code value} is negative
     */
    private static void requireNonNegative(@NotNull final String name, final int value) {
        if (value < 0) {
            throw new IllegalArgumentException(name + " must not be negative: " + value);
        }
    }
}
