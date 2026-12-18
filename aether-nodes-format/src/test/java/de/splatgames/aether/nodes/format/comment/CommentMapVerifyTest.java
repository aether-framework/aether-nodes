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
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.format.Doc;
import de.splatgames.aether.nodes.format.Docs;
import de.splatgames.aether.nodes.format.GroupId;
import de.splatgames.aether.nodes.format.internal.CommentMarker;
import de.splatgames.aether.nodes.syntax.SyntaxProblem;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies exactly-once marker counts across all document forms and branch choices.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CommentMapVerifyTest {

    @Test
    @DisplayName("an empty document reports every comment dropped in document order")
    void reportsDroppedCommentsInOrder() {
        final CommentMap map = map("x=1 /*a*/ /*b*/\n");

        final List<SyntaxProblem> problems = map.verifyEmitted(Docs.empty());
        assertThat(problems.stream().map(SyntaxProblem::toString).toList())
                .containsExactly(
                        "AN0901@4..9 formatter dropped comment `/*a*/`",
                        "AN0901@10..15 formatter dropped comment `/*b*/`");
        assertAll(
                () -> assertThatThrownBy(problems::clear).isInstanceOf(UnsupportedOperationException.class),
                () -> assertThat(map("a = 1\n").verifyEmitted(Docs.empty())).isEmpty());
    }

    @Test
    @DisplayName("one marker passes and repeated occurrences report the maximum count")
    void countsDirectOccurrences() {
        final CommentMap map = map("x = [ /*c*/ ]\n");
        final Doc marker = marker(map.all().getFirst());

        assertAll(
                () -> assertThat(map.verifyEmitted(marker)).isEmpty(),
                () -> assertThat(problems(map.verifyEmitted(Docs.concat(marker, marker))))
                        .containsExactly("AN0902@6..11 formatter emitted comment `/*c*/` 2 times"),
                () -> {
                    final Doc shared = marker;
                    assertThat(problems(map.verifyEmitted(new Doc.Concat(List.of(shared, shared)))))
                            .containsExactly("AN0902@6..11 formatter emitted comment `/*c*/` 2 times");
                });
    }

    @Test
    @DisplayName("if-break ranges require exactly one emission in both branches")
    void combinesIfBreakBranchesByMinimumAndMaximum() {
        final CommentMap map = map("x = [ /*c*/ ]\n");
        final Doc marker = marker(map.all().getFirst());

        assertAll(
                () -> assertThat(map.verifyEmitted(Docs.ifBreak(marker, marker))).isEmpty(),
                () -> assertThat(problems(map.verifyEmitted(Docs.ifBreak(marker, Docs.empty()))))
                        .containsExactly("AN0901@6..11 formatter dropped comment `/*c*/`"),
                () -> assertThat(problems(map.verifyEmitted(
                                Docs.ifBreak(Docs.concat(marker, marker), marker))))
                        .containsExactly("AN0902@6..11 formatter emitted comment `/*c*/` 2 times"));
    }

    @Test
    @DisplayName("correlated if-breaks are conservatively treated as independent")
    void treatsCorrelatedBranchesIndependently() {
        final CommentMap map = map("x = [ /*c*/ ]\n");
        final Doc marker = marker(map.all().getFirst());
        final GroupId group = GroupId.create("comment");
        final Doc correlated = Docs.concat(
                Docs.ifBreak(marker, Docs.empty(), group),
                Docs.ifBreak(Docs.empty(), marker, group));

        assertThat(problems(map.verifyEmitted(correlated))).containsExactly(
                "AN0901@6..11 formatter dropped comment `/*c*/`",
                "AN0902@6..11 formatter emitted comment `/*c*/` 2 times");
    }

    @Test
    @DisplayName("group, indent, align, line suffix and fill pass counts through")
    void scansEveryContainerForm() {
        final CommentMap map = map("x = [ /*c*/ ]\n");
        final Doc marker = marker(map.all().getFirst());
        final Doc doc = new Doc.Group(
                new Doc.Indent(new Doc.Align(2, Docs.lineSuffix(Docs.fill(List.of(
                        marker, Docs.line(), Docs.text("x")))))), false, null);

        assertThat(map.verifyEmitted(doc)).isEmpty();
    }

    @Test
    @DisplayName("nested markers count each represented comment")
    void countsNestedMarkers() {
        final CommentMap map = map("x=1 /*a*/ /*b*/\n");
        final PlacedComment first = map.all().get(0);
        final PlacedComment second = map.all().get(1);
        final Doc nested = Docs.annotated(new CommentMarker(first),
                Docs.annotated(new CommentMarker(second), Docs.text("comments")));

        assertThat(map.verifyEmitted(nested)).isEmpty();
    }

    @Test
    @DisplayName("a marker from another map is ignored while its contents remain scanned")
    void ignoresForeignMarkers() {
        final CommentMap map = map("x = [ /*c*/ ]\n");
        final CommentMap other = CommentMap.build(
                map.root(), CommentTestLanguage.comments(), CommentRule.defaults());
        final Doc foreign = Docs.annotated(
                new CommentMarker(other.all().getFirst()), Docs.text("/*c*/"));

        assertThat(problems(map.verifyEmitted(foreign)))
                .containsExactly("AN0901@6..11 formatter dropped comment `/*c*/`");
    }

    @Test
    @DisplayName("shared if-break branches verify without expanding their occurrence tree")
    void sharedIfBreakBranchesRemainLinear() throws InterruptedException {
        final CommentMap map = map("x = [ /*c*/ ]\n");
        final Doc marker = marker(map.all().getFirst());
        final Doc[] shared = {marker};
        for (int depth = 0; depth < 24; depth++) {
            shared[0] = Docs.ifBreak(Docs.concat(shared[0], Docs.text(",")), shared[0]);
        }
        final Doc document = shared[0];

        runOnSmallStack(() -> assertThat(map.verifyEmitted(document)).isEmpty());
    }

    @Test
    @DisplayName("deep ordinary containers do not repeatedly merge their complete marker summaries")
    void deepOrdinaryContainersRemainLinear() {
        final CommentMap map = map("a=1 /*c*/\n".repeat(1_024));
        final AtomicInteger polls = new AtomicInteger();
        final Doc[] document = {Docs.empty()};
        for (final PlacedComment comment : map.all()) {
            document[0] = Docs.concat(marker(comment), document[0]);
        }

        assertThat(map.verifyEmitted(document[0], () -> polls.incrementAndGet() >= 7)).isEmpty();
    }

    @Test
    @DisplayName("deep groups and shared if-break nesting verify on a small stack")
    void deepDocumentsAreIterative() throws InterruptedException {
        final CommentMap map = map("x = [ /*c*/ ]\n");
        final Doc marker = marker(map.all().getFirst());
        final Doc[] groups = {marker};
        final Doc[] branches = {marker};
        for (int depth = 0; depth < 100_000; depth++) {
            groups[0] = new Doc.Group(groups[0], false, null);
            branches[0] = new Doc.IfBreak(branches[0], branches[0], null);
        }
        final Doc deepGroups = groups[0];
        final Doc deepBranches = branches[0];

        runOnSmallStack(() -> assertThat(map.verifyEmitted(deepGroups)).isEmpty());
        runOnSmallStack(() -> assertThat(map.verifyEmitted(deepBranches)).isEmpty());
    }

    @Test
    @DisplayName("verification polls all proportional steps and short form uses NONE")
    void pollsCancellationAndDelegatesShortForm() {
        final CommentMap map = map("x = [ /*c*/ ]\n");
        final CommentMap manyComments = map("a=1 /*c*/\n".repeat(2_000));
        final ArrayList<Doc> parts = new ArrayList<>();
        for (int index = 0; index < 5_000; index++) {
            parts.add(Docs.text("x"));
        }
        final Doc large = Docs.concat(parts);
        final AtomicInteger polls = new AtomicInteger();
        final AtomicInteger resultPolls = new AtomicInteger();
        final Doc marker = marker(map.all().getFirst());

        assertAll(
                () -> assertThatThrownBy(() -> map.verifyEmitted(
                                large, () -> polls.incrementAndGet() >= 2))
                        .isInstanceOf(CancelledException.class),
                () -> assertThat(polls).hasValue(2),
                () -> assertThatThrownBy(() -> manyComments.verifyEmitted(
                                Docs.empty(), () -> resultPolls.incrementAndGet() >= 2))
                        .isInstanceOf(CancelledException.class),
                () -> assertThat(resultPolls).hasValue(2),
                () -> assertThat(map.verifyEmitted(marker))
                        .isEqualTo(map.verifyEmitted(marker, Cancellation.NONE)));
    }

    @Test
    @DisplayName("verification rejects null arguments before scanning")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullArguments() {
        final CommentMap map = map("x = [ /*c*/ ]\n");

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> map.verifyEmitted(null)).withMessage("doc"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> map.verifyEmitted(null, Cancellation.NONE)).withMessage("doc"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> map.verifyEmitted(Docs.empty(), null)).withMessage("cancellation"));
    }

    /**
     * Builds a default map for one source fixture.
     *
     * @param text exact source text
     * @return the immutable comment map
     */
    @NotNull
    private static CommentMap map(@NotNull final String text) {
        return CommentMap.build(
                CommentTestLanguage.parse(text).root(), CommentTestLanguage.comments(), CommentRule.defaults());
    }

    /**
     * Wraps bounded text in the marker for one placed comment.
     *
     * @param comment the placement represented by the marker
     * @return a new annotated document
     */
    @NotNull
    private static Doc marker(@NotNull final PlacedComment comment) {
        return Docs.annotated(new CommentMarker(comment), Docs.text(comment.text()));
    }

    /**
     * Converts verification results to their stable one-line forms.
     *
     * @param problems the returned problems
     * @return problem strings in their existing order
     */
    @NotNull
    private static List<String> problems(@NotNull final List<SyntaxProblem> problems) {
        return problems.stream().map(SyntaxProblem::toString).toList();
    }

    /**
     * Runs one verification assertion on a 256 KiB-stack platform thread with a bounded join.
     *
     * @param assertion the assertion to run
     * @throws InterruptedException if the test thread is interrupted while joining
     * @throws AssertionError if the worker fails or misses the five-second bound
     */
    private static void runOnSmallStack(@NotNull final Runnable assertion) throws InterruptedException {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = Thread.ofPlatform().daemon(true).stackSize(256 * 1_024L).unstarted(() -> {
            try {
                assertion.run();
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        });
        thread.start();
        thread.join(60_000);
        assertThat(thread.isAlive()).as("small-stack verification completed").isFalse();
        if (failure.get() != null) {
            throw new AssertionError("small-stack verification failed", failure.get());
        }
    }
}
