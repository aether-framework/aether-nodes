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
import de.splatgames.aether.nodes.format.comment.CommentMap;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

/**
 * Exposes one formatter call's options, child documents, tokens and placed comments.
 *
 * <h2>Lifecycle and tree identity</h2>
 * A context is confined to the thread and dynamic extent of one {@link Formatter} call. Every method throws
 * {@link IllegalStateException} after that call returns or throws. Node and token arguments must belong by identity to
 * the formatted {@link de.splatgames.aether.nodes.syntax.SyntaxTree}; a cursor from another tree is rejected even when
 * it represents equal text.
 *
 * <h2>Child documents</h2>
 * {@link #doc(SyntaxNode)} combines a stored child document with newly built leading and trailing comment documents.
 * Calling it twice and retaining both results emits the child's comments twice; building and discarding it omits them.
 * Comment verification reports those mistakes as {@code AN0902} and {@code AN0901}. Dangling comments are never added
 * automatically and must be obtained with {@link #danglingComments(SyntaxNode)}.
 *
 * <p>A document is available only after the post-order driver stores it. The current node, its ancestors and later
 * siblings are not available yet. A descendant bypassed inside a verbatim syntax-error region has no stored document;
 * the exception distinguishes that case.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=lineConfigNodeFormatter :
 * final LineKind kind = LineKind.KINDS.require(node.kind());
 * return switch (kind) {
 *     case FILE -> {
 *         final List<SyntaxNode> children = node.children();
 *         if (children.stream().anyMatch(child -> child.kind().isError())) {
 *             yield context.verbatim(node);
 *         }
 *         final ArrayList<Doc> parts = new ArrayList<>();
 *         for (int index = 0; index < children.size(); index++) {
 *             final SyntaxNode child = children.get(index);
 *             if (index > 0) {
 *                 parts.add(context.separatorBefore(child));
 *             }
 *             parts.add(context.doc(child));
 *         }
 *         if (!context.comments().dangling(node).isEmpty()) {
 *             if (!parts.isEmpty()) {
 *                 parts.add(Docs.hardLine());
 *             }
 *             parts.add(context.danglingComments(node));
 *         }
 *         if (parts.isEmpty()) {
 *             yield Docs.empty();
 *         }
 *         parts.add(Docs.hardLine());
 *         yield Docs.concat(parts);
 *     }
 *     case SECTION -> {
 *         final List<SyntaxNode> children = node.children();
 *         if (children.isEmpty()) {
 *             yield context.verbatim(node);
 *         }
 *         final ArrayList<Doc> parts = new ArrayList<>();
 *         parts.add(context.doc(children.getFirst()));
 *         for (int index = 1; index < children.size(); index++) {
 *             final SyntaxNode child = children.get(index);
 *             parts.add(context.separatorBefore(child));
 *             parts.add(context.doc(child));
 *         }
 *         yield Docs.concat(parts);
 *     }
 *     case HEADER -> {
 *         final Doc dangling = context.comments().dangling(node).isEmpty()
 *                 ? Docs.empty() : Docs.concat(Docs.text(" "), context.danglingComments(node), Docs.hardLine());
 *         yield Docs.concat(
 *                 context.token(node, LineKind.KINDS.kind(LineKind.L_BRACKET)),
 *                 context.token(node, LineKind.KINDS.kind(LineKind.KEY)),
 *                 dangling,
 *                 context.token(node, LineKind.KINDS.kind(LineKind.R_BRACKET)));
 *     }
 *     case ENTRY -> {
 *         if (node.token(LineKind.KINDS.kind(LineKind.EQ)) == null) {
 *             yield context.verbatim(node);
 *         }
 *         final SyntaxNode valueNode = node.child(LineKind.KINDS.kind(LineKind.VALUE));
 *         if (valueNode != null && !context.comments().leading(valueNode).isEmpty()) {
 *             yield context.verbatim(node);
 *         }
 *         final Doc value = valueNode == null || valueNode.text().isEmpty()
 *                 ? Docs.empty() : Docs.concat(Docs.text(" "), context.doc(valueNode));
 *         yield Docs.concat(
 *                 context.token(node, LineKind.KINDS.kind(LineKind.KEY)),
 *                 Docs.text(" "),
 *                 context.token(node, LineKind.KINDS.kind(LineKind.EQ)),
 *                 value);
 *     }
 *     case VALUE -> context.verbatim(node);
 *     case INTERPOLATION, BINARY, PREFIX, LITERAL, PAREN -> Docs.empty();
 *     default -> context.verbatim(node);
 * };
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Instances are mutable, confined to one formatting call and not thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see NodeFormatter
 */
@ApiStatus.NonExtendable
public interface FormatContext {

    /**
     * Returns the immutable settings retained by the driving formatter.
     *
     * @return the exact configured options
     * @throws IllegalStateException if the formatting call has finished
     */
    @NotNull
    FormatOptions options();

    /**
     * Returns the complete comment placement map for the input tree.
     *
     * @return the map built before node formatting began
     * @throws IllegalStateException if the formatting call has finished
     */
    @NotNull
    CommentMap comments();

    /**
     * Returns a completed descendant document with freshly built leading and trailing comments.
     *
     * @param descendant node already completed by the post-order driver
     * @return a new composition around the stored node document
     * @throws NullPointerException if {@code descendant} is {@code null}
     * @throws IllegalArgumentException if {@code descendant} belongs to another syntax tree
     * @throws IllegalStateException if the call has finished, the node has not been formatted yet, or the node lies
     *         inside a retained syntax-error region
     */
    @NotNull
    Doc doc(@NotNull final SyntaxNode descendant);

