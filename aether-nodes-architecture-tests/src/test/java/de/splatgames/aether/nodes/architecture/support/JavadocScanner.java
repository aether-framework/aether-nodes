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

package de.splatgames.aether.nodes.architecture.support;

import com.sun.source.doctree.BlockTagTree;
import com.sun.source.doctree.DocCommentTree;
import com.sun.source.doctree.DocTree;
import com.sun.source.doctree.EndElementTree;
import com.sun.source.doctree.LinkTree;
import com.sun.source.doctree.ReferenceTree;
import com.sun.source.doctree.SeeTree;
import com.sun.source.doctree.StartElementTree;
import com.sun.source.doctree.TextTree;
import com.sun.source.util.DocTreeScanner;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Extracts prose, text and links from structured JavaDoc trees.
 *
 * <p>Prose excludes code-like tags, metadata tags, references, attributes and HTML preformatted regions while retaining
 * visible link labels. Methods preserve document order and return immutable snapshots. The stateless utility is
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class JavadocScanner {

    /**
     * JavaDoc kinds whose descendants are not natural-language prose.
     *
     * <p>Standard prose block tags are classified separately because the compiler represents them as unknown tags.
     */
    private static final Set<DocTree.Kind> NON_PROSE = Set.of(
            DocTree.Kind.CODE,
            DocTree.Kind.LITERAL,
            DocTree.Kind.SNIPPET,
            DocTree.Kind.ATTRIBUTE,
            DocTree.Kind.REFERENCE,
            DocTree.Kind.AUTHOR,
            DocTree.Kind.SINCE,
            DocTree.Kind.VERSION,
            DocTree.Kind.SERIAL,
            DocTree.Kind.SERIAL_DATA,
            DocTree.Kind.SERIAL_FIELD,
            DocTree.Kind.VALUE,
            DocTree.Kind.UNKNOWN_INLINE_TAG,
            DocTree.Kind.UNKNOWN_BLOCK_TAG,
            DocTree.Kind.ERRONEOUS);

    /**
     * Standard block tags whose descriptions are ordinary prose despite their compiler representation.
     */
    private static final Set<String> STANDARD_PROSE_BLOCK_TAGS = Set.of("apiNote", "implNote", "implSpec");

    /**
     * Prevents utility-class instantiation.
     *
     * @throws AssertionError always
     */
    private JavadocScanner() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns natural-language text nodes eligible for wording checks.
     *
     * @param comment structured JavaDoc comment
     * @return immutable prose nodes in document order
     * @throws NullPointerException if {@code comment} is {@code null}
     */
    @NotNull
    public static @Unmodifiable List<Prose> prose(@NotNull final DocCommentTree comment) {
        Objects.requireNonNull(comment, "comment");
        final List<Prose> result = new ArrayList<>();
        new DocTreeScanner<Void, Void>() {
            /**
             * Number of active non-prose tag ancestors.
             */
            private int blockedDepth;

            /**
             * Open HTML preformatted element names in the current sibling list.
             */
            private final Deque<String> openPreformattedElements = new ArrayDeque<>();

            /**
             * Scans one sibling list without allowing unclosed elements to escape it.
             *
             * @param nodes siblings to scan
             * @param unused scanner context
             * @return scan continuation result
             */
            @Override
            @Nullable
            public Void scan(@NotNull final Iterable<? extends DocTree> nodes, @Nullable final Void unused) {
                final int inheritedDepth = this.openPreformattedElements.size();
                final Void scanned = super.scan(nodes, unused);
                while (this.openPreformattedElements.size() > inheritedDepth) {
                    this.openPreformattedElements.removeLast();
                }
                return scanned;
            }

            /**
             * Tracks suppressing ancestry and matching HTML start/end siblings.
             *
             * @param node node to scan, possibly absent
             * @param unused scanner context
             * @return always {@code null}
             */
            @Override
            @Nullable
            public Void scan(@Nullable final DocTree node, @Nullable final Void unused) {
                if (node == null) {
                    return null;
                }
                if (node instanceof final EndElementTree end && isPreformatted(end.getName().toString())) {
                    final String name = end.getName().toString().toLowerCase(Locale.ROOT);
                    if (!this.openPreformattedElements.isEmpty()
                            && this.openPreformattedElements.getLast().equals(name)) {
                        this.openPreformattedElements.removeLast();
                    }
                }
                final boolean blocked = blocksProse(node);
                if (blocked) {
                    this.blockedDepth++;
                }
                if (node instanceof final TextTree text && this.blockedDepth == 0
                        && this.openPreformattedElements.isEmpty()) {
                    result.add(new Prose(node, text.getBody()));
                }
                final Void scanned = super.scan(node, unused);
                if (blocked) {
                    this.blockedDepth--;
                }
                if (node instanceof final StartElementTree start && !start.isSelfClosing()
                        && isPreformatted(start.getName().toString())) {
                    this.openPreformattedElements.addLast(start.getName().toString().toLowerCase(Locale.ROOT));
                }
                return scanned;
            }
        }.scan(comment, null);
        return List.copyOf(result);
    }

    /**
     * Reports whether a JavaDoc node suppresses wording-check prose.
     *
     * @param node JavaDoc node to inspect
     * @return {@code true} when descendants of the node are non-prose
     */
    private static boolean blocksProse(@NotNull final DocTree node) {
        if (!NON_PROSE.contains(node.getKind())) {
            return false;
        }
        return !(node instanceof final BlockTagTree tag
                && STANDARD_PROSE_BLOCK_TAGS.contains(tag.getTagName()));
    }

    /**
     * Returns all text nodes, including literal and code bodies.
     *
     * @param comment structured JavaDoc comment
     * @return immutable text-node list in document order
     * @throws NullPointerException if {@code comment} is {@code null}
     */
    @NotNull
    public static @Unmodifiable List<DocTree> allText(@NotNull final DocCommentTree comment) {
        Objects.requireNonNull(comment, "comment");
        final List<DocTree> result = new ArrayList<>();
        new DocTreeScanner<Void, Void>() {
            /**
             * Records every text node reached by the structured scanner.
             *
             * @param node text node
             * @param unused scanner context
             * @return always {@code null}
             */
            @Override
            @Nullable
            public Void visitText(@NotNull final TextTree node, @Nullable final Void unused) {
                result.add(node);
                return super.visitText(node, unused);
            }
        }.scan(comment, null);
        return List.copyOf(result);
    }

    /**
     * Returns reference nodes from inline links and reference-form see tags.
     *
     * @param comment structured JavaDoc comment
     * @return immutable reference list in document order
     * @throws NullPointerException if {@code comment} is {@code null}
     */
    @NotNull
    public static @Unmodifiable List<ReferenceTree> links(@NotNull final DocCommentTree comment) {
        Objects.requireNonNull(comment, "comment");
        final List<ReferenceTree> result = new ArrayList<>();
        new DocTreeScanner<Void, Void>() {
            /**
             * Records the reference of an inline link or plain link.
             *
             * @param node link tree
             * @param unused scanner context
             * @return scan continuation result
             */
            @Override
            @Nullable
            public Void visitLink(@NotNull final LinkTree node, @Nullable final Void unused) {
                if (node.getReference() != null) {
                    result.add(node.getReference());
                }
                return super.visitLink(node, unused);
            }

            /**
             * Records a see tag only when its first item is a Java reference.
             *
             * @param node see tag
             * @param unused scanner context
             * @return scan continuation result
             */
            @Override
            @Nullable
            public Void visitSee(@NotNull final SeeTree node, @Nullable final Void unused) {
                final List<? extends DocTree> references = node.getReference();
                if (!references.isEmpty() && references.getFirst() instanceof final ReferenceTree reference) {
                    result.add(reference);
                }
                return super.visitSee(node, unused);
            }
        }.scan(comment, null);
        return List.copyOf(result);
    }

    /**
     * Concatenates text bodies reachable from a sequence of JavaDoc trees.
     *
     * @param trees JavaDoc trees forming a description or tag body
     * @return concatenated text and literal bodies without inserted separators
     * @throws NullPointerException if {@code trees} is {@code null}
     */
    @NotNull
    public static String text(@NotNull final List<? extends DocTree> trees) {
        Objects.requireNonNull(trees, "trees");
        final StringBuilder result = new StringBuilder();
        final DocTreeScanner<Void, Void> scanner = new DocTreeScanner<>() {
            /**
             * Appends one text body.
             *
             * @param node text node
             * @param unused scanner context
             * @return always {@code null}
             */
            @Override
            @Nullable
            public Void visitText(@NotNull final TextTree node, @Nullable final Void unused) {
                result.append(node.getBody());
                return super.visitText(node, unused);
            }
        };
        scanner.scan(trees, null);
        return result.toString();
    }

    /**
     * Tests whether an HTML element name starts or ends a prose-suppressed region.
     *
     * @param name element name
     * @return {@code true} for {@code pre} or {@code code}, ignoring case
     */
    private static boolean isPreformatted(@NotNull final String name) {
        final String normalized = name.toLowerCase(Locale.ROOT);
        return "pre".equals(normalized) || "code".equals(normalized);
    }

    /**
     * Couples one prose text node with its body.
     *
     * @param node source JavaDoc node used for findings
     * @param text exact text body
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Prose(@NotNull DocTree node, @NotNull String text) {

        /**
         * Rejects null prose components.
         *
         * @param node source JavaDoc node
         * @param text exact text body
         * @throws NullPointerException if either component is {@code null}
         */
        public Prose {
            Objects.requireNonNull(node, "node");
            Objects.requireNonNull(text, "text");
        }
    }
}
