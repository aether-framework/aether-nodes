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

import de.splatgames.aether.nodes.benchmarks.inputs.BenchmarkInputs;
import de.splatgames.aether.nodes.benchmarks.inputs.ConfigKind;
import de.splatgames.aether.nodes.benchmarks.inputs.ConfigSyntax;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.format.Doc;
import de.splatgames.aether.nodes.format.Docs;
import de.splatgames.aether.nodes.format.PrintOptions;
import de.splatgames.aether.nodes.format.comment.CommentMap;
import de.splatgames.aether.nodes.format.comment.CommentRule;
import de.splatgames.aether.nodes.format.cst.FormatContext;
import de.splatgames.aether.nodes.format.cst.FormatOptions;
import de.splatgames.aether.nodes.format.cst.FormatResult;
import de.splatgames.aether.nodes.format.cst.Formatter;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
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
 * Measures formatting, verified formatting, document construction and comment placement for configuration syntax.
 *
 * <p>A one-mebibyte attached tree, width-100 options and both formatter instances are prepared outside the measurement.
 * Verification reparses formatted text through the shared fixture. Comment placement and document construction are also
 * measured separately. Formatter state is immutable after setup and used by one JMH thread.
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
public class FormatterBenchmark {

    /**
     * Requested lower bound for generated source characters.
     */
    @Param({"1048576"})
    public int sourceChars;

    /**
     * Comment kinds recognized by placement and formatter options.
     */
    @NotNull
    private KindSet comments = ConfigSyntax.KINDS.setOf(ConfigKind.COMMENT);

    /**
     * Prepared attached configuration tree.
     */
    @NotNull
    private SyntaxTree tree = ConfigSyntax.emptyTree();

    /**
     * Formatter with verification disabled.
     */
    @NotNull
    private Formatter formatter = Formatter.create(
            FormatterBenchmark::formatNode,
            FormatOptions.builder(this.comments).print(PrintOptions.defaults().withLineWidth(100)).build());

    /**
     * Formatter that reparses and verifies each formatted result.
     */
    @NotNull
    private Formatter verified = Formatter.create(
            FormatterBenchmark::formatNode,
            FormatOptions.builder(this.comments)
                    .print(PrintOptions.defaults().withLineWidth(100))
                    .verifyWith(ConfigSyntax::tree)
                    .build());

    /**
     * Creates state for the JMH harness.
     */
    public FormatterBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Builds the tree and both width-100 formatter variants once per trial.
     */
    @Setup(Level.Trial)
    public void setUp() {
        this.comments = ConfigSyntax.KINDS.setOf(ConfigKind.COMMENT);
        this.tree = ConfigSyntax.tree(BenchmarkInputs.config(this.sourceChars));
        final PrintOptions print = PrintOptions.defaults().withLineWidth(100);
        final FormatOptions plainOptions = FormatOptions.builder(this.comments).print(print).build();
        final FormatOptions verifiedOptions = FormatOptions.builder(this.comments)
                .print(print)
                .verifyWith(ConfigSyntax::tree)
                .build();
        this.formatter = Formatter.create(FormatterBenchmark::formatNode, plainOptions);
        this.verified = Formatter.create(FormatterBenchmark::formatNode, verifiedOptions);
    }

    /**
     * Formats the complete tree without reparsing the result.
     *
     * @return the formatted text, edits and problems
     */
    @NotNull
    @Benchmark
    public FormatResult format() {
        return this.formatter.format(this.tree);
    }

    /**
     * Formats the complete tree and verifies the result by reparsing it.
     *
     * @return the verified formatted text, edits and problems
     */
    @NotNull
    @Benchmark
    public FormatResult formatVerified() {
        return this.verified.format(this.tree);
    }

    /**
     * Builds the complete document without printing or diffing it.
     *
     * @return the immutable root document
     */
    @NotNull
    @Benchmark
    public Doc toDoc() {
        return this.formatter.toDoc(this.tree, Cancellation.NONE);
    }

    /**
     * Places all comments with the default rule without building formatter documents.
     *
     * @return the immutable comment placement map
     */
    @NotNull
    @Benchmark
    public CommentMap placeComments() {
        return CommentMap.build(this.tree.root(), this.comments, CommentRule.defaults());
    }

