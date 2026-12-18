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
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Formats one concrete-syntax node from already formatted child documents.
 *
 * <h2>Callback order</h2>
 * {@link Formatter} invokes {@link #format(SyntaxNode, FormatContext)} exactly once per selected node in post-order:
 * children precede their parent and siblings retain document order. The root is always selected. Under
 * {@link SyntaxErrorPolicy#VERBATIM}, a non-root node containing an error kind becomes one retained region; that node
 * and its descendants do not reach the callback. Direct tokens have no callback; their containing node emits them
 * through {@link FormatContext#token(de.splatgames.aether.nodes.syntax.SyntaxToken)}, including an error token directly
 * under the root that does not form a verbatim region.
 *
 * <p>An implementation obtains child documents from {@link FormatContext#doc(SyntaxNode)} and does not invoke itself
 * recursively. Omitting a child document also omits its tokens and comments. Comment verification reports dropped or
 * duplicated comments; a configured verification parser additionally reports token changes as {@code AN0905}.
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
 * <h2>Failures</h2>
 * The callback returns a non-null document. Returning {@code null} makes the driving formatter throw a
 * {@link NullPointerException} naming the node. Any exception thrown by an implementation propagates unchanged, and the
 * context becomes unusable before it escapes.
 *
 * <h2>Thread safety</h2>
 * Implementations are normally stateless. A {@link Formatter} can be shared between threads only when its node
 * formatter, comment rule and verification parser are thread-safe; each call receives a distinct context.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Formatter
 * @see FormatContext
 */
@ApiStatus.OverrideOnly
@FunctionalInterface
public interface NodeFormatter {

    /**
     * Builds the document for one node after its selected children have been formatted.
     *
     * @param node node currently being formatted
     * @param context per-call access to child documents, tokens, comments and options
     * @return the complete non-null document for {@code node}, excluding its automatic leading and trailing comments
     */
    @NotNull
    Doc format(@NotNull final SyntaxNode node, @NotNull final FormatContext context);
}
