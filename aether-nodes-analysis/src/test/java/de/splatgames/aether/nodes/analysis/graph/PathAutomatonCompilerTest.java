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

package de.splatgames.aether.nodes.analysis.graph;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static de.splatgames.aether.nodes.analysis.graph.TestLabels.Ab.A;
import static de.splatgames.aether.nodes.analysis.graph.TestLabels.Ab.B;
import static de.splatgames.aether.nodes.analysis.graph.TestLabels.Label.NAMED_IMPORT;
import static de.splatgames.aether.nodes.analysis.graph.TestLabels.Label.PARENT;
import static de.splatgames.aether.nodes.analysis.graph.TestLabels.Label.STAR_IMPORT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies Glushkov construction, deterministic numbering and automaton limits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PathAutomatonCompilerTest {

    @Test
    @DisplayName("the lexical policy compiles to the documented three-state table")
    void lexicalTable() {
        final ResolutionPolicy<TestLabels.Label> policy = lexicalPolicy();

        assertThat(policy.automatonTable()).isEqualTo("""
                0*: PARENT->1 NAMED_IMPORT->2 STAR_IMPORT->2
                1*: PARENT->1 NAMED_IMPORT->2 STAR_IMPORT->2
                2*:
                """);
    }

    @Test
    @DisplayName("the empty pattern has one accepting state and no transitions")
    void emptyPatternOneAcceptingState() {
        final ResolutionPolicy<TestLabels.Ab> policy = policy(PathPattern.empty());

        assertAll(
                () -> assertThat(policy.stateCount()).isEqualTo(1),
                () -> assertThat(policy.automatonTable()).isEqualTo("0*:\n"));
    }

    @Test
    @DisplayName("a single label compiles to a start and accepting state")
    void singleLabelTwoStates() {
        final ResolutionPolicy<TestLabels.Ab> policy = policy(PathPattern.label(A));

        assertThat(policy.automatonTable()).isEqualTo("0: A->1\n1*:\n");
    }

    @Test
    @DisplayName("star over a nullable operand terminates and loops on one position")
    void starOfNullableTerminates() {
        final ResolutionPolicy<TestLabels.Ab> optional = policy(PathPattern.label(A).optional().star());
        final ResolutionPolicy<TestLabels.Ab> empty = policy(PathPattern.<TestLabels.Ab>empty().star());

        assertAll(
                () -> assertThat(optional.automatonTable()).isEqualTo("0*: A->1\n1*: A->1\n"),
                () -> assertThat(empty.automatonTable()).isEqualTo("0*:\n"));
    }

    @Test
    @DisplayName("plus keeps one position and preserves operand nullability")
    void plusKeepsPositions() {
        final ResolutionPolicy<TestLabels.Ab> required = policy(PathPattern.label(A).plus());
        final ResolutionPolicy<TestLabels.Ab> nullable = policy(PathPattern.label(A).optional().plus());

        assertAll(
                () -> assertThat(required.automatonTable()).isEqualTo("0: A->1\n1*: A->1\n"),
                () -> assertThat(nullable.automatonTable()).isEqualTo("0*: A->1\n1*: A->1\n"));
    }

    @Test
    @DisplayName("the exponential witness has the measured unminimised state counts")
    void explosionCounts() {
        final int[] expected = {3, 5, 9, 17, 33, 65, 129, 257, 513};
        final ArrayList<Integer> actual = new ArrayList<>();
        for (int suffix = 0; suffix < expected.length; suffix++) {
            actual.add(policy(explosion(suffix)).stateCount());
        }

        assertThat(actual).containsExactly(3, 5, 9, 17, 33, 65, 129, 257, 513);
    }

    @Test
    @DisplayName("the state limit accepts 1024 states and rejects discovery of state 1025")
    void stateLimitAtAndOverTheBound() {
        final PathPattern<TestLabels.Ab> atLimit = chain(1_023);
        final PathPattern<TestLabels.Ab> overLimit = chain(1_024);

        assertAll(
                () -> assertThat(policy(atLimit).stateCount()).isEqualTo(1_024),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> policy(overLimit))
                        .withMessageStartingWith("path pattern needs more than 1024 DFA states: "),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> policy(explosion(9)))
                        .withMessageStartingWith("path pattern needs more than 1024 DFA states: "));
    }

    @Test
    @DisplayName("every discovered state can still reach an accepting state")
    void everyStateCoReachable() {
        assertAllStatesCoReachable(lexicalPolicy());
        assertAllStatesCoReachable(policy(explosion(5)));
        final Random random = new Random(0x5A17_C0DEL);
        for (int sample = 0; sample < 200; sample++) {
            assertAllStatesCoReachable(policy(randomPattern(random)));
        }
    }

    @Test
    @DisplayName("equal patterns compile with identical breadth-first numbering")
    void deterministicNumbering() {
        final ResolutionPolicy<TestLabels.Label> first = lexicalPolicy();
        final ResolutionPolicy<TestLabels.Label> second = lexicalPolicy();

        assertThat(second.automatonTable()).isEqualTo(first.automatonTable());
    }

    @Test
    @DisplayName("label ordinal 63 uses the sign bit without being lost")
    void label63UsesTheSignBit() {
        final ResolutionPolicy<TestLabels.L64> policy = ResolutionPolicy.of(
                TestLabels.L64.class,
                PathPattern.label(TestLabels.L64.L63),
                LabelOrder.builder(TestLabels.L64.class).build());

        assertAll(
                () -> assertThat(policy.accepts(List.of(TestLabels.L64.L63))).isTrue(),
                () -> assertThat(policy.accepts(List.of(TestLabels.L64.L62))).isFalse());
    }

    @Test
    @DisplayName("a size-4096 shared DAG compiles iteratively on a small stack")
    void compilesLargePatternIteratively() throws InterruptedException {
        PathPattern<TestLabels.Ab> pattern = PathPattern.anyOf(A, B);
        for (int iteration = 0; iteration < 11; iteration++) {
            pattern = pattern.or(pattern);
        }
        final PathPattern<TestLabels.Ab> maximum = pattern.star();

        PathPatternTest.runOnSmallStack(() -> assertThat(policy(maximum).stateCount()).isEqualTo(2));
    }

    @Test
    @DisplayName("deep left and right chains compile without recursion on a small stack")
    void compilesDeepChainsIteratively() throws InterruptedException {
        final PathPattern<TestLabels.Ab> left = chain(1_023);
        final PathPattern<TestLabels.Ab> right = rightChain(1_023);

        PathPatternTest.runOnSmallStack(() -> assertAll(
                () -> assertThat(policy(left).stateCount()).isEqualTo(1_024),
                () -> assertThat(policy(right).stateCount()).isEqualTo(1_024)));
    }

    /**
     * Creates the lexical path policy used by literal-table tests.
     *
     * @return a policy for parent-star followed by an optional import
     */
    @NotNull
    private static ResolutionPolicy<TestLabels.Label> lexicalPolicy() {
        final PathPattern<TestLabels.Label> pattern = PathPattern.label(PARENT).star()
                .then(PathPattern.anyOf(NAMED_IMPORT, STAR_IMPORT).optional());
        final LabelOrder<TestLabels.Label> order = LabelOrder.builder(TestLabels.Label.class)
                .declarationsWith()
                .tier(NAMED_IMPORT)
                .tier(STAR_IMPORT)
                .tier(PARENT)
                .build();
        return ResolutionPolicy.of(TestLabels.Label.class, pattern, order);
    }

    /**
     * Compiles an Ab pattern with the default label order.
     *
     * @param pattern the pattern to compile
     * @return its policy
     */
    @NotNull
    private static ResolutionPolicy<TestLabels.Ab> policy(@NotNull final PathPattern<TestLabels.Ab> pattern) {
        return ResolutionPolicy.of(
                TestLabels.Ab.class,
                pattern,
                LabelOrder.builder(TestLabels.Ab.class).build());
    }

    /**
     * Builds the classic subset-construction exponential witness with a suffix of length {@code suffixLength}.
     *
     * @param suffixLength the number of trailing choice positions
     * @return the witness pattern
     */
    @NotNull
    private static PathPattern<TestLabels.Ab> explosion(final int suffixLength) {
        final PathPattern<TestLabels.Ab> choice = PathPattern.anyOf(A, B);
        PathPattern<TestLabels.Ab> pattern = choice.star().then(PathPattern.label(A));
        for (int index = 0; index < suffixLength; index++) {
            pattern = pattern.then(choice);
        }
        return pattern;
    }

    /**
     * Builds a concatenation containing {@code labels} copies of A.
     *
     * @param labels the number of label positions
     * @return the left-deep concatenation
     */
    @NotNull
    private static PathPattern<TestLabels.Ab> chain(final int labels) {
        PathPattern<TestLabels.Ab> pattern = PathPattern.label(A);
        for (int index = 1; index < labels; index++) {
            pattern = pattern.then(PathPattern.label(A));
        }
        return pattern;
    }

    /**
     * Builds a right-deep concatenation containing {@code labels} copies of A.
     *
     * @param labels the number of label positions
     * @return the right-deep concatenation
     */
    @NotNull
    private static PathPattern<TestLabels.Ab> rightChain(final int labels) {
        PathPattern<TestLabels.Ab> pattern = PathPattern.label(A);
        for (int index = 1; index < labels; index++) {
            pattern = PathPattern.label(A).then(pattern);
        }
        return pattern;
    }

    /**
     * Creates a deterministic small random construction with at most eleven label positions.
     *
     * @param random the seeded source
     * @return a bounded random pattern
     */
    @NotNull
    private static PathPattern<TestLabels.Ab> randomPattern(@NotNull final Random random) {
        PathPattern<TestLabels.Ab> pattern = random.nextBoolean() ? PathPattern.empty() : PathPattern.label(A);
        for (int operation = 0; operation < 10; operation++) {
            final PathPattern<TestLabels.Ab> atom = switch (random.nextInt(3)) {
                case 0 -> PathPattern.empty();
                case 1 -> PathPattern.label(A);
                case 2 -> PathPattern.label(B);
                default -> throw new AssertionError("unreachable random atom");
            };
            pattern = switch (random.nextInt(5)) {
                case 0 -> pattern.then(atom);
                case 1 -> pattern.or(atom);
                case 2 -> pattern.star();
                case 3 -> pattern.plus();
                case 4 -> pattern.optional();
                default -> throw new AssertionError("unreachable random operation");
            };
        }
        return pattern;
    }

    /**
     * Verifies co-reachability by a backward fixed point over the transition table.
     *
     * @param policy the policy to inspect
     */
    static void assertAllStatesCoReachable(@NotNull final ResolutionPolicy<?> policy) {
        final boolean[] coReachable = new boolean[policy.stateCount()];
        for (int state = 0; state < policy.stateCount(); state++) {
            coReachable[state] = policy.accepting(state);
        }
        boolean changed;
        do {
            changed = false;
            for (int state = 0; state < policy.stateCount(); state++) {
                if (coReachable[state]) {
                    continue;
                }
                for (int label = 0; label < policy.labelCount(); label++) {
                    final int target = policy.step(state, label);
                    if (target != ResolutionPolicy.DEAD_STATE && coReachable[target]) {
                        coReachable[state] = true;
                        changed = true;
                        break;
                    }
                }
            }
        } while (changed);
        assertThat(coReachable).containsOnly(true);
    }

}
