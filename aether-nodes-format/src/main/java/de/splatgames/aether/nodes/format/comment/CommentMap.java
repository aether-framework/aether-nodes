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

package de.splatgames.aether.nodes.format.comment;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.format.Doc;
import de.splatgames.aether.nodes.format.FormatCodes;
import de.splatgames.aether.nodes.format.internal.CancellationCadence;
import de.splatgames.aether.nodes.format.internal.CommentExcerpt;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxProblem;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Places syntax comment trivia on formatter-owned nodes and verifies exactly-once document emission.
 *
 * <h2>Usage</h2>
 * The comment kinds usually come from the language's registry flags:
 * <!-- @formatter:off -->
 * {@snippet lang=java id=commentMapBuild :
 * final String text = "# port\nport = 80\n# http\n";
 * final SyntaxTree tree = Objects.requireNonNull(LineConfigLanguage.parse("app.cfg", text).value());
 * final KindSet commentKinds = KindSet.copyOf(tree.root().kind().registry().kinds().stream()
 *         .filter(SyntaxKind::isComment)
 *         .toList());
 * final CommentMap comments = CommentMap.build(tree.root(), commentKinds, CommentRule.defaults());
 * return comments.all().stream()
 *         .map(comment -> comment.placement() + " " + comment.owner().kind().name() + " " + comment.text())
 *         .collect(Collectors.joining("\n"));
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Placement</h2>
 * Comments are visited in document order. For each comment, the enclosing node is the deepest node found by starting
 * at the map root and descending only through child nodes whose semantic range contains the entire comment. The root is
 * the enclosure when no child contains the comment, even when the root's own semantic range excludes it. The preceding
 * node is the last direct child node of the enclosure ending at or before the comment starts; the following node is the
 * first
 * direct child node starting at or after the comment ends.
 *
 * <p>By default, trailing trivia with a preceding node is trailing on that node. Otherwise a following node receives
 * a leading comment; without one, a preceding node receives a trailing comment; without either, the comment dangles on
 * the
 * enclosure. A {@link CommentRule} may override that decision. Building from a subtree includes the first token's
 * leading trivia and last token's trailing trivia, but placement is relative only to that subtree. Layout facts always
 * use the whole tree text.
 *
 * <h2>Verification</h2>
 * A formatter must emit every placed comment exactly once, including dangling comments from every formatted node.
 * {@link #verifyEmitted(Doc)} scans internal comment markers and reports {@code AN0901} when some layout drops a
 * comment and {@code AN0902} when some layout duplicates one. Each {@link Doc.IfBreak} is treated independently: the
 * minimum and maximum count are selected across its two branches. Correlated if-breaks sharing a group identity may
 * therefore report
 * both codes. Formatter authors avoid that conservative result by putting the comment outside the if-break or in both
 * branches of one if-break.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe after {@link #build(SyntaxNode, KindSet, CommentRule)} returns. The supplied
 * rule runs only during construction and is not retained.
 *
 * <h2>Performance</h2>
 * Building takes linear time in nodes, tokens, trivia pieces and comments, plus one linear materialization of the whole
 * tree text and the rule's own cost. A custom decision in a subtree may add work proportional to owner depth. Queries
 * have expected constant cost. Verification scans ordinary document occurrences directly and merges sparse ranges only
 * through enclosing if-breaks. Completed if-break identities are memoized, so a shared if-break DAG does not expand
 * into its occurrence tree. Both operations are iterative and poll cancellation every 1,024 proportional steps.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CommentRule
 * @see PlacedComment
 */
public final class CommentMap {

    /**
     * Root whose token trivia was inspected.
     */
    @NotNull
    private final SyntaxNode root;

    /**
     * Frozen placement lists keyed by red node value equality.
     */
    @NotNull
    private final Map<SyntaxNode, Owned> byOwner;

    /**
     * Every placement in comment document order.
     */
    @NotNull
    private final List<PlacedComment> all;

    /**
     * Identity mapping from this map's placements to their document-order indexes.
     */
    @NotNull
    private final IdentityHashMap<PlacedComment, Integer> indexes;

    /**
     * Stores one completed immutable placement result.
     *
     * @param root the build root
     * @param byOwner the frozen owner lookup
     * @param all every comment in document order
     * @param indexes identity indexes for verification
     * @throws NullPointerException if an argument is {@code null}
     */
    private CommentMap(@NotNull final SyntaxNode root, @NotNull final Map<SyntaxNode, Owned> byOwner,
                       @NotNull final List<PlacedComment> all,
                       @NotNull final IdentityHashMap<PlacedComment, Integer> indexes) {
        this.root = Objects.requireNonNull(root, "root");
        this.byOwner = Objects.requireNonNull(byOwner, "byOwner");
        this.all = Objects.requireNonNull(all, "all");
        this.indexes = Objects.requireNonNull(indexes, "indexes");
    }

    /**
     * Places matching comment trivia with no cancellable token.
     *
     * <p>The result includes every matching trivia piece on every token below {@code root}, in document order. A trivia
     * kind from another registry never matches. Kinds in {@code commentKinds} that are not trivia also never match.
     * Returning {@code null} from {@code rule} accepts the context's default decision. Exceptions from the rule
     * propagate unchanged.
     *
     * @param root the whole-tree or subtree node whose tokens are inspected
     * @param commentKinds kinds treated as comments
     * @param rule placement customization invoked in comment document order
     * @return a new immutable placement map
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code commentKinds} belongs to another registry, or the rule chooses an
     *         owner from another tree or outside a subtree root
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static CommentMap build(@NotNull final SyntaxNode root, @NotNull final KindSet commentKinds,
                                   @NotNull final CommentRule rule) {
        return build(root, commentKinds, rule, Cancellation.NONE);
    }

    /**
     * Places matching comment trivia while polling cancellation at a bounded cadence.
     *
     * <p>Cancellation is checked after all null and registry validation but before traversal, then every 1,024
     * proportional walk, layout or result-freezing steps. Cancellation and exceptions from the rule escape without
     * exposing a partial map.
     * The result otherwise follows {@link #build(SyntaxNode, KindSet, CommentRule)}.
     *
     * @param root the whole-tree or subtree node whose tokens are inspected
     * @param commentKinds kinds treated as comments
     * @param rule placement customization invoked in comment document order
     * @param cancellation token checked before and during traversal
     * @return a new immutable placement map
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code commentKinds} belongs to another registry, or the rule chooses an
     *         owner from another tree or outside a subtree root
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    @Contract(value = "_, _, _, _ -> new", pure = true)
    @SuppressWarnings("ReferenceEquality")
    public static CommentMap build(@NotNull final SyntaxNode root, @NotNull final KindSet commentKinds,
                                   @NotNull final CommentRule rule, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(commentKinds, "commentKinds");
        Objects.requireNonNull(rule, "rule");
        Objects.requireNonNull(cancellation, "cancellation");
        if (commentKinds.registry() != root.kind().registry()) {
            throw new IllegalArgumentException("commentKinds belongs to another kind registry than the tree");
        }

        final CancellationCadence cadence = new CancellationCadence(cancellation);
        cadence.start();
        final String text = root.tree().text();
        final PlacementWalk.Result walked = PlacementWalk.walk(root, commentKinds, rule, text, cadence);
        final List<PlacedComment> all = List.copyOf(walked.all());
        final HashMap<SyntaxNode, Owned> byOwner = new HashMap<>();
        for (final Map.Entry<SyntaxNode, PlacementWalk.Bucket> entry : walked.byOwner().entrySet()) {
            cadence.step();
            final PlacementWalk.Bucket bucket = entry.getValue();
            byOwner.put(entry.getKey(), new Owned(
                    List.copyOf(bucket.leading()), List.copyOf(bucket.trailing()), List.copyOf(bucket.dangling())));
        }
        final IdentityHashMap<PlacedComment, Integer> indexes = new IdentityHashMap<>();
        for (int index = 0; index < all.size(); index++) {
            cadence.step();
            indexes.put(all.get(index), index);
        }
        return new CommentMap(root, Map.copyOf(byOwner), all, indexes);
    }

    /**
     * Returns the node whose token trivia the map covers.
     *
     * @return the whole-tree or subtree build root
     */
    @NotNull
    @Contract(pure = true)
    public SyntaxNode root() {
        return this.root;
    }

    /**
     * Returns comments printed before one node.
     *
     * <p>A value-equal node obtained by independent navigation finds the same list. A node in the same tree with no
     * placements, including one outside a subtree root, returns an empty list.
     *
     * @param node the node whose leading comments are requested
     * @return an unmodifiable document-order list, possibly empty
     * @throws NullPointerException if {@code node} is {@code null}
     * @throws IllegalArgumentException if {@code node} belongs to another syntax tree
     */
    @NotNull
    public @Unmodifiable List<PlacedComment> leading(@NotNull final SyntaxNode node) {
        return this.owned(node).leading;
    }

    /**
     * Returns comments printed after one node.
     *
     * <p>A value-equal node obtained by independent navigation finds the same list. A node in the same tree with no
     * placements, including one outside a subtree root, returns an empty list.
     *
     * @param node the node whose trailing comments are requested
     * @return an unmodifiable document-order list, possibly empty
     * @throws NullPointerException if {@code node} is {@code null}
     * @throws IllegalArgumentException if {@code node} belongs to another syntax tree
     */
    @NotNull
    public @Unmodifiable List<PlacedComment> trailing(@NotNull final SyntaxNode node) {
        return this.owned(node).trailing;
    }

    /**
     * Returns comments whose owner places them without an attachment child.
     *
     * <p>A value-equal node obtained by independent navigation finds the same list. A node in the same tree with no
     * placements, including one outside a subtree root, returns an empty list.
     *
     * @param node the node whose dangling comments are requested
     * @return an unmodifiable document-order list, possibly empty
     * @throws NullPointerException if {@code node} is {@code null}
     * @throws IllegalArgumentException if {@code node} belongs to another syntax tree
     */
    @NotNull
    public @Unmodifiable List<PlacedComment> dangling(@NotNull final SyntaxNode node) {
        return this.owned(node).dangling;
    }

    /**
     * Returns every placement in comment document order.
     *
     * <p>Each value occurs in exactly one owner list of the matching placement role.
     *
     * @return the stored unmodifiable list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<PlacedComment> all() {
        return this.all;
    }

    /**
     * Verifies that every placed comment is emitted exactly once in every possible layout.
     *
     * <p>An emission is an annotated document carrying the internal marker for the identical {@link PlacedComment}
     * instance in this map. Markers from other maps and unrelated annotations are ignored while their contents remain
     * scanned. Problems follow comment document order, with {@code AN0901} before {@code AN0902} for one comment. An
     * empty result means every comment occurs exactly once for every independent if-break choice.
     *
     * <p>The returned problem carries the comment's range and the bound framework message:
     * <!-- @formatter:off -->
     * {@snippet lang=java id=commentVerifyDropped :
     * final String text = "# port\nport = 80\n";
     * final SyntaxTree tree = Objects.requireNonNull(LineConfigLanguage.parse("app.cfg", text).value());
     * final KindSet commentKinds = KindSet.copyOf(tree.root().kind().registry().kinds().stream()
     *         .filter(SyntaxKind::isComment)
     *         .toList());
     * final CommentMap comments = CommentMap.build(tree.root(), commentKinds, CommentRule.defaults());
     * return comments.verifyEmitted(Docs.text("port = 80")).stream()
     *         .map(problem -> problem.code().id() + " " + problem.message())
     *         .collect(Collectors.joining("\n"));
     * }
     * <!-- @formatter:on -->
     *
     * @param doc the complete formatter document to verify
     * @return an unmodifiable problem list
     * @throws NullPointerException if {@code doc} is {@code null}
     */
    @NotNull
    public @Unmodifiable List<SyntaxProblem> verifyEmitted(@NotNull final Doc doc) {
        return this.verifyEmitted(doc, Cancellation.NONE);
    }

    /**
     * Verifies exactly-once comment emission while polling cancellation at a bounded cadence.
     *
     * <p>Cancellation is checked after null validation and before scanning, then every 1,024 proportional document,
     * branch-merge or placed-comment steps. The count and problem semantics follow {@link #verifyEmitted(Doc)}.
     *
     * @param doc the complete formatter document to verify
     * @param cancellation token checked before and during traversal
     * @return an unmodifiable problem list
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    public @Unmodifiable List<SyntaxProblem> verifyEmitted(@NotNull final Doc doc,
                                                            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(doc, "doc");
        Objects.requireNonNull(cancellation, "cancellation");
        final CancellationCadence cadence = new CancellationCadence(cancellation);
        cadence.start();
        final EmissionCount.Counts counts = EmissionCount.scan(doc, this.indexes, cadence);
        final ArrayList<SyntaxProblem> problems = new ArrayList<>();
        for (int index = 0; index < this.all.size(); index++) {
            cadence.step();
            final PlacedComment comment = this.all.get(index);
            if (counts.minimum()[index] == 0L) {
                problems.add(new SyntaxProblem(
                        FormatCodes.COMMENT_DROPPED,
                        comment.range(),
                        FormatCodes.COMMENT_DROPPED.template()
                                .bind(Arg.code("excerpt", CommentExcerpt.of(comment.text())))
                                .toPlainString()));
            }
            if (counts.maximum()[index] > 1L) {
                problems.add(new SyntaxProblem(
                        FormatCodes.COMMENT_DUPLICATED,
                        comment.range(),
                        FormatCodes.COMMENT_DUPLICATED.template()
                                .bind(Arg.code("excerpt", CommentExcerpt.of(comment.text())),
                                        Arg.number("count", counts.maximum()[index]))
                                .toPlainString()));
            }
        }
        return List.copyOf(problems);
    }

    /**
     * Returns a bounded summary naming the placement count and root.
     *
     * @return {@code CommentMap[comments=n, root=root]}
     */
    @NotNull
    @Override
    public String toString() {
        return "CommentMap[comments=" + this.all.size() + ", root=" + this.root + "]";
    }

    /**
     * Validates tree identity and returns one owner bucket or the shared empty bucket.
     *
     * @param node the queried node
     * @return the stored or empty immutable bucket
     * @throws NullPointerException if {@code node} is {@code null}
     * @throws IllegalArgumentException if {@code node} belongs to another syntax tree
     */
    @NotNull
    @SuppressWarnings("ReferenceEquality")
    private Owned owned(@NotNull final SyntaxNode node) {
        Objects.requireNonNull(node, "node");
        if (node.tree() != this.root.tree()) {
            throw new IllegalArgumentException("node belongs to another syntax tree");
        }
        return this.byOwner.getOrDefault(node, Owned.EMPTY);
    }

    /**
     * Stores one node's three frozen placement lists.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Owned {

        /**
         * Shared immutable bucket for nodes with no comments.
         */
        @NotNull
        private static final Owned EMPTY = new Owned(List.of(), List.of(), List.of());

        /**
         * Comments printed before the owner.
         */
        @NotNull
        private final List<PlacedComment> leading;

        /**
         * Comments printed after the owner.
         */
        @NotNull
        private final List<PlacedComment> trailing;

        /**
         * Comments placed by the owner without an attachment child.
         */
        @NotNull
        private final List<PlacedComment> dangling;

        /**
         * Creates one frozen owner bucket.
         *
         * @param leading comments printed before the owner
         * @param trailing comments printed after the owner
         * @param dangling comments placed directly by the owner
         * @throws NullPointerException if an argument is {@code null}
         */
        Owned(@NotNull final List<PlacedComment> leading, @NotNull final List<PlacedComment> trailing,
              @NotNull final List<PlacedComment> dangling) {
            this.leading = Objects.requireNonNull(leading, "leading");
            this.trailing = Objects.requireNonNull(trailing, "trailing");
            this.dangling = Objects.requireNonNull(dangling, "dangling");
        }
    }
}
