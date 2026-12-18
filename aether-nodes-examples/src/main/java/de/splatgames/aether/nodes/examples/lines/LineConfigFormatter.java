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

import de.splatgames.aether.nodes.format.Doc;
import de.splatgames.aether.nodes.format.Docs;
import de.splatgames.aether.nodes.format.cst.FormatContext;
import de.splatgames.aether.nodes.format.cst.FormatOptions;
import de.splatgames.aether.nodes.format.cst.Formatter;
import de.splatgames.aether.nodes.format.cst.NodeFormatter;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Formats the example line-configuration language while preserving free-form value spelling.
 *
 * <p>Sections and entries retain source-order blank lines up to one, assignment spacing becomes canonical, and comments
 * follow the framework's default placement. Value and expression nodes print verbatim because their spellings are part
 * of the example language. Direct file-level recovery nodes retain the whole file verbatim, because splitting their
 * sibling boundaries can change tokens. The shared formatter reparses output to verify token stability and idempotence.
 *
 * <h2>Thread safety</h2>
 * Instances are stateless and thread-safe. The shared {@link #formatter()} is immutable and safe for concurrent calls.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LineConfigLanguage
 */
public final class LineConfigFormatter implements NodeFormatter {

    /**
     * Comment vocabulary shared by all line-language formatter options.
     */
    @NotNull
    private static final KindSet COMMENT_KINDS = LineKind.KINDS.setOf(LineKind.COMMENT);

    /**
     * Verified standard formatter shared by examples and tests.
     */
    @NotNull
    private static final Formatter FORMATTER = Formatter.create(
            new LineConfigFormatter(),
            FormatOptions.builder(COMMENT_KINDS)
                    .verifyWith(LineConfigFormatter::reparse)
                    .build());

    /**
     * Creates one stateless node formatter.
     */
    public LineConfigFormatter() {
    }

    /**
     * Returns the immutable comment-kind set required by custom option builders.
     *
     * @return the singleton line-comment kind set
     */
    @NotNull
    public static KindSet commentKinds() {
        return COMMENT_KINDS;
    }

    /**
     * Reparses complete formatted text under a stable virtual source name.
     *
     * @param text complete formatter output
     * @return the recovered non-null syntax tree
     * @throws NullPointerException if {@code text} is {@code null} or parsing produces no tree
     */
    @NotNull
    public static SyntaxTree reparse(@NotNull final String text) {
        return Objects.requireNonNull(
                LineConfigLanguage.parse("<formatted>", Objects.requireNonNull(text, "text")).value(), "tree");
    }

    /**
     * Returns the shared formatter with one preserved blank line and output verification enabled.
     *
     * @return immutable standard formatter
     */
    @NotNull
    public static Formatter formatter() {
        return FORMATTER;
    }

    /**
     * Formats one line-language node from completed child documents.
     *
     * @param node current syntax node
     * @param context active per-call formatter context
     * @return complete node document excluding automatic leading and trailing comments
     * @throws NullPointerException if {@code node} or {@code context} is {@code null}
     */
    @NotNull
    @Override
    public Doc format(@NotNull final SyntaxNode node, @NotNull final FormatContext context) {
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(context, "context");
        // @formatter:off
        // @start region="lineConfigNodeFormatter"
        final LineKind kind = LineKind.KINDS.require(node.kind());
        return switch (kind) {
            case FILE -> {
                final List<SyntaxNode> children = node.children();
                if (children.stream().anyMatch(child -> child.kind().isError())) {
                    yield context.verbatim(node);
                }
                final ArrayList<Doc> parts = new ArrayList<>();
                for (int index = 0; index < children.size(); index++) {
                    final SyntaxNode child = children.get(index);
                    if (index > 0) {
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
                    yield Docs.empty();
                }
                parts.add(Docs.hardLine());
                yield Docs.concat(parts);
            }
            case SECTION -> {
                final List<SyntaxNode> children = node.children();
                if (children.isEmpty()) {
                    yield context.verbatim(node);
                }
                final ArrayList<Doc> parts = new ArrayList<>();
                parts.add(context.doc(children.getFirst()));
                for (int index = 1; index < children.size(); index++) {
                    final SyntaxNode child = children.get(index);
                    parts.add(context.separatorBefore(child));
                    parts.add(context.doc(child));
                }
                yield Docs.concat(parts);
            }
            case HEADER -> {
                final Doc dangling = context.comments().dangling(node).isEmpty()
                        ? Docs.empty() : Docs.concat(Docs.text(" "), context.danglingComments(node), Docs.hardLine());
                yield Docs.concat(
                        context.token(node, LineKind.KINDS.kind(LineKind.L_BRACKET)),
                        context.token(node, LineKind.KINDS.kind(LineKind.KEY)),
                        dangling,
                        context.token(node, LineKind.KINDS.kind(LineKind.R_BRACKET)));
            }
            case ENTRY -> {
                if (node.token(LineKind.KINDS.kind(LineKind.EQ)) == null) {
                    yield context.verbatim(node);
                }
                final SyntaxNode valueNode = node.child(LineKind.KINDS.kind(LineKind.VALUE));
                if (valueNode != null && !context.comments().leading(valueNode).isEmpty()) {
                    yield context.verbatim(node);
                }
                final Doc value = valueNode == null || valueNode.text().isEmpty()
                        ? Docs.empty() : Docs.concat(Docs.text(" "), context.doc(valueNode));
                yield Docs.concat(
                        context.token(node, LineKind.KINDS.kind(LineKind.KEY)),
                        Docs.text(" "),
                        context.token(node, LineKind.KINDS.kind(LineKind.EQ)),
                        value);
            }
            case VALUE -> context.verbatim(node);
            case INTERPOLATION, BINARY, PREFIX, LITERAL, PAREN -> Docs.empty();
            default -> context.verbatim(node);
        };
        // @end
        // @formatter:on
    }
}
