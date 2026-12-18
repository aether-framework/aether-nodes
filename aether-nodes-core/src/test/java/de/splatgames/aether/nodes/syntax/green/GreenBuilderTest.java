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

package de.splatgames.aether.nodes.syntax.green;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.List;

import static de.splatgames.aether.nodes.syntax.green.GreenFixtures.BINARY;
import static de.splatgames.aether.nodes.syntax.green.GreenFixtures.LIST;
import static de.splatgames.aether.nodes.syntax.green.GreenFixtures.NUMBER;
import static de.splatgames.aether.nodes.syntax.green.GreenFixtures.PLUS;
import static de.splatgames.aether.nodes.syntax.green.GreenFixtures.WHITESPACE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies builder lifecycle, document order, checkpoint validity and subtree sharing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GreenBuilderTest {

    @Test
    @DisplayName("builder constructs one lossless three-child root in document order")
    void buildsExpressionTree() {
        final GreenBuilder builder = GreenBuilder.create();
        builder.startNode(BINARY);
        builder.token(NUMBER, "1");
        builder.token(
                PLUS, "+", List.of(new GreenTrivia(WHITESPACE, " ")),
                List.of(new GreenTrivia(WHITESPACE, " ")));
        builder.token(NUMBER, "2");
        builder.finishNode();
        final GreenNode root = builder.finish();

        assertAll(
                () -> assertThat(root.kind()).isSameAs(BINARY),
                () -> assertThat(root.childCount()).isEqualTo(3),
                () -> assertThat(root.text()).isEqualTo("1 + 2"),
                () -> assertThat(builder).hasToString("GreenBuilder finished"));
    }

    @Test
    @DisplayName("finishNode requires an open node")
    void rejectsFinishNodeAtRootLevel() {
        assertThatIllegalStateException()
                .isThrownBy(GreenBuilder.create()::finishNode)
                .withMessage("finishNode without an open node");
    }

    @Test
    @DisplayName("finish rejects open nodes zero roots multiple roots and a token root")
    void validatesRootShape() {
        final GreenBuilder open = GreenBuilder.create();
        open.startNode(BINARY);
        final GreenBuilder empty = GreenBuilder.create();
        final GreenBuilder multiple = GreenBuilder.create();
        multiple.element(GreenNode.of(LIST, List.of()));
        multiple.element(GreenNode.of(LIST, List.of()));
        final GreenBuilder token = GreenBuilder.create();
        token.token(NUMBER, "1");

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(open::finish)
                        .withMessage("finish with 1 open nodes"),
                () -> assertThatIllegalStateException().isThrownBy(empty::finish)
                        .withMessage("the tree root must be exactly one node, found 0 elements"),
                () -> assertThatIllegalStateException().isThrownBy(multiple::finish)
                        .withMessage("the tree root must be exactly one node, found 2 elements"),
                () -> assertThatIllegalStateException().isThrownBy(token::finish)
                        .withMessage("the tree root must be a node, found token calc:NUMBER"));
    }

    @Test
    @DisplayName("construction operations reject every use after successful finish")
    void rejectsUseAfterFinish() {
        final GreenBuilder builder = GreenBuilder.create();
        builder.startNode(LIST);
        builder.finishNode();
        builder.finish();
        final GreenBuilder.Checkpoint foreign = GreenBuilder.create().checkpoint();

        assertAll(
                () -> assertFinished(() -> builder.startNode(LIST)),
                () -> assertFinished(builder::finishNode),
                () -> assertFinished(() -> builder.token(NUMBER, "1")),
                () -> assertFinished(() -> builder.token(NUMBER, "1", List.of(), List.of())),
                () -> assertFinished(() -> builder.element(GreenNode.of(LIST, List.of()))),
                () -> assertFinished(() -> {
                    final GreenBuilder.Checkpoint unexpected = builder.checkpoint();
                    throw new AssertionError(unexpected);
                }),
                () -> assertFinished(() -> builder.startNodeAt(foreign, LIST)),
                () -> assertFinished(builder::finish));
    }

    @Test
    @DisplayName("element appends a prebuilt subtree without changing its identity")
    void appendsPrebuiltElement() {
        final GreenNode prebuilt = GreenNode.of(BINARY, List.of(GreenFixtures.token("1")));
        final GreenBuilder builder = GreenBuilder.create();
        builder.startNode(LIST);
        builder.element(prebuilt);
        builder.finishNode();
        final GreenNode root = builder.finish();

        assertThat(root.child(0)).isSameAs(prebuilt);
    }

    @Test
    @DisplayName("startNode rejects token kinds and element rejects null")
    void validatesAppendedKindsAndElements() {
        final GreenBuilder builder = GreenBuilder.create();

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> builder.startNode(NUMBER))
                        .withMessage("node kind required, got calc:NUMBER"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> builder.element(null))
                        .withMessage("element"));
    }

    @Test
    @DisplayName("a checkpoint remains reusable for left-deep wrapping")
    void reusesCheckpointForPrecedeShape() {
        final GreenBuilder builder = GreenBuilder.create();
        final GreenBuilder.Checkpoint checkpoint = builder.checkpoint();
        builder.token(NUMBER, "1");
        builder.startNodeAt(checkpoint, BINARY);
        builder.finishNode();
        builder.startNodeAt(checkpoint, LIST);
        builder.finishNode();
        final GreenNode root = builder.finish();

        assertAll(
                () -> assertThat(root.kind()).isSameAs(LIST),
                () -> assertThat(root.childCount()).isEqualTo(1),
                () -> assertThat(((GreenNode) root.child(0)).kind()).isSameAs(BINARY),
                () -> assertThat(root.text()).isEqualTo("1"),
                () -> assertThat(checkpoint).hasToString("checkpoint(depth=0, position=0)"));
    }

    @Test
    @DisplayName("foreign and wrong-depth checkpoints have distinct messages")
    void rejectsForeignAndWrongDepthCheckpoints() {
        final GreenBuilder first = GreenBuilder.create();
        final GreenBuilder.Checkpoint foreign = first.checkpoint();
        final GreenBuilder second = GreenBuilder.create();
        second.startNode(LIST);
        final GreenBuilder.Checkpoint atDepthOne = second.checkpoint();
        second.startNode(BINARY);

        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> second.startNodeAt(foreign, LIST))
                        .withMessage("checkpoint belongs to another builder"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> second.startNodeAt(atDepthOne, LIST))
                        .withMessage("checkpoint was taken at depth 1, the builder is at depth 2"));
    }

    @Test
    @DisplayName("a checkpoint is stale after its depth closes and is re-entered")
    void rejectsGenerationStaleCheckpoint() {
        final GreenBuilder builder = GreenBuilder.create();
        builder.startNode(LIST);
        final GreenBuilder.Checkpoint checkpoint = builder.checkpoint();
        builder.finishNode();
        builder.startNode(LIST);

        assertThatIllegalStateException()
                .isThrownBy(() -> builder.startNodeAt(checkpoint, BINARY))
                .withMessage("checkpoint is stale");
    }

    @Test
    @DisplayName("a checkpoint becomes stale when an earlier wrapping removes its position")
    void rejectsPositionStaleCheckpoint() {
        final GreenBuilder builder = GreenBuilder.create();
        for (int index = 0; index < 3; index++) {
            builder.token(NUMBER, Integer.toString(index));
        }
        final GreenBuilder.Checkpoint earlier = builder.checkpoint();
        builder.token(NUMBER, "3");
        builder.token(NUMBER, "4");
        final GreenBuilder.Checkpoint later = builder.checkpoint();
        builder.startNodeAt(earlier, LIST);
        builder.finishNode();

        assertThatIllegalStateException()
                .isThrownBy(() -> builder.startNodeAt(later, LIST))
                .withMessage("checkpoint is stale");
    }

    @Test
    @DisplayName("a checkpoint is stale when wrapping consumes its immediately following boundary")
    void rejectsBoundaryStaleCheckpoint() {
        final GreenBuilder builder = GreenBuilder.create();
        builder.startNode(LIST);
        final GreenBuilder.Checkpoint earlier = builder.checkpoint();
        builder.token(NUMBER, "1");
        final GreenBuilder.Checkpoint later = builder.checkpoint();
        builder.token(NUMBER, "2");
        builder.startNodeAt(earlier, LIST);
        builder.finishNode();

        assertThatIllegalStateException()
                .isThrownBy(() -> builder.startNodeAt(later, BINARY))
                .withMessage("checkpoint is stale");
    }

    @Test
    @DisplayName("discarded checkpoints do not remain reachable through an active builder")
    void doesNotRetainDiscardedCheckpoints() throws InterruptedException {
        final GreenBuilder builder = GreenBuilder.create();
        final ReferenceQueue<GreenBuilder.Checkpoint> queue = new ReferenceQueue<>();
        final WeakReference<GreenBuilder.Checkpoint> checkpoint = discardedCheckpoint(builder, queue);

        awaitCheckpointCollection(queue);
        builder.token(NUMBER, "1");

        assertThat(checkpoint.get()).isNull();
    }

    @Test
    @DisplayName("default and supplied caches both share repeated eligible subtrees")
    void internsThroughBothFactoryPaths() {
        final GreenBuilder defaultBuilder = GreenBuilder.create();
        final GreenNode defaultRoot = buildRepeatedSubtrees(defaultBuilder);
        final GreenCache cache = GreenCache.create();
        final GreenNode first = buildSingleTree(GreenBuilder.create(cache));
        final GreenNode second = buildSingleTree(GreenBuilder.create(cache));

        assertAll(
                () -> assertThat(defaultRoot.child(0)).isSameAs(defaultRoot.child(1)),
                () -> assertThat(defaultRoot.text()).isEqualTo("1+21+2"),
                () -> assertThat(defaultRoot.textLength()).isEqualTo(6),
                () -> assertThat(first).isSameAs(second));
    }

    @Test
    @DisplayName("toString reports open depth and current child count")
    void rendersMutableState() {
        final GreenBuilder builder = GreenBuilder.create();
        builder.startNode(LIST);
        builder.token(NUMBER, "1");
        builder.startNode(BINARY);
        builder.token(NUMBER, "2");

        assertThat(builder).hasToString("GreenBuilder depth=2 children=2");
    }

    /**
     * Creates one checkpoint whose only returned reference is weak.
     *
     * @param builder the active builder that creates the checkpoint
     * @param queue the queue notified when the checkpoint is reclaimed
     * @return a weak reference to the discarded checkpoint
     */
    @NotNull
    private static WeakReference<GreenBuilder.Checkpoint> discardedCheckpoint(@NotNull final GreenBuilder builder,
            @NotNull final ReferenceQueue<GreenBuilder.Checkpoint> queue) {
        final GreenBuilder.Checkpoint checkpoint = builder.checkpoint();
        return new WeakReference<>(checkpoint, queue);
    }

    /**
     * Requests collection until the supplied queue observes the discarded checkpoint.
     *
     * @param queue the queue notified by checkpoint collection
     * @throws InterruptedException if the current test thread is interrupted while waiting
     * @throws AssertionError if collection does not occur after repeated explicit requests
     */
    private static void awaitCheckpointCollection(
            @NotNull final ReferenceQueue<GreenBuilder.Checkpoint> queue) throws InterruptedException {
        for (int attempt = 0; attempt < 10; attempt++) {
            System.gc();
            if (queue.remove(100L) != null) {
                return;
            }
        }
        throw new AssertionError("discarded checkpoint remained reachable");
    }

    /**
     * Asserts the stable terminal-lifecycle exception for one operation.
     *
     * @param action the operation attempted after finish
     */
    private static void assertFinished(@NotNull final Runnable action) {
        assertThatIllegalStateException()
                .isThrownBy(action::run)
                .withMessage("builder already finished");
    }

    /**
     * Builds a root containing two structurally identical three-child subtrees.
     *
     * @param builder the empty builder to consume
     * @return the finished root
     */
    @NotNull
    private static GreenNode buildRepeatedSubtrees(@NotNull final GreenBuilder builder) {
        builder.startNode(LIST);
        appendExpression(builder);
        appendExpression(builder);
        builder.finishNode();
        return builder.finish();
    }

    /**
     * Builds one three-child expression as the root.
     *
     * @param builder the empty builder to consume
     * @return the finished expression
     */
    @NotNull
    private static GreenNode buildSingleTree(@NotNull final GreenBuilder builder) {
        appendExpression(builder);
        return builder.finish();
    }

    /**
     * Appends and closes one three-child expression.
     *
     * @param builder the active builder
     */
    private static void appendExpression(@NotNull final GreenBuilder builder) {
        builder.startNode(BINARY);
        builder.token(NUMBER, "1");
        builder.token(PLUS, "+");
        builder.token(NUMBER, "2");
        builder.finishNode();
    }
}
