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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies ordinary attribute memoization, key regimes, cycle detection and lifecycle operations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AttributeTest {

    @Test
    @DisplayName("successful values are memoized and exposed through Function")
    void memoizesSuccessfulValues() {
        final AtomicInteger calls = new AtomicInteger();
        final TestTrees.Node node = TestTrees.leaf("n");
        final Attribute<TestTrees.Node, Integer> attribute = Attribute.of(
                "length", current -> {
                    calls.incrementAndGet();
                    return current.name().length();
                });
        final Function<TestTrees.Node, Integer> function = attribute;

        assertAll(
                () -> assertThat(attribute.name()).isEqualTo("length"),
                () -> assertThat(attribute.isComputed(node)).isFalse(),
                () -> assertThat(attribute.get(node)).isEqualTo(1),
                () -> assertThat(function.apply(node)).isEqualTo(1),
                () -> assertThat(calls).hasValue(1),
                () -> assertThat(attribute.isComputed(node)).isTrue());
    }

    @Test
    @DisplayName("identity and value factories distinguish equal keys as documented")
    void keyRegimesDistinguishEqualKeys() {
        final TestTrees.Node first = TestTrees.leaf("same");
        final TestTrees.Node second = TestTrees.leaf("same");
        final AtomicInteger identityCalls = new AtomicInteger();
        final AtomicInteger valueCalls = new AtomicInteger();
        final Attribute<TestTrees.Node, Integer> identity = Attribute.of(
                "identity", node -> identityCalls.incrementAndGet());
        final Attribute<TestTrees.Node, Integer> value = Attribute.byValue(
                "value", node -> valueCalls.incrementAndGet());

        identity.get(first);
        identity.get(second);
        value.get(first);
        value.get(second);

        assertAll(
                () -> assertThat(identityCalls).hasValue(2),
                () -> assertThat(valueCalls).hasValue(1),
                () -> assertThat(identity.isComputed(first)).isTrue(),
                () -> assertThat(identity.isComputed(second)).isTrue(),
                () -> assertThat(value.isComputed(second)).isTrue(),
                () -> assertThat(identity).hasToString("Attribute[name=identity, kind=SYNTHESIZED, computed=2]"),
                () -> assertThat(value).hasToString("Attribute[name=value, kind=VALUE, computed=1]"));
    }

    @Test
    @DisplayName("a direct self-dependency reports AN0310 and leaves no cached value")
    void directSelfDependencyReportsCycle() {
        final TestTrees.Node node = TestTrees.leaf("n");
        final AtomicReference<Attribute<TestTrees.Node, Integer>> reference = new AtomicReference<>();
        final Attribute<TestTrees.Node, Integer> attribute = Attribute.of(
                "depth", current -> reference.get().get(current));
        reference.set(attribute);

        final AttributeCycleException failure = org.junit.jupiter.api.Assertions.assertThrows(
                AttributeCycleException.class, () -> attribute.get(node));

        assertAll(
                () -> assertThat(failure.code()).isSameAs(TreeCodes.ATTRIBUTE_CYCLE),
                () -> assertThat(failure.chain()).containsExactly(node, node),
                () -> assertThat(failure.iterations()).isZero(),
                () -> assertThat(failure.nonConvergent()).isFalse(),
                () -> assertThat(failure.getMessage())
                        .isEqualTo("attribute `depth` depends on itself: Node#0 -> Node#0"),
                () -> assertThat(attribute.isComputed(node)).isFalse(),
                () -> assertThat(attribute).hasToString("Attribute[name=depth, kind=SYNTHESIZED, computed=0]"));
    }

    @Test
    @DisplayName("a value-keyed cycle retains the equal repeated instance in its chain")
    void valueKeyedCycleRetainsRepeatedInstance() {
        final TestTrees.Node first = TestTrees.leaf("same");
        final TestTrees.Node repeated = TestTrees.leaf("same");
        final AtomicReference<Attribute<TestTrees.Node, Integer>> reference = new AtomicReference<>();
        final Attribute<TestTrees.Node, Integer> attribute = Attribute.byValue(
                "v", node -> reference.get().get(repeated));
        reference.set(attribute);

        final AttributeCycleException failure = org.junit.jupiter.api.Assertions.assertThrows(
                AttributeCycleException.class, () -> attribute.get(first));

        assertAll(
                () -> assertThat(failure.chain()).hasSize(2),
                () -> assertThat(failure.chain().getFirst()).isSameAs(first),
                () -> assertThat(failure.chain().getLast()).isSameAs(repeated),
                () -> assertThat(failure.getMessage())
                        .isEqualTo("attribute `v` depends on itself: Node#0 -> Node#0"));
    }

    @Test
    @DisplayName("a dependency cycle starts at the first repeated node and excludes outer work")
    void dependencyCycleStartsAtRepeatedNode() {
        final TestTrees.Node root = TestTrees.leaf("root");
        final TestTrees.Node first = TestTrees.leaf("first");
        final TestTrees.Node second = TestTrees.leaf("second");
        final TestTrees.Node third = TestTrees.leaf("third");
        final IdentityHashMap<TestTrees.Node, TestTrees.Node> next = new IdentityHashMap<>();
        next.put(root, first);
        next.put(first, second);
        next.put(second, third);
        next.put(third, first);
        final AtomicReference<Attribute<TestTrees.Node, Integer>> reference = new AtomicReference<>();
        final Attribute<TestTrees.Node, Integer> attribute = Attribute.of("cycle", node -> {
            final TestTrees.Node dependency = next.get(node);
            return dependency == null ? 1 : reference.get().get(dependency);
        });
        reference.set(attribute);

        final AttributeCycleException failure = org.junit.jupiter.api.Assertions.assertThrows(
                AttributeCycleException.class, () -> attribute.get(root));

        assertThat(failure.chain()).containsExactly(first, second, third, first);
    }

    @Test
    @DisplayName("a failed cycle does not poison later unrelated evaluation")
    void failedCycleLeavesAttributeUsable() {
        final TestTrees.Node cyclic = TestTrees.leaf("cyclic");
        final TestTrees.Node safe = TestTrees.leaf("safe");
        final AtomicReference<Attribute<TestTrees.Node, Integer>> reference = new AtomicReference<>();
        final Attribute<TestTrees.Node, Integer> attribute = Attribute.of(
                "mixed", node -> node.name().equals("cyclic") ? reference.get().get(node) : 7);
        reference.set(attribute);

        assertThatThrownBy(() -> attribute.get(cyclic)).isInstanceOf(AttributeCycleException.class);

        assertAll(
                () -> assertThat(attribute.get(safe)).isEqualTo(7),
                () -> assertThat(attribute.isComputed(safe)).isTrue(),
                () -> assertThat(attribute.isComputed(cyclic)).isFalse());
    }

    @Test
    @DisplayName("a null equation result names the attribute and runtime node class and is retried")
    void nullResultIsRejectedAndRetried() {
        final TestTrees.Node node = TestTrees.leaf("n");
        final AtomicInteger calls = new AtomicInteger();
        final Attribute<TestTrees.Node, Integer> attribute = Attribute.of("missing", current -> {
            calls.incrementAndGet();
            return null;
        });

        assertThatNullPointerException().isThrownBy(() -> attribute.get(node))
                .withMessage("attribute missing returned null for a node of type " + TestTrees.Node.class.getName());
        assertThatNullPointerException().isThrownBy(() -> attribute.get(node));

        assertAll(
                () -> assertThat(calls).hasValue(2),
                () -> assertThat(attribute.isComputed(node)).isFalse());
    }

    @Test
    @DisplayName("a user exception propagates unchanged and a later access retries")
    void userExceptionPropagatesAndRetries() {
        final TestTrees.Node node = TestTrees.leaf("n");
        final RuntimeException expected = new RuntimeException("user failure");
        final AtomicInteger calls = new AtomicInteger();
        final Attribute<TestTrees.Node, Integer> attribute = Attribute.of("retry", current -> {
            if (calls.incrementAndGet() == 1) {
                throw expected;
            }
            return 9;
        });

        assertThatThrownBy(() -> attribute.get(node)).isSameAs(expected);

        assertAll(
                () -> assertThat(attribute.get(node)).isEqualTo(9),
                () -> assertThat(calls).hasValue(2),
                () -> assertThat(attribute.isComputed(node)).isTrue());
    }

    @Test
    @DisplayName("reset clears values retries equations and leaves other attributes unchanged")
    void resetClearsOnlyItsOwnValues() {
        final TestTrees.Node node = TestTrees.leaf("n");
        final AtomicInteger firstCalls = new AtomicInteger();
        final AtomicInteger secondCalls = new AtomicInteger();
        final Attribute<TestTrees.Node, Integer> first = Attribute.of(
                "first", current -> firstCalls.incrementAndGet());
        final Attribute<TestTrees.Node, Integer> second = Attribute.of(
                "second", current -> secondCalls.incrementAndGet());
        first.get(node);
        second.get(node);

        first.reset();
        first.reset();

        assertAll(
                () -> assertThat(first.isComputed(node)).isFalse(),
                () -> assertThat(second.isComputed(node)).isTrue(),
                () -> assertThat(first).hasToString("Attribute[name=first, kind=SYNTHESIZED, computed=0]"),
                () -> assertThat(first.get(node)).isEqualTo(2),
                () -> assertThat(second.get(node)).isEqualTo(1),
                () -> assertThat(firstCalls).hasValue(2),
                () -> assertThat(secondCalls).hasValue(1));
    }

    @Test
    @DisplayName("reset from inside an equation is rejected without poisoning the attribute")
    void resetDuringEvaluationIsRejected() {
        final TestTrees.Node node = TestTrees.leaf("n");
        final AtomicReference<Attribute<TestTrees.Node, Integer>> reference = new AtomicReference<>();
        final Attribute<TestTrees.Node, Integer> attribute = Attribute.of("active", current -> {
            reference.get().reset();
            return 1;
        });
        reference.set(attribute);

        assertThatIllegalStateException().isThrownBy(() -> attribute.get(node))
                .withMessage("attribute active cannot be reset while it is evaluating");

        assertThat(attribute.isComputed(node)).isFalse();
    }

    @Test
    @DisplayName("ordinary factories validate names callbacks and node arguments")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void validatesOrdinaryArguments() {
        final Attribute<Object, Integer> attribute = Attribute.of("valid", node -> 1);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Attribute.<Object, Integer>of(null, node -> 1)).withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Attribute.<Object, Integer>of("a", null)).withMessage("equation"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Attribute.<Object, Integer>byValue("a", null)).withMessage("equation"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> Attribute.of(" \t", node -> 1))
                        .withMessage("attribute name must not be blank"),
                () -> assertThatNullPointerException().isThrownBy(() -> attribute.get(null)).withMessage("node"),
                () -> assertThatNullPointerException().isThrownBy(() -> attribute.apply(null)).withMessage("node"),
                () -> assertThatNullPointerException().isThrownBy(() -> attribute.isComputed(null))
                        .withMessage("node"));
    }

    @Test
    @DisplayName("all four factories reject every null callback or value")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void validatesAllFactoryArguments() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Attribute.<Object, Integer>circular(null, 0, (self, node) -> 0))
                        .withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Attribute.<Object, Integer>circular("a", null, (self, node) -> 0))
                        .withMessage("bottom"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Attribute.<Object, Integer>circular("a", 0, null))
                        .withMessage("equation"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Attribute.<Object, Integer>inherited(null, node -> null, node -> 0,
                                (parent, child) -> parent))
                        .withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Attribute.<Object, Integer>inherited("a", null, node -> 0,
                                (parent, child) -> parent))
                        .withMessage("parent"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Attribute.<Object, Integer>inherited("a", node -> null, null,
                                (parent, child) -> parent))
                        .withMessage("atRoot"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Attribute.<Object, Integer>inherited("a", node -> null, node -> 0, null))
                        .withMessage("fromParent"));
    }

    @Test
    @DisplayName("toString remains bounded after several computed nodes")
    void toStringReportsOnlyScalarState() {
        final Attribute<TestTrees.Node, Integer> attribute = Attribute.of("depth", node -> 1);
        final List<TestTrees.Node> nodes = List.of(
                TestTrees.leaf("a"), TestTrees.leaf("b"), TestTrees.leaf("c"));
        nodes.forEach(attribute::get);

        assertThat(attribute).hasToString("Attribute[name=depth, kind=SYNTHESIZED, computed=3]");
    }
}