    /**
     * Formats an arbitrary fixture tree through the unverified formatter for smoke-test idempotence checks.
     *
     * @param tree the attached fixture tree to format
     * @return the formatted result
     * @throws NullPointerException if {@code tree} is {@code null}
     */
    @NotNull
    FormatResult formatTree(@NotNull final SyntaxTree tree) {
        return this.formatter.format(Objects.requireNonNull(tree, "tree"));
    }

    /**
     * Formats one configuration node after all direct child documents are available.
     *
     * @param node the current syntax node
     * @param context the active formatting context
     * @return the complete document for the node
     */
    @NotNull
    private static Doc formatNode(@NotNull final SyntaxNode node, @NotNull final FormatContext context) {
        return switch (ConfigSyntax.KINDS.require(node.kind())) {
            case FILE -> file(node, context);
            case SECTION -> section(node, context);
            case HEADER -> Docs.concat(
                    context.token(node, ConfigSyntax.kind(ConfigKind.L_BRACKET)),
                    context.token(node, ConfigSyntax.kind(ConfigKind.IDENT)),
                    context.token(node, ConfigSyntax.kind(ConfigKind.R_BRACKET)));
            case ENTRY -> entry(node, context);
            case VALUE -> value(node, context);
            default -> context.verbatim(node);
        };
    }

    /**
     * Joins file children with source-derived separators and retains dangling root comments.
     *
     * @param node the file node
     * @param context the active formatting context
     * @return an empty document or a final-line-terminated file document
     */
    @NotNull
    private static Doc file(@NotNull final SyntaxNode node, @NotNull final FormatContext context) {
        final List<Doc> parts = new ArrayList<>();
        for (final SyntaxNode child : node.children()) {
            if (!parts.isEmpty()) {
                parts.add(context.separatorBefore(child));
            }
            parts.add(context.doc(child));
        }
        if (!context.comments().dangling(node).isEmpty()) {
            if (!parts.isEmpty()) {
                parts.add(Docs.hardLine());
            }
            parts.add(context.danglingComments(node));
        }
        if (parts.isEmpty()) {
            return Docs.empty();
        }
        parts.add(Docs.hardLine());
        return Docs.concat(parts);
    }

    /**
     * Joins a section header and entries with source-derived separators.
     *
     * @param node the section node
     * @param context the active formatting context
     * @return the section document
     */
    @NotNull
    private static Doc section(@NotNull final SyntaxNode node, @NotNull final FormatContext context) {
        final List<SyntaxNode> children = node.children();
        if (children.isEmpty()) {
            return context.verbatim(node);
        }
        final List<Doc> parts = new ArrayList<>();
        parts.add(context.doc(children.getFirst()));
        for (int index = 1; index < children.size(); index++) {
            final SyntaxNode child = children.get(index);
            parts.add(context.separatorBefore(child));
            parts.add(context.doc(child));
        }
        return Docs.concat(parts);
    }

    /**
     * Places spaces around an assignment token or retains an incomplete entry verbatim.
     *
     * @param node the entry node
     * @param context the active formatting context
     * @return the normalized or verbatim entry document
     */
    @NotNull
    private static Doc entry(@NotNull final SyntaxNode node, @NotNull final FormatContext context) {
        final SyntaxNode value = node.firstChild();
        if (node.token(ConfigSyntax.kind(ConfigKind.EQ)) == null || value == null) {
            return context.verbatim(node);
        }
        return Docs.concat(
                context.token(node, ConfigSyntax.kind(ConfigKind.IDENT)),
                Docs.text(" "),
                context.token(node, ConfigSyntax.kind(ConfigKind.EQ)),
                Docs.text(" "),
                context.doc(value));
    }

    /**
     * Emits the value's first token or an empty document for a missing value.
     *
     * @param node the value node
     * @param context the active formatting context
     * @return the token document or an empty document
     */
    @NotNull
    private static Doc value(@NotNull final SyntaxNode node, @NotNull final FormatContext context) {
        final SyntaxToken token = node.firstToken();
        return token == null ? Docs.empty() : context.token(token);
    }
}
