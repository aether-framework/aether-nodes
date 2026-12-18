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

package de.splatgames.aether.nodes.syntax.edit.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.kind.KindRegistry;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.green.GreenElement;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies edit-plan phase transitions, descriptions and path-prefix conflict indexing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EditPlanTest {

    /**
     * Registry owning internal test kinds.
     */
    @NotNull
    private static final KindRegistry REGISTRY = KindRegistry.create();

    /**
     * File node kind.
     */
    @NotNull
    private static final SyntaxKind FILE = REGISTRY.register("edit-plan-test", "FILE", KindSpec.node());

    /**
     * Nested node kind.
     */
    @NotNull
    private static final SyntaxKind LIST = REGISTRY.register("edit-plan-test", "LIST", KindSpec.node());

    /**
     * Identifier token kind.
     */
    @NotNull
    private static final SyntaxKind IDENT = REGISTRY.register("edit-plan-test", "IDENT", KindSpec.token());

    @Test
    @DisplayName("apply changes the plan from recording to finished exactly once")
    void phaseTransitionOccursOnce() {
        final SyntaxTree tree = fixture();
        final EditPlan plan = new EditPlan(tree);
        final GreenToken replacement = GreenToken.of(IDENT, "x");

        assertAll(
                () -> assertThat(plan.isEmpty()).isTrue(),
                () -> assertThat(plan.isFinished()).isFalse(),
                () -> assertThat(plan.operationCount()).isZero(),
                () -> assertThat(plan.oldTree()).isSameAs(tree),
                () -> assertThat(plan).hasToString("EditPlan[operations=0, finished=false]"));

        plan.recordReplacement(((SyntaxNode) tree.root().element(0)).element(0), List.of(replacement), false);
        plan.apply(null, Cancellation.NONE);

        assertAll(
                () -> assertThat(plan.isEmpty()).isFalse(),
                () -> assertThat(plan.isFinished()).isTrue(),
                () -> assertThat(plan.operationCount()).isOne(),
                () -> assertThat(plan.newTree().text()).isEqualTo("xb"),
                () -> assertThat(plan).hasToString("EditPlan[operations=1, finished=true]"),
                () -> assertThatThrownBy(() -> plan.apply(null, Cancellation.NONE))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("edit plan already finished"));
    }

    @Test
    @DisplayName("operation descriptions remain literal in both phases and reject invalid indices")
    void describesOperationsAndChecksIndices() {
        final SyntaxTree tree = fixture();
        final EditPlan plan = new EditPlan(tree);
        final SyntaxNode first = (SyntaxNode) tree.root().element(0);
        plan.recordReplacement(first.element(0), List.of(GreenToken.of(IDENT, "x")), false);
        plan.recordInsertion(tree.root(), 1, List.of(GreenToken.of(IDENT, "y")));

        assertAll(
                () -> assertThat(plan.describeOperation(0)).isEqualTo("#0 replace of IDENT@0..1"),
                () -> assertThat(plan.describeOperation(1)).isEqualTo("#1 insert at gap 1 of FILE@0..2"),
                () -> assertThatThrownBy(() -> plan.describeOperation(2))
                        .isInstanceOf(IndexOutOfBoundsException.class));

        plan.apply(SourceId.of(8), Cancellation.NONE);

        assertAll(
                () -> assertThat(plan.describeOperation(0)).isEqualTo("#0 replace of IDENT@0..1"),
                () -> assertThat(plan.newTree().unit()).isEqualTo(SourceId.of(8)));
    }

    @Test
    @DisplayName("only ancestor-related paths conflict while separate branches remain compatible")
    void prefixIndexSeparatesBranches() {
        final SyntaxTree tree = branchingFixture();
        final GreenElement replacement = GreenToken.of(IDENT, "x");

        final EditPlan ancestorFirst = new EditPlan(tree);
        ancestorFirst.recordReplacement(tree.root().element(0), List.of(replacement), false);
        assertThatThrownBy(() -> ancestorFirst.recordReplacement(
                ((SyntaxNode) tree.root().element(0)).element(1), List.of(replacement), false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("conflicting edit");

        final EditPlan descendantFirst = new EditPlan(tree);
        descendantFirst.recordReplacement(
                ((SyntaxNode) tree.root().element(0)).element(1), List.of(replacement), false);
        assertThatThrownBy(() -> descendantFirst.recordReplacement(
                tree.root().element(0), List.of(replacement), false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("conflicting edit");

        final EditPlan separateBranches = new EditPlan(tree);
        separateBranches.recordReplacement(
                ((SyntaxNode) tree.root().element(0)).element(1), List.of(replacement), false);
        separateBranches.recordReplacement(
                ((SyntaxNode) tree.root().element(1)).element(0), List.of(replacement), false);
        assertThat(separateBranches.operationCount()).isEqualTo(2);
    }

    /**
     * Builds an attached root with two one-token list children.
     *
     * @return tree for phase and description tests
     */
    @NotNull
    private static SyntaxTree fixture() {
        return SyntaxTree.of(GreenNode.of(FILE, List.of(
                GreenNode.of(LIST, List.of(GreenToken.of(IDENT, "a"))),
                GreenToken.of(IDENT, "b"))), SourceId.of(0));
    }

    /**
     * Builds paths {@code [0]}, {@code [0,1]} and {@code [1,0]}.
     *
     * @return branching tree for prefix tests
     */
    @NotNull
    private static SyntaxTree branchingFixture() {
        return SyntaxTree.of(GreenNode.of(FILE, List.of(
                GreenNode.of(LIST, List.of(
                        GreenToken.of(IDENT, "a"), GreenToken.of(IDENT, "b"))),
                GreenNode.of(LIST, List.of(GreenToken.of(IDENT, "c"))))), SourceId.of(0));
    }
}