    /**
     * Returns only a completed descendant's stored document.
     *
     * <p>The caller becomes responsible for emitting both leading and trailing comments.
     *
     * @param descendant node already completed by the post-order driver
     * @return the document returned by the node callback or created for a retained error region
     * @throws NullPointerException if {@code descendant} is {@code null}
     * @throws IllegalArgumentException if {@code descendant} belongs to another syntax tree
     * @throws IllegalStateException if the call has finished, the node has not been formatted yet, or the node lies
     *         inside a retained syntax-error region
     */
    @NotNull
    Doc docWithoutComments(@NotNull final SyntaxNode descendant);

    /**
     * Builds literal text for one token without its trivia.
     *
     * <p>CR, LF and CRLF in token text become literal line documents. Empty token text produces an empty document.
     *
     * @param token any token in the formatted tree
     * @return a literal document for exact token text
     * @throws NullPointerException if {@code token} is {@code null}
     * @throws IllegalArgumentException if {@code token} belongs to another syntax tree
     * @throws IllegalStateException if the formatting call has finished
     */
    @NotNull
    Doc token(@NotNull final SyntaxToken token);

    /**
     * Builds literal text for the first direct token child of a requested kind.
     *
     * <p>A missing token remains missing and produces an empty document. A kind from another registry simply matches no
     * child.
     *
     * @param parent node whose direct token children are searched
     * @param kind requested token kind
     * @return a literal token document, or an empty document when absent
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code parent} belongs to another syntax tree
     * @throws IllegalStateException if the formatting call has finished
     */
    @NotNull
    Doc token(@NotNull final SyntaxNode parent, @NotNull final SyntaxKind kind);

    /**
     * Builds documents for comments placed before one node.
     *
     * @param node comment owner in the formatted tree
     * @return the ordered leading-comment document, or an empty document
     * @throws NullPointerException if {@code node} is {@code null}
     * @throws IllegalArgumentException if {@code node} belongs to another syntax tree
     * @throws IllegalStateException if the formatting call has finished
     */
    @NotNull
    Doc leadingComments(@NotNull final SyntaxNode node);

    /**
     * Builds documents for comments placed after one node.
     *
     * @param node comment owner in the formatted tree
     * @return the ordered trailing-comment document, or an empty document
     * @throws NullPointerException if {@code node} is {@code null}
     * @throws IllegalArgumentException if {@code node} belongs to another syntax tree
     * @throws IllegalStateException if the formatting call has finished
     */
    @NotNull
    Doc trailingComments(@NotNull final SyntaxNode node);

    /**
     * Builds documents for comments placed directly inside one owner.
     *
     * <p>The result never ends with a line document. A line comment forces its enclosing group to break, and the caller
     * follows the result with a line document before later source text.
     *
     * @param node comment owner in the formatted tree
     * @return the ordered dangling-comment document, or an empty document
     * @throws NullPointerException if {@code node} is {@code null}
     * @throws IllegalArgumentException if {@code node} belongs to another syntax tree
     * @throws IllegalStateException if the formatting call has finished
     */
    @NotNull
    Doc danglingComments(@NotNull final SyntaxNode node);

    /**
     * Builds literal source text for a node's semantic range and marks every comment wholly inside it as emitted.
     *
     * <p>For the root, the result instead contains the complete lossless tree text and marks every comment, including
     * trivia before the first token. For every other node, leading and trailing comments owned by the node lie outside
     * its semantic range and are not included. Source line terminators print with the configured separator.
     * Continuation lines retain their original leading whitespace and receive no formatter indentation.
     * Byte-for-byte line endings therefore require matching print settings.
     *
     * @param node any node in the formatted tree, including the current node or root
     * @return original semantic text plus zero-width comment-emission markers
     * @throws NullPointerException if {@code node} is {@code null}
     * @throws IllegalArgumentException if {@code node} belongs to another syntax tree
     * @throws IllegalStateException if the formatting call has finished
     */
    @NotNull
    Doc verbatim(@NotNull final SyntaxNode node);

    /**
     * Returns the capped number of whitespace-only lines immediately before one node.
     *
     * <p>When the node has leading comments, the first comment's raw preceding count is used. Otherwise scanning
     * accepts only spaces, tabs and LF, CRLF or lone CR; other Unicode whitespace stops it. Results are capped by
     * {@link FormatOptions#maxBlankLines()} and memoized by start offset for the call.
     *
     * @param node node whose preceding source gap is inspected
     * @return an inclusive value in {@code [0, 100]}
     * @throws NullPointerException if {@code node} is {@code null}
     * @throws IllegalArgumentException if {@code node} belongs to another syntax tree
     * @throws IllegalStateException if the formatting call has finished
     */
    @Range(from = 0, to = 100)
    int blankLinesBefore(@NotNull final SyntaxNode node);

    /**
     * Builds one mandatory line followed by the capped blank lines preceding a node.
     *
     * @param node node whose preceding source gap determines the separator
     * @return a document containing one or more hard lines
     * @throws NullPointerException if {@code node} is {@code null}
     * @throws IllegalArgumentException if {@code node} belongs to another syntax tree
     * @throws IllegalStateException if the formatting call has finished
     */
    @NotNull
    Doc separatorBefore(@NotNull final SyntaxNode node);
}
