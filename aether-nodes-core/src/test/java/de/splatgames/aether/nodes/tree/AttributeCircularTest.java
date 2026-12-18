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

import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.IdentityHashMap;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies circular fixpoint convergence, bounded failure and configuration lifecycle.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AttributeCircularTest {

    @Test
    @DisplayName("a three-node maximum ring converges in three passes and caches all nodes")
    void ringConvergesInThreePasses() {
        final Object first = new Object();
        final Object second = new Object();
        final Object third = new Object();
        final IdentityHashMap<Object, Object> next = new IdentityHashMap<>();
        final IdentityHashMap<Object, Integer> seeds = new IdentityHashMap<>();
        next.put(first, second);
        next.put(second, third);
        next.put(third, first);
        seeds.put(first, 1);
        seeds.put(second, 5);
        seeds.put(third, 3);
        final AtomicInteger evaluations = new AtomicInteger();
        final Attribute<Object, Integer> maximum = Attribute.circular("maximum", 0, (self, node) -> {
            evaluations.incrementAndGet();
            return Math.max(
                    Objects.requireNonNull(seeds.get(node)),
                    self.get(Objects.requireNonNull(next.get(node))));
        });

        final int value = maximum.get(first);
        final int beforeCachedRead = evaluations.get();
        final int secondValue = maximum.get(second);

        assertAll(
                () -> assertThat(value).isEqualTo(5),
                () -> assertThat(secondValue).isEqualTo(5),
                () -> assertThat(maximum.get(third)).isEqualTo(5),
                () -> assertThat(evaluations).hasValue(9),
                () -> assertThat(beforeCachedRead).isEqualTo(9),
                () -> assertThat(maximum.isComputed(first)).isTrue(),
                () -> assertThat(maximum.isComputed(second)).isTrue(),
                () -> assertThat(maximum.isComputed(third)).isTrue());
    }

    @Test
    @DisplayName("shared acyclic dependencies complete a verification pass before promotion")
    void sharedAcyclicDependenciesCompleteVerificationPass() {
        final Object root = new Object();
        final Object left = new Object();
        final Object right = new Object();
        final Object shared = new Object();
        final IdentityHashMap<Object, java.util.List<Object>> dependencies = new IdentityHashMap<>();
        dependencies.put(root, java.util.List.of(left, right));
        dependencies.put(left, java.util.List.of(shared));
        dependencies.put(right, java.util.List.of(shared));
        dependencies.put(shared, java.util.List.of());
        final AtomicInteger evaluations = new AtomicInteger();
        final Attribute<Object, Integer> depth = Attribute.circular("depth", 0, (self, node) -> {
            evaluations.incrementAndGet();
            int result = 1;
            for (final Object dependency : Objects.requireNonNull(dependencies.get(node))) {
                result = Math.max(result, self.get(dependency) + 1);
            }
            return result;
        });

        assertAll(
                () -> assertThat(depth.get(root)).isEqualTo(3),
                () -> assertThat(evaluations).hasValue(8),
                () -> assertThat(depth.isComputed(root)).isTrue(),
                () -> assertThat(depth.isComputed(left)).isTrue(),
                () -> assertThat(depth.isComputed(right)).isTrue(),
                () -> assertThat(depth.isComputed(shared)).isTrue());
    }

    @Test
    @DisplayName("a converged circular pass discards approximations it did not revisit")
    void convergedCircularPassDiscardsStaleApproximations() {
        final Attribute<String, Integer> attribute = Attribute.circular("shrink", 0, (self, node) ->
                node.equals("driver")
                        ? (self.get("driver") == 0 ? self.get("dependency") : 99)
                        : self.get("driver") + 1);

        assertAll(
                () -> assertThat(attribute.get("driver")).isEqualTo(99),
                () -> assertThat(attribute.isComputed("dependency")).isFalse(),
                () -> assertThat(attribute.get("dependency")).isEqualTo(100));
    }

    @Test
    @DisplayName("a divergent self-increment fails after exactly the default two hundred passes")
    void divergentCounterFailsAtDefaultCap() {
        final Object node = new Object();
        final AtomicInteger evaluations = new AtomicInteger();
        final Attribute<Object, Integer> counter = Attribute.circular("counter", 0, (self, current) -> {
            evaluations.incrementAndGet();
            return self.get(current) + 1;
        });

        final AttributeCycleException first = assertThrows(AttributeCycleException.class, () -> counter.get(node));

        assertAll(
                () -> assertThat(first.code()).isSameAs(TreeCodes.ATTRIBUTE_NOT_CONVERGED),
                () -> assertThat(first.iterations()).isEqualTo(200),
                () -> assertThat(first.nonConvergent()).isTrue(),
                () -> assertThat(first.chain()).containsExactly(node),
                () -> assertThat(first.getMessage())
                        .isEqualTo("circular attribute `counter` did not converge after 200 iterations"),
                () -> assertThat(evaluations).hasValue(200),
                () -> assertThat(counter.isComputed(node)).isFalse());

        final AttributeCycleException second = assertThrows(AttributeCycleException.class, () -> counter.get(node));

        assertAll(
                () -> assertThat(second.iterations()).isEqualTo(200),
                () -> assertThat(evaluations).hasValue(400),
                () -> assertThat(counter.isComputed(node)).isFalse());
    }

    @Test
    @DisplayName("a one-pass cap rejects a fixpoint that needs another pass")
    void onePassCapRejectsPendingChange() {
        final Object node = new Object();
        final Attribute<Object, Integer> attribute = Attribute.circular(
                "onePass", 0, (self, current) -> self.get(current) + 1)
                .withMaxIterations(1);

        final AttributeCycleException failure = assertThrows(
                AttributeCycleException.class, () -> attribute.get(node));

        assertThat(failure.iterations()).isEqualTo(1);
    }

    @Test
    @DisplayName("acyclic constants and unchanged bottom values settle in one equation call")
    void simpleEquationsSettleInOneCall() {
        final Object constantNode = new Object();
        final Object bottomNode = new Object();
        final AtomicInteger constantCalls = new AtomicInteger();
        final AtomicInteger bottomCalls = new AtomicInteger();
        final Attribute<Object, Integer> constant = Attribute.circular("constant", 0, (self, node) -> {
            constantCalls.incrementAndGet();
            return 7;
        });
        final Attribute<Object, Integer> bottom = Attribute.circular("bottom", 0, (self, node) -> {
            bottomCalls.incrementAndGet();
            return self.get(node);
        });

        assertAll(
                () -> assertThat(constant.get(constantNode)).isEqualTo(7),
                () -> assertThat(constantCalls).hasValue(1),
                () -> assertThat(bottom.get(bottomNode)).isZero(),
                () -> assertThat(bottomCalls).hasValue(1));
    }

    @Test
    @DisplayName("an equality relation that never settles is bounded by the configured cap")
    void inconsistentEqualityIsBounded() {
        final Object node = new Object();
        final Attribute<Object, NeverEqual> attribute = Attribute.circular(
                "unstable", new NeverEqual(0),
                (self, current) -> new NeverEqual(self.get(current).value() + 1))
                .withMaxIterations(3);

        final AttributeCycleException failure = assertThrows(
                AttributeCycleException.class, () -> attribute.get(node));

        assertAll(
                () -> assertThat(failure.iterations()).isEqualTo(3),
                () -> assertThat(attribute.isComputed(node)).isFalse());
    }

    @Test
    @DisplayName("null and user failures clear circular approximations and permit retry")
    void failuresClearApproximationsAndPermitRetry() {
        final Object nullNode = new Object();
        final Attribute<Object, Integer> nullAttribute = Attribute.circular(
                "missing", 0, (self, node) -> null);
        final Object retryNode = new Object();
        final RuntimeException expected = new RuntimeException("user failure");
        final AtomicInteger attempts = new AtomicInteger();
        final Attribute<Object, Integer> retry = Attribute.circular("retry", 0, (self, node) -> {
            if (attempts.incrementAndGet() == 1) {
                throw expected;
            }
            return 9;
        });

        assertThatNullPointerException().isThrownBy(() -> nullAttribute.get(nullNode))
                .withMessage("attribute missing returned null for a node of type " + Object.class.getName());
        assertThatThrownBy(() -> retry.get(retryNode)).isSameAs(expected);

        assertAll(
                () -> assertThat(nullAttribute.isComputed(nullNode)).isFalse(),
                () -> assertThat(retry.isComputed(retryNode)).isFalse(),
                () -> assertThat(retry.get(retryNode)).isEqualTo(9),
                () -> assertThat(attempts).hasValue(2));
    }

    @Test
    @DisplayName("iteration configuration enforces kind bounds and reset lifecycle")
    void iterationConfigurationEnforcesLifecycle() {
        final Object node = new Object();
        final Attribute<Object, Integer> circular = Attribute.circular("configured", 0, (self, current) -> 1);
        final Attribute<Object, Integer> ordinary = Attribute.of("ordinary", current -> 1);

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> circular.withMaxIterations(0))
                        .withMessage("max 0 is outside 1..1000000"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> circular.withMaxIterations(1_000_001))
                        .withMessage("max 1000001 is outside 1..1000000"),
                () -> assertThat(circular.withMaxIterations(1)).isSameAs(circular),
                () -> assertThat(circular.withMaxIterations(1_000_000)).isSameAs(circular),
                () -> assertThatIllegalStateException().isThrownBy(() -> ordinary.withMaxIterations(10))
                        .withMessage("attribute ordinary is not circular"));

        circular.get(node);

        assertThatIllegalStateException().isThrownBy(() -> circular.withMaxIterations(10))
                .withMessage("attribute configured already computed values; call reset() before reconfiguring it");

        circular.reset();

        assertThat(circular.withMaxIterations(10)).isSameAs(circular);
    }

    /**
     * Carries a test value whose equality deliberately never reports convergence.
     *
     * @param value the shallow counter used to generate the next value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record NeverEqual(int value) {

        /**
         * Rejects equality for every candidate, including the same value object.
         *
         * @param other the ignored candidate
         * @return {@code false}
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return false;
        }

        /**
         * Returns a stable hash unrelated to the intentionally inconsistent equality relation.
         *
         * @return zero
         */
        @Override
        public int hashCode() {
            return 0;
        }
    }
}
