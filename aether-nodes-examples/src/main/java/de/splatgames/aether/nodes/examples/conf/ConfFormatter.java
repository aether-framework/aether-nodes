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

package de.splatgames.aether.nodes.examples.conf;

import de.splatgames.aether.nodes.LanguageResult;
import de.splatgames.aether.nodes.format.Doc;
import de.splatgames.aether.nodes.format.Docs;
import de.splatgames.aether.nodes.format.cst.FormatContext;
import de.splatgames.aether.nodes.format.cst.FormatOptions;
import de.splatgames.aether.nodes.format.cst.FormatResult;
import de.splatgames.aether.nodes.format.cst.Formatter;
import de.splatgames.aether.nodes.format.cst.NodeFormatter;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Formats physical configuration files without changing directive meaning.
 *
 * <p>Complete headers become {@code [name]}; complete entries become {@code key = value} or {@code key =}. Comments
 * stay in place, at most one blank line remains between items, leading blank lines are removed, line endings become LF
 * and a non-empty result ends with exactly one line feed. Empty input stays empty.
 *
 * <p>{@link #format(String, String)} returns the original physical text unchanged when the file has a direct
 * syntax-error node. It likewise preserves a physical directive after another significant token on the same line,
 * because moving that directive to a line start would make {@link ConfCheck#PREPROCESSOR} execute it.
 * A header or entry with a missing required token or an inner dangling comment retains its own source spelling.
 * Other items may be formatted.
 * Macros in name positions are physical parse errors and therefore retain the complete file unchanged.
 *
 * <h2>Thread safety</h2>
 * Instances are stateless. {@link #FORMATTER} is immutable and safe for concurrent calls.
 *
 * <h2>Performance</h2>
 * Formatting and verification are linear in tree and output size. The verifier reparses complete output and checks
 * token stability and idempotence.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ConfCheck
 */
public final class ConfFormatter implements NodeFormatter {

    // @formatter:off
    // @start region="confFormatter"
    /**
     * Verified formatter shared by the string facade, tools and tests.
     */
    @NotNull
    public static final Formatter FORMATTER = Formatter.create(
            new ConfFormatter(),
            FormatOptions.builder(ConfKind.KINDS.setOf(ConfKind.COMMENT))
                    .verifyWith(text -> Objects.requireNonNull(
                            ConfLanguage.LANGUAGE.parse("<formatted>", text).value()))
                    .build());
    // @end
    // @formatter:on

    /**
     * Creates one stateless node formatter.
     */
    public ConfFormatter() {
    }

    /**
     * Formats one configuration node from completed child documents.
     *
     * @param node the current syntax node
     * @param context the active per-call formatting context
     * @return the complete node document excluding automatically placed outer comments
     * @throws NullPointerException if {@code node} or {@code context} is {@code null}
     */
    @NotNull
    @Override
    public Doc format(@NotNull final SyntaxNode node, @NotNull final FormatContext context) {
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(context, "context");
        return switch (ConfKind.KINDS.require(node.kind())) {
            case FILE -> {
                final List<SyntaxNode> children = node.children();
                if (requiresWholeFileRecovery(node)) {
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
            // @formatter:off
            // @start region="confItemFormat"
            case HEADER -> {
                if (node.token(ConfKind.KINDS.kind(ConfKind.KEY)) == null
                        || node.token(ConfKind.KINDS.kind(ConfKind.R_BRACKET)) == null
                        || !context.comments().dangling(node).isEmpty()) {
                    yield context.verbatim(node);
                }
                yield Docs.concat(
                        context.token(node, ConfKind.KINDS.kind(ConfKind.L_BRACKET)),
                        context.token(node, ConfKind.KINDS.kind(ConfKind.KEY)),
                        context.token(node, ConfKind.KINDS.kind(ConfKind.R_BRACKET)));
            }
            case ENTRY -> {
                if (node.token(ConfKind.KINDS.kind(ConfKind.EQ)) == null
                        || !context.comments().dangling(node).isEmpty()) {
                    yield context.verbatim(node);
                }
                final Doc value = node.token(ConfKind.KINDS.kind(ConfKind.VALUE_TEXT)) == null
                        ? Docs.empty()
                        : Docs.concat(
                                Docs.text(" "),
                                context.token(node, ConfKind.KINDS.kind(ConfKind.VALUE_TEXT)));
                yield Docs.concat(
                        context.token(node, ConfKind.KINDS.kind(ConfKind.KEY)),
                        Docs.text(" "),
                        context.token(node, ConfKind.KINDS.kind(ConfKind.EQ)),
                        value);
            }
            // @end
            // @formatter:on
            default -> context.verbatim(node);
        };
    }

    // @formatter:off
    // @start region="confFormat"
    /**
     * Parses and formats one named physical source string.
     *
     * <p>The original text is returned when output verification fails or full-file recovery is required. Full-file
     * recovery preserves every character, including CR, LF and CRLF line endings. Malformed source never throws.
     *
     * @param name the source display name, including an empty name
     * @param text the complete physical source text
     * @return verified formatted text, or {@code text} when formatting is unsafe
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static String format(@NotNull final String name, @NotNull final String text) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(text, "text");
        final LanguageResult<SyntaxTree> parsed = ConfLanguage.LANGUAGE.parse(name, text);
        final SyntaxTree tree = Objects.requireNonNull(parsed.value());
        if (requiresWholeFileRecovery(tree.root())) {
            return text;
        }
        final FormatResult result = FORMATTER.format(tree);
        return result.succeeded() ? result.text() : text;
    }
    // @end
    // @formatter:on

    /**
     * Reports whether formatting the root could change physical preprocessing semantics.
     *
     * <p>Error nodes and directives after a significant token require the string facade to retain the complete source.
     * The node formatter uses the same predicate so both routes select the same conservative region.
     *
     * @param root the parsed configuration-file root
     * @return whether the complete physical source must remain unchanged
     */
    private static boolean requiresWholeFileRecovery(@NotNull final SyntaxNode root) {
        for (final SyntaxNode child : root.children()) {
            if (child.kind().isError()) {
                return true;
            }
            if (child.kind().equals(ConfKind.KINDS.kind(ConfKind.DIRECTIVE_LINE))
                    && !ConfViews.Directive.TYPE.require(child).startsLine()) {
                return true;
            }
        }
        return false;
    }
}
