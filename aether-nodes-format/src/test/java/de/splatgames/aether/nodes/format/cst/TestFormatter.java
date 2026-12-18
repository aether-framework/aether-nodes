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

import de.splatgames.aether.nodes.format.Doc;
import de.splatgames.aether.nodes.format.Docs;
import de.splatgames.aether.nodes.format.comment.CommentTestLanguage;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * Formats the shared comment-test language with stable spaces, line breaks and bracket groups.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TestFormatter implements NodeFormatter {

    /**
     * Formats one node after its children.
     *
     * @param node current test-language node
     * @param context active formatting context
     * @return complete node document excluding automatic comments
     */
    @NotNull
    @Override
    public Doc format(@NotNull final SyntaxNode node, @NotNull final FormatContext context) {
        return switch (CommentTestLanguage.KINDS.require(node.kind())) {
            case FILE -> this.file(node, context);
            case ENTRY -> this.entry(node, context);
            case BINARY -> this.binary(node, context);
            case LITERAL -> this.literal(node, context);
            case LIST -> this.list(node, context);
            case ERROR, EMPTY -> context.verbatim(node);
            default -> throw new IllegalArgumentException("unexpected node kind: " + node.kind());
        };
    }

    /**
     * Joins direct child nodes with source-derived separators, retains direct non-EOF tokens and emits root comments.
     *
     * @param node file root
     * @param context active formatting context
     * @return empty or final-line-terminated file document
     */
    @NotNull
    private Doc file(@NotNull final SyntaxNode node, @NotNull final FormatContext context) {
        final ArrayList<Doc> parts = new ArrayList<>();
        int nodeCount = 0;
        for (final SyntaxElement element : node.elements()) {
            if (element instanceof SyntaxNode child) {
                if (nodeCount > 0) {
                    parts.add(context.separatorBefore(child));
                }
                parts.add(context.doc(child));
                nodeCount++;
            } else if (element instanceof SyntaxToken token && !token.kind().isEof()) {
                parts.add(context.token(token));
            }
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
     * Places one space on each side of the assignment token.
     *
     * @param node entry node
     * @param context active formatting context
     * @return normalized assignment document
     */
    @NotNull
    private Doc entry(@NotNull final SyntaxNode node, @NotNull final FormatContext context) {
        final SyntaxNode value = node.firstChild();
        if (node.token(CommentTestLanguage.kind(CommentTestLanguage.Kind.EQ)) == null || value == null) {
            return context.verbatim(node);
        }
        return Docs.concat(
                context.token(node, CommentTestLanguage.kind(CommentTestLanguage.Kind.IDENT)),
                Docs.text(" "),
                context.token(node, CommentTestLanguage.kind(CommentTestLanguage.Kind.EQ)),
                Docs.text(" "),
                context.doc(value));
    }

    /**
     * Places spaces around the binary addition token.
     *
     * @param node binary expression node
     * @param context active formatting context
     * @return normalized binary expression document
     */
    @NotNull
    private Doc binary(@NotNull final SyntaxNode node, @NotNull final FormatContext context) {
        final List<SyntaxNode> children = node.children();
        final SyntaxNode right = children.get(1);
        final boolean ownLineLeadingComment = !context.comments().leading(right).isEmpty()
                && context.comments().leading(right).getFirst().lineBreakBefore();
        return Docs.concat(
                context.doc(children.get(0)),
                Docs.text(" "),
                context.token(node, CommentTestLanguage.kind(CommentTestLanguage.Kind.PLUS)),
                ownLineLeadingComment ? Docs.hardLine() : Docs.text(" "),
                context.leadingComments(right),
                context.docWithoutComments(right),
                context.trailingComments(right));
    }

    /**
     * Emits the literal node's sole direct token.
     *
     * @param node literal node
     * @param context active formatting context
     * @return exact literal token document
     */
    @NotNull
    private Doc literal(@NotNull final SyntaxNode node, @NotNull final FormatContext context) {
        final SyntaxToken token = node.tokens().getFirst();
        return context.token(token);
    }

    /**
     * Groups a comma-separated list and emits dangling comments inside its brackets.
     *
     * @param node list node
     * @param context active formatting context
     * @return width-sensitive bracketed list document
     */
    @NotNull
    private Doc list(@NotNull final SyntaxNode node, @NotNull final FormatContext context) {
        final List<SyntaxNode> children = node.children();
        final ArrayList<Doc> items = new ArrayList<>();
        for (final SyntaxNode child : children) {
            items.add(context.doc(child));
        }
        Doc contents = Docs.join(
                Docs.concat(context.token(node, CommentTestLanguage.kind(CommentTestLanguage.Kind.COMMA)), Docs.line()),
                items);
        final List<SyntaxToken> tokens = node.tokens();
        final boolean hasClosingBracket = node.token(
                CommentTestLanguage.kind(CommentTestLanguage.Kind.R_BRACKET)) != null;
        final boolean hasTrailingComma = !children.isEmpty() && !tokens.isEmpty()
                && tokens.getLast().kind().equals(CommentTestLanguage.kind(CommentTestLanguage.Kind.COMMA))
                && tokens.getLast().range().start() >= children.getLast().range().end();
        if (hasTrailingComma) {
            contents = Docs.concat(contents, context.token(tokens.getLast()));
        }
        if (!context.comments().dangling(node).isEmpty()) {
            if (!items.isEmpty()) {
                contents = Docs.concat(contents, Docs.line(), context.danglingComments(node));
            } else {
                contents = context.danglingComments(node);
            }
        }
        final Doc open = context.token(node, CommentTestLanguage.kind(CommentTestLanguage.Kind.L_BRACKET));
        final Doc indented = Docs.indent(Docs.softLine(), contents);
        if (!hasClosingBracket) {
            return Docs.group(open, indented);
        }
        return Docs.group(
                open,
                indented,
                Docs.softLine(),
                context.token(node, CommentTestLanguage.kind(CommentTestLanguage.Kind.R_BRACKET)));
    }
}
