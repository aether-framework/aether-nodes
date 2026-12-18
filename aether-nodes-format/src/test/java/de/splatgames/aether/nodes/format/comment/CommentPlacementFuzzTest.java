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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.format.Doc;
import de.splatgames.aether.nodes.format.Docs;
import de.splatgames.aether.nodes.format.internal.CommentMarker;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxProblem;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.green.GreenElement;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import de.splatgames.aether.nodes.syntax.green.GreenTrivia;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes linear placement against literal range descent and emission ranges against branch enumeration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CommentPlacementFuzzTest {

    /**
     * Literal comment texts in the fixed verification map.
     */
    @NotNull
    private static final String[] VERIFY_TEXTS = {"/*a*/", "/*b*/", "/*c*/"};

    /**
     * Literal starts in the fixed verification map.
     */
    @NotNull
    private static final int[] VERIFY_STARTS = {4, 10, 16};

    /**
     * Literal ends in the fixed verification map.
     */
    @NotNull
    private static final int[] VERIFY_ENDS = {9, 15, 21};

    @FuzzTest
    @DisplayName("optimized placement matches literal range descent on bounded random green trees")
    void placementMatchesReference(@NotNull final FuzzedDataProvider data) {
        final SyntaxTree tree = randomTree(data);
        final List<NaivePlacement.Observation> expected =
                NaivePlacement.observe(tree.root(), CommentTestLanguage.comments());
        final ArrayList<CommentContext> contexts = new ArrayList<>();
        final CommentMap first = CommentMap.build(tree.root(), CommentTestLanguage.comments(), context -> {
            contexts.add(context);
            return null;
        });
        final CommentMap second = CommentMap.build(
                tree.root(), CommentTestLanguage.comments(), CommentRule.defaults());
        final List<SyntaxNode> nodes = nodes(tree.root());

        assertThat(expected).isNotEmpty();
        assertThat(expected.getFirst().enclosing().kind())
                .isEqualTo(CommentTestLanguage.kind(CommentTestLanguage.Kind.ENTRY));
        assertThat(contexts).hasSameSizeAs(expected);
        assertThat(first.all()).hasSameSizeAs(expected);
        assertThat(first.all()).extracting(PlacedComment::trivia)
                .containsExactlyElementsOf(expected.stream().map(NaivePlacement.Observation::trivia).toList());
        assertThat(first.all().stream().map(CommentPlacementFuzzTest::placementSummary).toList())
                .isEqualTo(second.all().stream().map(CommentPlacementFuzzTest::placementSummary).toList());

        for (int index = 0; index < expected.size(); index++) {
            final NaivePlacement.Observation observation = expected.get(index);
            final CommentContext context = contexts.get(index);
            final PlacedComment placed = first.all().get(index);
            assertThat(context.enclosing()).isEqualTo(observation.enclosing());
            assertThat(context.preceding()).isEqualTo(observation.preceding());
            assertThat(context.following()).isEqualTo(observation.following());
            assertThat(context.defaultDecision()).isEqualTo(observation.decision());
            assertThat(placed.owner().tree()).isSameAs(tree);
            final List<PlacedComment> owned = switch (placed.placement()) {
                case LEADING -> first.leading(placed.owner());
                case TRAILING -> first.trailing(placed.owner());
                case DANGLING -> first.dangling(placed.owner());
            };
            final long memberships = nodes.stream()
                    .flatMap(node -> Stream.of(first.leading(node), first.trailing(node), first.dangling(node)))
                    .flatMap(List::stream)
                    .filter(placed::equals)
                    .count();
            assertThat(owned).contains(placed);
            assertThat(memberships).isEqualTo(1L);
        }
        for (final SyntaxNode subtree : nodes) {
            assertSubtreeMatchesReference(subtree);
        }
    }

    @FuzzTest
    @DisplayName("verification matches exhaustive independent if-break enumeration")
    void verificationMatchesEnumeration(@NotNull final FuzzedDataProvider data) {
        final CommentMap map = CommentMap.build(
                CommentTestLanguage.parse("x=1 /*a*/ /*b*/ /*c*/\n").root(),
                CommentTestLanguage.comments(), CommentRule.defaults());
        final Doc[] markers = new Doc[map.all().size()];
        for (int index = 0; index < markers.length; index++) {
            markers[index] = Docs.annotated(new CommentMarker(map.all().get(index)), Docs.text(VERIFY_TEXTS[index]));
        }

        final Doc[] current = {Docs.ifBreak(markers[0], Docs.empty())};
        final int[] ifBreaks = {1};
        final int operations = data.consumeInt(0, 31);
        for (int operation = 0; operation < operations; operation++) {
            final Doc leaf = randomLeaf(data, markers);
            switch (data.consumeInt(0, 4)) {
                case 0 -> current[0] = Docs.concat(current[0], leaf);
                case 1 -> current[0] = new Doc.Group(current[0], false, null);
                case 2 -> current[0] = Docs.lineSuffix(current[0]);
                case 3 -> {
                    if (ifBreaks[0] < 8) {
                        current[0] = data.consumeBoolean()
                                ? Docs.ifBreak(current[0], leaf) : Docs.ifBreak(leaf, current[0]);
                        ifBreaks[0]++;
                    } else {
                        current[0] = Docs.concat(current[0], leaf);
                    }
                }
                case 4 -> current[0] = new Doc.Fill(List.of(current[0], Docs.line(), leaf));
                default -> throw new AssertionError("unreachable document operation");
            }
        }

        assertThat(ifBreaks[0]).isBetween(1, 8);
        final long[] minimum = {Long.MAX_VALUE, Long.MAX_VALUE, Long.MAX_VALUE};
        final long[] maximum = new long[3];
        final IdentityHashMap<PlacedComment, Integer> indexes = new IdentityHashMap<>();
        for (int index = 0; index < map.all().size(); index++) {
            indexes.put(map.all().get(index), index);
        }
        for (int mask = 0; mask < 1 << ifBreaks[0]; mask++) {
            final long[] counts = enumerate(current[0], indexes, mask);
            for (int index = 0; index < counts.length; index++) {
                minimum[index] = Math.min(minimum[index], counts[index]);
                maximum[index] = Math.max(maximum[index], counts[index]);
            }
        }

        assertThat(map.verifyEmitted(current[0]).stream().map(SyntaxProblem::toString).toList())
                .isEqualTo(expectedProblems(minimum, maximum));
    }

    /**
     * Compares one subtree build with literal range descent.
     *
     * @param root the subtree root to build and observe
     */
    private static void assertSubtreeMatchesReference(@NotNull final SyntaxNode root) {
        final List<NaivePlacement.Observation> expected =
                NaivePlacement.observe(root, CommentTestLanguage.comments());
        final ArrayList<CommentContext> contexts = new ArrayList<>();
        final CommentMap actual = CommentMap.build(root, CommentTestLanguage.comments(), context -> {
            contexts.add(context);
            return null;
        });

        assertThat(actual.all()).extracting(PlacedComment::trivia)
                .containsExactlyElementsOf(expected.stream().map(NaivePlacement.Observation::trivia).toList());
        assertThat(contexts).hasSameSizeAs(expected);
        for (int index = 0; index < expected.size(); index++) {
            final NaivePlacement.Observation observation = expected.get(index);
            final CommentContext context = contexts.get(index);
            assertThat(context.enclosing()).isEqualTo(observation.enclosing());
            assertThat(context.preceding()).isEqualTo(observation.preceding());
            assertThat(context.following()).isEqualTo(observation.following());
            assertThat(context.defaultDecision()).isEqualTo(observation.decision());
        }
    }

    /**
     * Collects every node cursor in a small generated tree.
     *
     * @param root generated tree root
     * @return all nodes in preorder
     */
    @NotNull
    private static List<SyntaxNode> nodes(@NotNull final SyntaxNode root) {
        final ArrayList<SyntaxNode> nodes = new ArrayList<>();
        final ArrayDeque<SyntaxNode> work = new ArrayDeque<>();
        work.push(root);
        while (!work.isEmpty()) {
            final SyntaxNode node = work.pop();
            nodes.add(node);
            for (int index = node.elementCount() - 1; index >= 0; index--) {
                if (node.element(index) instanceof SyntaxNode child) {
                    work.push(child);
                }
            }
        }
        return List.copyOf(nodes);
    }

    /**
     * Builds a bounded branching random tree containing one guaranteed nested comment.
     *
     * @param data fuzz input provider
     * @return a detached tree with at most two hundred generated elements
     */
    @NotNull
    private static SyntaxTree randomTree(@NotNull final FuzzedDataProvider data) {
        final GreenTrivia guaranteedComment = CommentTestLanguage.trivia(
                CommentTestLanguage.kind(CommentTestLanguage.Kind.COMMENT), "/*seed*/");
        final GreenNode guaranteed = CommentTestLanguage.node(CommentTestLanguage.Kind.ENTRY, List.of(
                CommentTestLanguage.token(
                        CommentTestLanguage.Kind.IDENT, "a", List.of(), List.of(guaranteedComment)),
                CommentTestLanguage.token(CommentTestLanguage.Kind.IDENT, "a", List.of(), List.of())));

        final GreenElement[] nested = {randomToken(data)};
        final int depth = data.consumeInt(2, 12);
        for (int level = 0; level < depth; level++) {
            final CommentTestLanguage.Kind kind = switch (data.consumeInt(0, 2)) {
                case 0 -> CommentTestLanguage.Kind.ENTRY;
                case 1 -> CommentTestLanguage.Kind.LIST;
                case 2 -> CommentTestLanguage.Kind.EMPTY;
                default -> throw new AssertionError("unreachable node kind");
            };
            final ArrayList<GreenElement> children = new ArrayList<>();
            if (data.consumeBoolean()) {
                children.add(randomToken(data));
            }
            children.add(nested[0]);
            if (data.consumeBoolean()) {
                children.add(CommentTestLanguage.node(CommentTestLanguage.Kind.EMPTY, List.of()));
            }
            children.add(CommentTestLanguage.node(kind, List.of(randomToken(data))));
            if (data.consumeBoolean()) {
                children.add(randomToken(data));
            }
            nested[0] = CommentTestLanguage.node(kind, children);
        }

        final ArrayList<GreenElement> rootChildren = new ArrayList<>();
        rootChildren.add(guaranteed);
        rootChildren.add(nested[0]);
        final int siblings = data.consumeInt(0, 150);
        for (int index = 0; index < siblings; index++) {
            rootChildren.add(data.consumeBoolean()
                    ? randomToken(data)
                    : CommentTestLanguage.node(CommentTestLanguage.Kind.EMPTY, List.of()));
        }
        rootChildren.add(CommentTestLanguage.token(
                CommentTestLanguage.Kind.EOF, "", randomTrivia(data), randomTrivia(data)));
        return CommentTestLanguage.tree(rootChildren);
    }

    /**
     * Builds a token with random side trivia from the fixed fuzz vocabulary.
     *
     * @param data fuzz input provider
     * @return a new random token
     */
    @NotNull
    private static GreenElement randomToken(@NotNull final FuzzedDataProvider data) {
        final CommentTestLanguage.Kind kind = data.consumeBoolean()
                ? CommentTestLanguage.Kind.IDENT : CommentTestLanguage.Kind.VIRTUAL;
        final String text = kind == CommentTestLanguage.Kind.IDENT ? "a" : "";
        return CommentTestLanguage.token(kind, text, randomTrivia(data), randomTrivia(data));
    }

    /**
     * Builds up to three random trivia pieces.
     *
     * @param data fuzz input provider
     * @return random trivia in source order
     */
    @NotNull
    private static List<GreenTrivia> randomTrivia(@NotNull final FuzzedDataProvider data) {
        final int count = data.consumeInt(0, 3);
        final ArrayList<GreenTrivia> pieces = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            pieces.add(switch (data.consumeInt(0, 4)) {
                case 0 -> CommentTestLanguage.trivia(
                        CommentTestLanguage.kind(CommentTestLanguage.Kind.WHITESPACE), " ");
                case 1 -> CommentTestLanguage.trivia(
                        CommentTestLanguage.kind(CommentTestLanguage.Kind.NEWLINE), "\n");
                case 2 -> CommentTestLanguage.trivia(
                        CommentTestLanguage.kind(CommentTestLanguage.Kind.NEWLINE), "\r\n");
                case 3 -> CommentTestLanguage.trivia(
                        CommentTestLanguage.kind(CommentTestLanguage.Kind.COMMENT), "/*c*/");
                case 4 -> CommentTestLanguage.trivia(
                        CommentTestLanguage.kind(CommentTestLanguage.Kind.COMMENT), "#c");
                default -> throw new AssertionError("unreachable trivia kind");
            });
        }
        return pieces;
    }

    /**
     * Selects one marker or inert text leaf.
     *
     * @param data fuzz input provider
     * @param markers marker documents for the fixed comments
     * @return a bounded leaf document
     */
    @NotNull
    private static Doc randomLeaf(@NotNull final FuzzedDataProvider data, @NotNull final Doc[] markers) {
        final int selected = data.consumeInt(0, markers.length);
        return selected == markers.length ? Docs.text("x") : markers[selected];
    }

    /**
     * Counts one branch assignment with an explicit document stack.
     *
     * @param doc generated document
     * @param indexes identity mapping for fixed-map comments
     * @param mask selected independent if-break branches
     * @return emission counts by comment index
     */
    @NotNull
    private static long[] enumerate(@NotNull final Doc doc,
                                    @NotNull final IdentityHashMap<PlacedComment, Integer> indexes,
                                    final int mask) {
        final long[] counts = new long[indexes.size()];
        final int[] branch = {0};
        final ArrayDeque<Doc> work = new ArrayDeque<>();
        work.push(doc);
        while (!work.isEmpty()) {
            final Doc current = work.pop();
            switch (current) {
                case final Doc.Annotated annotated -> {
                    if (annotated.annotation() instanceof CommentMarker marker) {
                        final Integer index = indexes.get(marker.comment());
                        if (index != null) {
                            counts[index]++;
                        }
                    }
                    work.push(annotated.contents());
                }
                case final Doc.Concat concat -> concat.parts().forEach(work::push);
                case final Doc.Fill fill -> fill.parts().forEach(work::push);
                case final Doc.Group group -> work.push(group.contents());
                case final Doc.Indent indent -> work.push(indent.contents());
                case final Doc.Align align -> work.push(align.contents());
                case final Doc.LineSuffix suffix -> work.push(suffix.contents());
                case final Doc.IfBreak ifBreak -> {
                    final boolean broken = (mask & 1 << branch[0]) != 0;
                    branch[0]++;
                    work.push(broken ? ifBreak.breakContents() : ifBreak.flatContents());
                }
                case final Doc.Text _, final Doc.Line _, final Doc.LineSuffixBoundary _, final Doc.BreakParent _ -> {
                    // Leaves contain no marker.
                }
            }
        }
        return counts;
    }

    /**
     * Builds literal verifier output from exhaustive count ranges.
     *
     * @param minimum minimum counts by fixed comment index
     * @param maximum maximum counts by fixed comment index
     * @return expected problems in comment order
     */
    @NotNull
    private static List<String> expectedProblems(@NotNull final long[] minimum, @NotNull final long[] maximum) {
        final ArrayList<String> expected = new ArrayList<>();
        for (int index = 0; index < minimum.length; index++) {
            if (minimum[index] == 0L) {
                expected.add("AN0901@" + VERIFY_STARTS[index] + ".." + VERIFY_ENDS[index]
                        + " formatter dropped comment `" + VERIFY_TEXTS[index] + "`");
            }
            if (maximum[index] > 1L) {
                expected.add("AN0902@" + VERIFY_STARTS[index] + ".." + VERIFY_ENDS[index]
                        + " formatter emitted comment `" + VERIFY_TEXTS[index] + "` "
                        + maximum[index] + " times");
            }
        }
        return expected;
    }

    /**
     * Summarizes value placement without relying on placement identity.
     *
     * @param comment placed comment
     * @return role, owner kind and both ranges
     */
    @NotNull
    private static String placementSummary(@NotNull final PlacedComment comment) {
        final SyntaxNode owner = comment.owner();
        return comment.range().start() + ".." + comment.range().end() + ":" + comment.placement()
                + ":" + owner.kind().name() + "@" + owner.range().start() + ".." + owner.range().end();
    }
}
