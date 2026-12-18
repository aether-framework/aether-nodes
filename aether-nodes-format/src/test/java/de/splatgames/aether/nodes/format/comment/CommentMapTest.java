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

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.green.GreenElement;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import de.splatgames.aether.nodes.syntax.green.GreenTrivia;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies placement, layout facts, lookup contracts, rule validation and cancellation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CommentMapTest {

    @Test
    @DisplayName("default placements match every literal matrix row")
    void placesMatrixInDocumentOrder() {
        final String[] inputs = {
                "x = [ /*c*/ ]\n",
                "x = a /*c*/ + b\n",
                "x = [\n  # c\n  a,\n]\n",
                "x = 1\n# tail\n",
                "# only\n",
                "a = 1 # c",
                "x = 1\n\n\n# c\r\n\r\ny = 2\n",
                "# head\nx = 1\n",
                "x = [a, /*c*/\n b]\n",
                "x = [a /*c*/, b]\n",
                "x=1 /*a*/ /*b*/\n"
        };
        final List<List<String>> expected = List.of(
                List.of("6..11 DANGLING LIST@4..13"),
                List.of("6..11 TRAILING LITERAL@4..5"),
                List.of("8..11 LEADING LITERAL@14..15"),
                List.of("6..12 TRAILING ENTRY@0..5"),
                List.of("0..6 DANGLING FILE@7..7"),
                List.of("6..9 TRAILING ENTRY@0..5"),
                List.of("8..11 LEADING ENTRY@15..20"),
                List.of("0..6 LEADING ENTRY@7..12"),
                List.of("8..13 TRAILING LITERAL@5..6"),
                List.of("7..12 TRAILING LITERAL@5..6"),
                List.of("4..9 TRAILING ENTRY@0..3", "10..15 TRAILING ENTRY@0..3"));

        for (int caseIndex = 0; caseIndex < inputs.length; caseIndex++) {
            final SyntaxNode root = CommentTestLanguage.parse(inputs[caseIndex]).root();
            final CommentMap map = CommentMap.build(root, CommentTestLanguage.comments(), CommentRule.defaults());
            assertThat(map.all().stream().map(CommentMapTest::placement).toList())
                    .as("case %s", caseIndex)
                    .isEqualTo(expected.get(caseIndex));
            for (final PlacedComment comment : map.all()) {
                final List<PlacedComment> owned = switch (comment.placement()) {
                    case LEADING -> map.leading(comment.owner());
                    case TRAILING -> map.trailing(comment.owner());
                    case DANGLING -> map.dangling(comment.owner());
                };
                assertThat(owned).contains(comment);
            }
        }
    }

    @Test
    @DisplayName("CRLF, file boundaries and adjacent comments produce literal layout facts")
    void computesLayoutFacts() {
        final CommentMap crlf = map("x = 1\n\n\n# c\r\n\r\ny = 2\n");
        final CommentMap fileStart = map("\n\n# c\nx = 1\n");
        final CommentMap fileEnd = map("a = 1 # c");
        final CommentMap adjacent = map("x=1 /*a*/ /*b*/\n");

        assertAll(
                () -> assertThat(layout(crlf.all().getFirst())).isEqualTo("true,true,2,1"),
                () -> assertThat(layout(fileStart.all().getFirst())).isEqualTo("true,true,2,0"),
                () -> assertThat(layout(fileEnd.all().getFirst())).isEqualTo("false,true,0,0"),
                () -> assertThat(layout(adjacent.all().get(0))).isEqualTo("false,false,0,0"),
                () -> assertThat(layout(adjacent.all().get(1))).isEqualTo("false,true,0,0"));
    }

    @Test
    @DisplayName("form feed, non-breaking space and U+2028 do not act as layout whitespace")
    void usesNarrowWhitespaceVocabulary() {
        final CommentMap formFeed = map("a = 1\f# c\n");
        final CommentMap noBreak = map("a = 1 # c\n");
        final CommentMap lineSeparator = map("a = 1 # c\n");
        final CommentMap formFeedBefore = map("a = 1\n\f# c\n");
        final CommentMap noBreakBefore = map("a = 1\n # c\n");
        final CommentMap formFeedAfter = map("a = 1 /*c*/\f\nb = 2\n");
        final CommentMap noBreakAfter = map("a = 1 /*c*/ \nb = 2\n");
        final CommentMap formFeedBeforeBlankLines = map("a = 1\n\n\f/*c*/\n\nb = 2\n");
        final CommentMap noBreakBeforeBlankLines = map("a = 1\n\n /*c*/\n\nb = 2\n");
        final CommentMap formFeedAfterBlankLines = map("a = 1 /*c*/\f\n\nb = 2\n");
        final CommentMap noBreakAfterBlankLines = map("a = 1 /*c*/ \n\nb = 2\n");

        assertAll(
                () -> assertThat(formFeed.all().getFirst().lineBreakBefore()).isFalse(),
                () -> assertThat(noBreak.all().getFirst().lineBreakBefore()).isFalse(),
                () -> assertThat(lineSeparator.all().getFirst().lineBreakBefore()).isFalse(),
                () -> assertThat(formFeedBefore.all().getFirst().lineBreakBefore()).isFalse(),
                () -> assertThat(noBreakBefore.all().getFirst().lineBreakBefore()).isFalse(),
                () -> assertThat(formFeedAfter.all().getFirst().lineBreakAfter()).isFalse(),
                () -> assertThat(noBreakAfter.all().getFirst().lineBreakAfter()).isFalse(),
                () -> assertThat(formFeedBeforeBlankLines.all().getFirst().blankLinesBefore()).isZero(),
                () -> assertThat(noBreakBeforeBlankLines.all().getFirst().blankLinesBefore()).isZero(),
                () -> assertThat(formFeedAfterBlankLines.all().getFirst().blankLinesAfter()).isZero(),
                () -> assertThat(noBreakAfterBlankLines.all().getFirst().blankLinesAfter()).isZero());
    }

    @Test
    @DisplayName("queries use red value equality and reject only a foreign tree")
    void queriesByRedValue() {
        final SyntaxTree tree = CommentTestLanguage.parse("x = a /*c*/ + b\n");
        final CommentMap map = CommentMap.build(tree.root(), CommentTestLanguage.comments(), CommentRule.defaults());
        final SyntaxNode firstBinary = find(tree.root(), CommentTestLanguage.Kind.BINARY);
        final SyntaxNode firstLiteral = (SyntaxNode) firstBinary.element(0);
        final SyntaxNode independentlyNavigated = (SyntaxNode) find(
                tree.root(), CommentTestLanguage.Kind.BINARY).element(0);
        final SyntaxNode otherTree = CommentTestLanguage.parse("x = a /*c*/ + b\n").root();

        assertAll(
                () -> assertThat(firstLiteral).isNotSameAs(independentlyNavigated).isEqualTo(independentlyNavigated),
                () -> assertThat(map.trailing(independentlyNavigated)).containsExactly(map.all().getFirst()),
                () -> assertThat(map.leading(tree.root())).isEmpty(),
                () -> assertThatThrownBy(() -> map.all().clear())
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> map.trailing(firstLiteral).clear())
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> map.leading(otherTree)).withMessage("node belongs to another syntax tree"),
                () -> assertThat(map.root()).isEqualTo(tree.root()),
                () -> assertThat(map).hasToString("CommentMap[comments=1, root=" + tree.root() + "]"));
    }

    @Test
    @DisplayName("rules may select arbitrary whole-tree owners and null accepts the default")
    void appliesRuleOverrides() {
        final SyntaxNode root = CommentTestLanguage.parse("x = [ /*c*/ ]\n").root();
        final SyntaxNode entry = find(root, CommentTestLanguage.Kind.ENTRY);
        final CommentMap accepted = CommentMap.build(root, CommentTestLanguage.comments(),
                context -> CommentDecision.leading(entry));
        final CommentMap defaulted = CommentMap.build(root, CommentTestLanguage.comments(), context -> null);

        assertAll(
                () -> assertThat(accepted.leading(entry)).containsExactly(accepted.all().getFirst()),
                () -> assertThat(accepted.all().getFirst().placement()).isSameAs(CommentPlacement.LEADING),
                () -> assertThat(defaulted.all().getFirst().placement()).isSameAs(CommentPlacement.DANGLING));
    }

    @Test
    @DisplayName("rules choosing foreign or outside-subtree owners are rejected without class names")
    void rejectsInvalidRuleOwners() {
        final SyntaxNode root = CommentTestLanguage.parse("x = [ /*c*/ ]\n").root();
        final SyntaxNode list = find(root, CommentTestLanguage.Kind.LIST);
        final SyntaxNode foreign = CommentTestLanguage.parse("x = [ /*c*/ ]\n").root();

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CommentMap.build(root, CommentTestLanguage.comments(),
                                context -> CommentDecision.leading(foreign)))
                        .withMessageContaining("comment rule placed COMMENT@6..11")
                        .withMessageContaining("another syntax tree"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CommentMap.build(list, CommentTestLanguage.comments(),
                                context -> CommentDecision.leading(root)))
                        .withMessageContaining("outside the map's root")
                        .withMessageNotContaining("$$Lambda"));
    }

    @Test
    @DisplayName("rule exceptions propagate as the same instance")
    void propagatesRuleException() {
        final SyntaxNode root = CommentTestLanguage.parse("x = [ /*c*/ ]\n").root();
        final IllegalStateException failure = new IllegalStateException("rule failed");

        assertThatThrownBy(() -> CommentMap.build(root, CommentTestLanguage.comments(), context -> {
            throw failure;
        })).isSameAs(failure);
    }

    @Test
    @DisplayName("a subtree includes boundary trivia and keeps placement inside the subtree")
    void buildsSubtreeMap() {
        final String text = "x = [\n  # c\n  a,\n] # after\n";
        final SyntaxNode root = CommentTestLanguage.parse(text).root();
        final SyntaxNode list = find(root, CommentTestLanguage.Kind.LIST);
        final CommentMap subtree = CommentMap.build(list, CommentTestLanguage.comments(), CommentRule.defaults());
        final CommentMap whole = CommentMap.build(root, CommentTestLanguage.comments(), CommentRule.defaults());

        assertAll(
                () -> assertThat(subtree.all().stream().map(CommentMapTest::placement).toList()).containsExactly(
                        "8..11 LEADING LITERAL@14..15",
                        "19..26 TRAILING LITERAL@14..15"),
                () -> assertThat(whole.all().stream().map(CommentMapTest::placement).toList()).containsExactly(
                        "8..11 LEADING LITERAL@14..15",
                        "19..26 TRAILING ENTRY@0..18"),
                () -> assertThat(subtree.trailing(root)).isEmpty());
    }

    @Test
    @DisplayName("foreign registries are rejected while non-trivia selected kinds never match")
    void validatesKindRegistryAndRole() {
        final SyntaxNode root = CommentTestLanguage.parse("a = 1 # c\n").root();
        final EnumKinds<CommentTestLanguage.Kind> foreign = EnumKinds.of(CommentTestLanguage.Kind.class);
        final KindSet foreignComments = KindSet.of(foreign.kind(CommentTestLanguage.Kind.COMMENT));
        final KindSet nonTrivia = KindSet.of(
                CommentTestLanguage.kind(CommentTestLanguage.Kind.IDENT),
                CommentTestLanguage.kind(CommentTestLanguage.Kind.FILE));

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CommentMap.build(root, foreignComments, CommentRule.defaults()))
                        .withMessage("commentKinds belongs to another kind registry than the tree"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CommentMap.build(
                                root, foreignComments, CommentRule.defaults(), () -> true))
                        .withMessage("commentKinds belongs to another kind registry than the tree"),
                () -> assertThat(CommentMap.build(root, nonTrivia, CommentRule.defaults()).all()).isEmpty());
    }

    @Test
    @DisplayName("build polls all proportional steps and a pre-cancelled token runs no rule")
    void pollsCancellationByProportionalSteps() {
        final SyntaxNode large = CommentTestLanguage.parse("a = " + "1 + ".repeat(2_000) + "1\n").root();
        final SyntaxNode longLayout = CommentTestLanguage.parse(
                "a = 1\n" + " ".repeat(5_000) + "# c\n").root();
        final AtomicInteger polls = new AtomicInteger();
        final AtomicInteger layoutPolls = new AtomicInteger();
        final AtomicInteger calls = new AtomicInteger();

        assertAll(
                () -> assertThatThrownBy(() -> CommentMap.build(
                                large, CommentTestLanguage.comments(), CommentRule.defaults(),
                                () -> polls.incrementAndGet() >= 2))
                        .isInstanceOf(CancelledException.class),
                () -> assertThat(polls).hasValue(2),
                () -> assertThatThrownBy(() -> CommentMap.build(
                                longLayout, CommentTestLanguage.comments(), CommentRule.defaults(),
                                () -> layoutPolls.incrementAndGet() >= 2))
                        .isInstanceOf(CancelledException.class),
                () -> assertThat(layoutPolls).hasValue(2),
                () -> assertThatThrownBy(() -> CommentMap.build(
                                map("# c\n").root(), CommentTestLanguage.comments(), context -> {
                                    calls.incrementAndGet();
                                    return null;
                                }, () -> true))
                        .isInstanceOf(CancelledException.class),
                () -> assertThat(calls).hasValue(0));
    }

    @Test
    @DisplayName("cancellation requested by a deep callback is observed while frames close")
    void pollsCancellationWhileClosingFrames() {
        final GreenTrivia comment = CommentTestLanguage.trivia(
                CommentTestLanguage.kind(CommentTestLanguage.Kind.COMMENT), "/*c*/");
        final GreenNode[] current = {CommentTestLanguage.node(CommentTestLanguage.Kind.LITERAL, List.of(
                CommentTestLanguage.token(CommentTestLanguage.Kind.IDENT, "a", List.of(comment), List.of())))};
        for (int depth = 0; depth < 5_000; depth++) {
            current[0] = CommentTestLanguage.node(CommentTestLanguage.Kind.BINARY, List.of(current[0]));
        }
        final SyntaxTree tree = CommentTestLanguage.tree(List.of(
                current[0], CommentTestLanguage.token(CommentTestLanguage.Kind.EOF, "", List.of(), List.of())));
        final AtomicBoolean cancelled = new AtomicBoolean();
        final AtomicInteger calls = new AtomicInteger();

        assertAll(
                () -> assertThatThrownBy(() -> CommentMap.build(
                                tree.root(), CommentTestLanguage.comments(), context -> {
                                    calls.incrementAndGet();
                                    cancelled.set(true);
                                    return null;
                                }, cancelled::get))
                        .isInstanceOf(CancelledException.class),
                () -> assertThat(calls).hasValue(1));
    }

    @Test
    @DisplayName("token-less nodes and zero-width tokens match the literal range-descent oracle")
    void matchesNaiveReferenceForUnusualChildren() {
        final GreenTrivia space = CommentTestLanguage.trivia(
                CommentTestLanguage.kind(CommentTestLanguage.Kind.WHITESPACE), " ");
        final GreenTrivia trailing = CommentTestLanguage.trivia(
                CommentTestLanguage.kind(CommentTestLanguage.Kind.COMMENT), "/*t*/");
        final GreenTrivia leading = CommentTestLanguage.trivia(
                CommentTestLanguage.kind(CommentTestLanguage.Kind.COMMENT), "/*l*/");
        final GreenNode literalA = CommentTestLanguage.node(CommentTestLanguage.Kind.LITERAL, List.of(
                CommentTestLanguage.token(CommentTestLanguage.Kind.IDENT, "a", List.of(), List.of(space, trailing))));
        final GreenNode emptyList = CommentTestLanguage.node(CommentTestLanguage.Kind.LIST, List.of());
        final SyntaxTree tokenless = CommentTestLanguage.tree(List.of(
                literalA,
                emptyList,
                CommentTestLanguage.token(
                        CommentTestLanguage.Kind.IDENT, "b", List.of(leading, space), List.of()),
                CommentTestLanguage.token(CommentTestLanguage.Kind.EOF, "", List.of(), List.of())));

        final GreenTrivia virtualGap = CommentTestLanguage.trivia(
                CommentTestLanguage.kind(CommentTestLanguage.Kind.COMMENT), "/*v*/");
        final SyntaxTree zeroWidth = CommentTestLanguage.tree(List.of(
                CommentTestLanguage.node(CommentTestLanguage.Kind.LITERAL, List.of(
                        CommentTestLanguage.token(
                                CommentTestLanguage.Kind.IDENT, "a", List.of(), List.of(virtualGap)))),
                CommentTestLanguage.token(CommentTestLanguage.Kind.VIRTUAL, "", List.of(), List.of()),
                CommentTestLanguage.node(CommentTestLanguage.Kind.LITERAL, List.of(
                        CommentTestLanguage.token(
                                CommentTestLanguage.Kind.IDENT, "b", List.of(), List.of()))),
                CommentTestLanguage.token(CommentTestLanguage.Kind.EOF, "", List.of(), List.of())));

        assertAll(
                () -> assertMatchesNaive(tokenless),
                () -> assertMatchesNaive(zeroWidth),
                () -> assertThat(map(tokenless).all().stream().map(CommentMapTest::placement).toList())
                        .containsExactly(
                                "2..7 TRAILING LITERAL@0..1",
                                "7..12 TRAILING LIST@7..7"));
    }

    @Test
    @DisplayName("foreign-registry trivia is ignored without asking the kind set")
    void ignoresForeignTriviaKinds() {
        final EnumKinds<CommentTestLanguage.Kind> foreign = EnumKinds.of(CommentTestLanguage.Kind.class);
        final GreenTrivia foreignComment = CommentTestLanguage.trivia(
                foreign.kind(CommentTestLanguage.Kind.COMMENT), "/*foreign*/");
        final SyntaxTree tree = CommentTestLanguage.tree(List.of(
                CommentTestLanguage.token(
                        CommentTestLanguage.Kind.IDENT, "a", List.of(foreignComment), List.of()),
                CommentTestLanguage.token(CommentTestLanguage.Kind.EOF, "", List.of(), List.of())));

        assertThat(map(tree).all()).isEmpty();
    }

    @Test
    @DisplayName("a retained line terminator joins following trivia for blank-line counting")
    void countsRetainedLineTerminators() {
        final GreenTrivia comment = CommentTestLanguage.trivia(
                CommentTestLanguage.kind(CommentTestLanguage.Kind.COMMENT), "# c\n");
        final GreenTrivia newline = CommentTestLanguage.trivia(
                CommentTestLanguage.kind(CommentTestLanguage.Kind.NEWLINE), "\n");
        final SyntaxTree lf = CommentTestLanguage.tree(List.of(
                CommentTestLanguage.token(
                        CommentTestLanguage.Kind.IDENT, "a", List.of(comment, newline), List.of()),
                CommentTestLanguage.token(CommentTestLanguage.Kind.EOF, "", List.of(), List.of())));
        final GreenTrivia carriageComment = CommentTestLanguage.trivia(
                CommentTestLanguage.kind(CommentTestLanguage.Kind.COMMENT), "# c\r");
        final SyntaxTree crlf = CommentTestLanguage.tree(List.of(
                CommentTestLanguage.token(
                        CommentTestLanguage.Kind.IDENT, "a", List.of(carriageComment, newline), List.of()),
                CommentTestLanguage.token(CommentTestLanguage.Kind.EOF, "", List.of(), List.of())));

        assertAll(
                () -> assertThat(layout(map(lf).all().getFirst())).isEqualTo("true,true,0,1"),
                () -> assertThat(layout(map(crlf).all().getFirst())).isEqualTo("true,true,0,0"));
    }

    @Test
    @DisplayName("many comments in one trivia list place linearly within two seconds")
    void manyCommentsInOneTriviaListRemainLinear() throws InterruptedException {
        final GreenTrivia comment = CommentTestLanguage.trivia(
                CommentTestLanguage.kind(CommentTestLanguage.Kind.COMMENT), "/*c*/");
        final GreenTrivia newline = CommentTestLanguage.trivia(
                CommentTestLanguage.kind(CommentTestLanguage.Kind.NEWLINE), "\n");
        final ArrayList<GreenTrivia> leading = new ArrayList<>(80_000);
        for (int index = 0; index < 40_000; index++) {
            leading.add(comment);
            leading.add(newline);
        }
        final SyntaxTree tree = CommentTestLanguage.tree(List.of(
                CommentTestLanguage.token(CommentTestLanguage.Kind.IDENT, "a", leading, List.of()),
                CommentTestLanguage.token(CommentTestLanguage.Kind.EOF, "", List.of(), List.of())));
        final AtomicReference<CommentMap> result = new AtomicReference<>();

        runOnSmallStack(2_000, () -> result.set(map(tree)));
        assertThat(result.get().all()).hasSize(40_000);
    }

    @Test
    @DisplayName("one hundred thousand direct tokens place linearly within two seconds")
    void wideNodeRemainsLinear() throws InterruptedException {
        final GreenTrivia comment = CommentTestLanguage.trivia(
                CommentTestLanguage.kind(CommentTestLanguage.Kind.COMMENT), "/*c*/");
        final ArrayList<GreenElement> children = new ArrayList<>(100_001);
        for (int index = 0; index < 100_000; index++) {
            children.add(CommentTestLanguage.token(
                    CommentTestLanguage.Kind.IDENT, "a", List.of(), List.of(comment)));
        }
        children.add(CommentTestLanguage.token(CommentTestLanguage.Kind.EOF, "", List.of(), List.of()));
        final SyntaxTree tree = CommentTestLanguage.tree(children);
        final AtomicReference<CommentMap> result = new AtomicReference<>();

        runOnSmallStack(2_000, () -> result.set(map(tree)));
        assertAll(
                () -> assertThat(result.get().all()).hasSize(100_000),
                () -> assertThat(result.get().all()).allMatch(
                        placed -> placed.placement() == CommentPlacement.DANGLING
                                && placed.owner().equals(tree.root())));
    }

    @Test
    @DisplayName("one hundred thousand left-deep gaps place iteratively on a small stack")
    void deepTreeRemainsLinearAndIterative() throws InterruptedException {
        final GreenTrivia comment = CommentTestLanguage.trivia(
                CommentTestLanguage.kind(CommentTestLanguage.Kind.COMMENT), "/*c*/");
        final GreenNode[] current = {CommentTestLanguage.node(CommentTestLanguage.Kind.LITERAL, List.of(
                CommentTestLanguage.token(CommentTestLanguage.Kind.IDENT, "a", List.of(), List.of())))};
        for (int depth = 0; depth < 100_000; depth++) {
            current[0] = CommentTestLanguage.node(CommentTestLanguage.Kind.BINARY, List.of(
                    current[0],
                    CommentTestLanguage.token(
                            CommentTestLanguage.Kind.IDENT, "a", List.of(comment), List.of())));
        }
        final SyntaxTree tree = CommentTestLanguage.tree(List.of(
                current[0], CommentTestLanguage.token(CommentTestLanguage.Kind.EOF, "", List.of(), List.of())));
        final AtomicReference<CommentMap> result = new AtomicReference<>();

        runOnSmallStack(5_000, () -> result.set(map(tree)));
        final CommentMap placed = result.get();
        assertAll(
                () -> assertThat(placed.all()).hasSize(100_000),
                () -> assertThat(node(placed.all().get(0).owner())).isEqualTo("LITERAL@0..1"),
                () -> assertThat(node(placed.all().get(50_000).owner())).isEqualTo("BINARY@0..300001"),
                () -> assertThat(node(placed.all().get(99_999).owner())).isEqualTo("BINARY@0..599995"));
    }

    @Test
    @DisplayName("short build form matches the explicit NONE form")
    void shortFormUsesNoCancellation() {
        final SyntaxNode root = CommentTestLanguage.parse("x=1 /*a*/ /*b*/\n").root();
        final CommentMap shortForm = CommentMap.build(root, CommentTestLanguage.comments(), CommentRule.defaults());
        final CommentMap explicit = CommentMap.build(
                root, CommentTestLanguage.comments(), CommentRule.defaults(),
                de.splatgames.aether.nodes.control.Cancellation.NONE);

        assertThat(shortForm.all().stream().map(CommentMapTest::placement).toList())
                .isEqualTo(explicit.all().stream().map(CommentMapTest::placement).toList());
    }

    @Test
    @DisplayName("all public reference arguments reject null before work")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullArguments() {
        final SyntaxNode root = CommentTestLanguage.parse("a = 1 # c\n").root();
        final CommentMap map = CommentMap.build(root, CommentTestLanguage.comments(), CommentRule.defaults());

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CommentMap.build(
                                null, CommentTestLanguage.comments(), CommentRule.defaults()))
                        .withMessage("root"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CommentMap.build(root, null, CommentRule.defaults()))
                        .withMessage("commentKinds"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CommentMap.build(root, CommentTestLanguage.comments(), null))
                        .withMessage("rule"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CommentMap.build(
                                null, CommentTestLanguage.comments(), CommentRule.defaults(),
                                de.splatgames.aether.nodes.control.Cancellation.NONE))
                        .withMessage("root"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CommentMap.build(
                                root, null, CommentRule.defaults(),
                                de.splatgames.aether.nodes.control.Cancellation.NONE))
                        .withMessage("commentKinds"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CommentMap.build(
                                root, CommentTestLanguage.comments(), null,
                                de.splatgames.aether.nodes.control.Cancellation.NONE))
                        .withMessage("rule"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CommentMap.build(
                                root, CommentTestLanguage.comments(), CommentRule.defaults(), null))
                        .withMessage("cancellation"),
                () -> assertThatNullPointerException().isThrownBy(() -> map.leading(null)).withMessage("node"),
                () -> assertThatNullPointerException().isThrownBy(() -> map.trailing(null)).withMessage("node"),
                () -> assertThatNullPointerException().isThrownBy(() -> map.dangling(null)).withMessage("node"));
    }

    /**
     * Asserts that the optimized walk exposes the literal range-descent contexts.
     *
     * @param tree the small hand-built fixture
     */
    private static void assertMatchesNaive(@NotNull final SyntaxTree tree) {
        final List<NaivePlacement.Observation> expected =
                NaivePlacement.observe(tree.root(), CommentTestLanguage.comments());
        final ArrayList<CommentContext> actual = new ArrayList<>();
        CommentMap.build(tree.root(), CommentTestLanguage.comments(), context -> {
            actual.add(context);
            return null;
        });
        assertThat(actual).hasSameSizeAs(expected);
        for (int index = 0; index < expected.size(); index++) {
            final int observationIndex = index;
            final NaivePlacement.Observation observation = expected.get(index);
            final CommentContext context = actual.get(index);
            assertAll(
                    () -> assertThat(context.comment()).as("comment %s", observationIndex)
                            .isEqualTo(observation.trivia()),
                    () -> assertThat(context.enclosing()).as("enclosing %s", observationIndex)
                            .isEqualTo(observation.enclosing()),
                    () -> assertThat(context.preceding()).as("preceding %s", observationIndex)
                            .isEqualTo(observation.preceding()),
                    () -> assertThat(context.following()).as("following %s", observationIndex)
                            .isEqualTo(observation.following()),
                    () -> assertThat(context.defaultDecision()).as("decision %s", observationIndex)
                            .isEqualTo(observation.decision()));
        }
    }

    /**
     * Runs one operation on a 256 KiB-stack thread with a bounded join.
     *
     * @param timeoutMillis maximum join time
     * @param operation work to execute
     * @throws InterruptedException if the test thread is interrupted while joining
     * @throws AssertionError if the worker fails or exceeds the bound
     */
    private static void runOnSmallStack(final long timeoutMillis, @NotNull final Runnable operation)
            throws InterruptedException {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = Thread.ofPlatform().daemon(true).stackSize(256 * 1_024L).unstarted(() -> {
            try {
                operation.run();
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        });
        thread.start();
        thread.join(timeoutMillis);
        assertThat(thread.isAlive()).as("bounded small-stack operation completed").isFalse();
        if (failure.get() != null) {
            throw new AssertionError("small-stack operation failed", failure.get());
        }
    }

    /**
     * Builds a default map for one hand-built tree.
     *
     * @param tree positioned fixture tree
     * @return the immutable comment map
     */
    @NotNull
    private static CommentMap map(@NotNull final SyntaxTree tree) {
        return CommentMap.build(tree.root(), CommentTestLanguage.comments(), CommentRule.defaults());
    }

    /**
     * Builds a default map for one source fixture.
     *
     * @param text exact source text
     * @return the immutable comment map
     */
    @NotNull
    private static CommentMap map(@NotNull final String text) {
        return map(CommentTestLanguage.parse(text));
    }

    /**
     * Renders one placement as comment range, role and owner kind-range.
     *
     * @param comment the placement to summarize
     * @return a stable literal-friendly summary
     */
    @NotNull
    private static String placement(@NotNull final PlacedComment comment) {
        return comment.range().start() + ".." + comment.range().end() + " " + comment.placement() + " "
                + node(comment.owner());
    }

    /**
     * Renders the four layout facts in declaration order.
     *
     * @param comment the placement to summarize
     * @return a comma-separated layout summary
     */
    @NotNull
    private static String layout(@NotNull final PlacedComment comment) {
        return comment.lineBreakBefore() + "," + comment.lineBreakAfter() + ","
                + comment.blankLinesBefore() + "," + comment.blankLinesAfter();
    }

    /**
     * Finds the first node with one declared kind using an iterative preorder walk.
     *
     * @param root the search root
     * @param kind the requested kind declaration
     * @return the first matching node
     * @throws AssertionError if no matching node exists
     */
    @NotNull
    private static SyntaxNode find(@NotNull final SyntaxNode root, @NotNull final CommentTestLanguage.Kind kind) {
        final ArrayDeque<SyntaxNode> work = new ArrayDeque<>();
        work.push(root);
        while (!work.isEmpty()) {
            final SyntaxNode node = work.pop();
            if (node.kind().equals(CommentTestLanguage.kind(kind))) {
                return node;
            }
            final ArrayList<SyntaxNode> children = new ArrayList<>();
            for (int index = 0; index < node.elementCount(); index++) {
                final SyntaxElement element = node.element(index);
                if (element instanceof SyntaxNode child) {
                    children.add(child);
                }
            }
            for (int index = children.size() - 1; index >= 0; index--) {
                work.push(children.get(index));
            }
        }
        throw new AssertionError("missing node kind " + kind);
    }

    /**
     * Renders one node as kind and semantic range.
     *
     * @param node the positioned node
     * @return a stable compact descriptor
     */
    @NotNull
    private static String node(@NotNull final SyntaxNode node) {
        return node.kind().name() + "@" + node.range().start() + ".." + node.range().end();
    }
}
