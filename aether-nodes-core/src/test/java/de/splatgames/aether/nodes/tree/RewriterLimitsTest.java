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

package de.splatgames.aether.nodes.tree;

import de.splatgames.aether.nodes.control.CancelledException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies rewrite application caps, cancellation and origin-map failures.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RewriterLimitsTest {

    @Test
    @DisplayName("rejects zero and negative application caps")
    void rejectsNonPositiveApplicationCap() {
        final Rewriter<RecordFixtures.Expr> rewriter = RecordFixtures.TREES.rewriter();

        assertThatIllegalArgumentException()
                .isThrownBy(() -> rewriter.withMaxApplications(0))
                .withMessageContaining("must be at least 1");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> rewriter.withMaxApplications(-1))
                .withMessageContaining("must be at least 1");
    }

    @Test
    @DisplayName("bottomUp and topDown accept the exact cap and reject one application over")
    void enforcesCapAcrossWholeTreeRewrites() {
        final RecordFixtures.Expr root = new RecordFixtures.Add(
                new RecordFixtures.Num(1), new RecordFixtures.Num(2));
        final Strategy<RecordFixtures.Expr> copy = node -> RecordFixtures.TREES.copy(node);

        assertThat(RecordFixtures.TREES.rewriter().withMaxApplications(3).bottomUp(root, copy))
                .isNotSameAs(root);
        assertThat(RecordFixtures.TREES.rewriter().withMaxApplications(3).topDown(root, copy))
                .isNotSameAs(root);
        assertThatThrownBy(() -> RecordFixtures.TREES.rewriter().withMaxApplications(2).bottomUp(root, copy))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("bottomUp")
                .hasMessageContaining("maxApplications 2")
                .hasMessageContaining(RecordFixtures.Add.class.getName());
        assertThatThrownBy(() -> RecordFixtures.TREES.rewriter().withMaxApplications(2).topDown(root, copy))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("topDown")
                .hasMessageContaining("maxApplications 2");
    }

    @Test
    @DisplayName("innermost stops an alternating rule after the configured applications")
    void capsNonTerminatingInnermostRules() {
        final Strategy<RecordFixtures.Expr> alternating = Strategy.rule(
                RecordFixtures.Num.class,
                number -> new RecordFixtures.Num(number.value() == 0 ? 1 : 0));

        assertThatThrownBy(() -> RecordFixtures.TREES.rewriter().withMaxApplications(100)
                .innermost(new RecordFixtures.Num(0), alternating))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("innermost")
                .hasMessageContaining("maxApplications 100")
                .hasMessageContaining(RecordFixtures.Num.class.getName());
    }

    @Test
    @DisplayName("once accepts one changed result at its minimum application cap")
    void onceUsesApplicationCap() {
        final RecordFixtures.Expr root = new RecordFixtures.Num(1);

        assertThat(RecordFixtures.TREES.rewriter().withMaxApplications(1)
                .once(root, node -> new RecordFixtures.Num(2)))
                .isEqualTo(new RecordFixtures.Num(2));
    }

    @Test
    @DisplayName("all four tree walks observe cancellation after a bounded number of visits")
    void cancelsAllRewriteWalks() {
        final RecordFixtures.Expr root = RecordFixtures.chain(2_048);
        final Rewriter<RecordFixtures.Expr> rewriter = RecordFixtures.TREES.rewriter()
                .withCancellation(() -> true);

        assertAll(
                () -> assertThatThrownBy(() -> rewriter.bottomUp(root, Strategy.fail()))
                        .isSameAs(CancelledException.shared()),
                () -> assertThatThrownBy(() -> rewriter.topDown(root, Strategy.fail()))
                        .isSameAs(CancelledException.shared()),
                () -> assertThatThrownBy(() -> rewriter.innermost(root, Strategy.fail()))
                        .isSameAs(CancelledException.shared()),
                () -> assertThatThrownBy(() -> rewriter.once(root, Strategy.fail()))
                        .isSameAs(CancelledException.shared()));
    }

    @Test
    @DisplayName("all rewrite walks reject a cyclic graph before retaining an unbounded frame stack")
    void rejectsCyclicGraphs() {
        final java.util.ArrayList<RecordFixtures.Expr> children = new java.util.ArrayList<>();
        final RecordFixtures.Call root = new RecordFixtures.Call(
                "cycle", children, java.util.Optional.empty(), new RecordFixtures.Expr[0], RecordFixtures.Op.PLUS);
        children.add(root);
        final Rewriter<RecordFixtures.Expr> rewriter = RecordFixtures.TREES.rewriter();

        assertAll(
                () -> assertThatThrownBy(() -> rewriter.bottomUp(root, Strategy.fail()))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("acyclic"),
                () -> assertThatThrownBy(() -> rewriter.topDown(root, Strategy.fail()))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("acyclic"),
                () -> assertThatThrownBy(() -> rewriter.innermost(root, Strategy.fail()))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("acyclic"),
                () -> assertThatThrownBy(() -> rewriter.once(root, Strategy.fail()))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("acyclic"));
    }

    @Test
    @DisplayName("a frozen origins map rejects the first changed position")
    void propagatesFrozenOriginsFailure() {
        final NodeMap<RecordFixtures.Expr, RecordFixtures.Expr> frozen = NodeMap
                .<RecordFixtures.Expr, RecordFixtures.Expr>create()
                .freeze();
        final Rewriter<RecordFixtures.Expr> rewriter = RecordFixtures.TREES.rewriter().withOrigins(frozen);

        assertThatThrownBy(() -> rewriter.bottomUp(
                new RecordFixtures.Num(1), node -> new RecordFixtures.Num(2)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("the node map is frozen");
    }

    @Test
    @DisplayName("replaceChildren neither consumes the cap nor records an origin")
    void directReplacementDoesNotCountOrRecord() {
        final RecordFixtures.Num left = new RecordFixtures.Num(1);
        final RecordFixtures.Num right = new RecordFixtures.Num(2);
        final RecordFixtures.Add root = new RecordFixtures.Add(left, right);
        final NodeMap<RecordFixtures.Expr, RecordFixtures.Expr> origins = NodeMap.create();
        final Rewriter<RecordFixtures.Expr> rewriter = RecordFixtures.TREES.rewriter()
                .withMaxApplications(1)
                .withOrigins(origins);

        final RecordFixtures.Expr result = rewriter.replaceChildren(root, List.of(right, left));

        assertThat(result).isEqualTo(new RecordFixtures.Add(right, left));
        assertThat(origins).matches(NodeMap::isEmpty);
    }
}
