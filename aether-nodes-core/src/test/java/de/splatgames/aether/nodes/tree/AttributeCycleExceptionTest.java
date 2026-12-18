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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies structured attribute-cycle failures and bounded chain rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AttributeCycleExceptionTest {

    @Test
    @DisplayName("cycle failures retain an unmodifiable dependency chain and matching diagnostic")
    void cycleFailureRetainsChainAndDiagnostic() {
        final TestTrees.Node node = TestTrees.leaf("n");
        final AttributeCycleException exception = AttributeCycleException.cycle(
                "depth", List.of(node, node), true);
        final Diagnostic diagnostic = exception.toDiagnostic();

        assertAll(
                () -> assertThat(exception.attributeName()).isEqualTo("depth"),
                () -> assertThat(exception.chain()).containsExactly(node, node),
                () -> assertThatThrownBy(() -> exception.chain().add(new Object()))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThat(exception.nonConvergent()).isFalse(),
                () -> assertThat(exception.iterations()).isZero(),
                () -> assertThat(exception.code()).isSameAs(TreeCodes.ATTRIBUTE_CYCLE),
                () -> assertThat(exception.getMessage())
                        .isEqualTo("attribute `depth` depends on itself: Node#0 -> Node#0"),
                () -> assertThat(diagnostic.severity()).isSameAs(Severity.ERROR),
                () -> assertThat(diagnostic.code()).isSameAs(TreeCodes.ATTRIBUTE_CYCLE),
                () -> assertThat(diagnostic.labels()).isEmpty(),
                () -> assertThat(diagnostic.message().toPlainString()).isEqualTo(exception.getMessage()));
    }

    @Test
    @DisplayName("non-convergence failures retain the driver and exhausted iteration count")
    void nonConvergenceFailureRetainsDriverAndCount() {
        final Object driver = new Object();
        final AttributeCycleException exception = AttributeCycleException.notConverged("counter", driver, 200);
        final Diagnostic diagnostic = exception.toDiagnostic();

        assertAll(
                () -> assertThat(exception.attributeName()).isEqualTo("counter"),
                () -> assertThat(exception.chain()).containsExactly(driver),
                () -> assertThat(exception.nonConvergent()).isTrue(),
                () -> assertThat(exception.iterations()).isEqualTo(200),
                () -> assertThat(exception.code()).isSameAs(TreeCodes.ATTRIBUTE_NOT_CONVERGED),
                () -> assertThat(exception.getMessage())
                        .isEqualTo("circular attribute `counter` did not converge after 200 iterations"),
                () -> assertThat(diagnostic.severity()).isSameAs(Severity.ERROR),
                () -> assertThat(diagnostic.labels()).isEmpty(),
                () -> assertThat(diagnostic.message().toPlainString()).isEqualTo(exception.getMessage()));
    }

    @Test
    @DisplayName("deserialized failures retain a non-null empty chain when nodes are not serialized")
    void deserializedFailuresRetainAnEmptyChain() throws IOException, ClassNotFoundException {
        final AttributeCycleException exception = AttributeCycleException.cycle(
                "depth", List.of("node", "node"), true);
        final byte[] serialized;
        try (ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                ObjectOutputStream output = new ObjectOutputStream(bytes)) {
            output.writeObject(exception);
            serialized = bytes.toByteArray();
        }

        final AttributeCycleException restored;
        try (ObjectInputStream input = new ObjectInputStream(new ByteArrayInputStream(serialized))) {
            restored = (AttributeCycleException) input.readObject();
        }

        assertThat(restored.chain()).isEmpty();
    }

    @Test
    @DisplayName("dependency chains use final-field publication")
    void chainUsesFinalFieldPublication() throws NoSuchFieldException {
        final Field chain = AttributeCycleException.class.getDeclaredField("chain");

        assertThat(Modifier.isFinal(chain.getModifiers())).isTrue();
    }

    @Test
    @DisplayName("chain rendering labels first occurrences under identity and value keying")
    void chainRenderingUsesTheSelectedKeyRelation() {
        final TestTrees.Node first = TestTrees.leaf("same");
        final TestTrees.Node equal = TestTrees.leaf("same");
        final TestTrees.Node other = TestTrees.leaf("other");

        assertAll(
                () -> assertThat(AttributeCycleException.renderChain(List.of(first), true))
                        .isEqualTo("Node#0"),
                () -> assertThat(AttributeCycleException.renderChain(List.of(first, first), true))
                        .isEqualTo("Node#0 -> Node#0"),
                () -> assertThat(AttributeCycleException.renderChain(List.of(first, other, first), true))
                        .isEqualTo("Node#0 -> Node#1 -> Node#0"),
                () -> assertThat(AttributeCycleException.renderChain(List.of(first, equal), true))
                        .isEqualTo("Node#0 -> Node#1"),
                () -> assertThat(AttributeCycleException.renderChain(List.of(first, equal), false))
                        .isEqualTo("Node#0 -> Node#0"));
    }

    @Test
    @DisplayName("chain rendering keeps the last thirty-two elements with global numbering")
    void chainRenderingIsBounded() {
        final List<TestTrees.Node> chain = new ArrayList<>();
        for (int index = 0; index < 40; index++) {
            chain.add(TestTrees.leaf(Integer.toString(index)));
        }

        assertThat(AttributeCycleException.renderChain(chain, true)).isEqualTo(
                "... (8 more) -> Node#8 -> Node#9 -> Node#10 -> Node#11 -> Node#12 -> Node#13 -> Node#14"
                        + " -> Node#15 -> Node#16 -> Node#17 -> Node#18 -> Node#19 -> Node#20 -> Node#21"
                        + " -> Node#22 -> Node#23 -> Node#24 -> Node#25 -> Node#26 -> Node#27 -> Node#28"
                        + " -> Node#29 -> Node#30 -> Node#31 -> Node#32 -> Node#33 -> Node#34 -> Node#35"
                        + " -> Node#36 -> Node#37 -> Node#38 -> Node#39");
    }

    @Test
    @DisplayName("anonymous chain elements use their binary class name without calling toString")
    void anonymousElementsUseBinaryClassName() {
        final Object anonymous = new Object() {
            /*
             * Fails if rendering touches the object representation. Methods of local and anonymous classes cannot
             * carry JavaDoc according to javac's documentation model.
             */
            @SuppressWarnings("RequireJavadocPresent")
            @NotNull
            @Override
            public String toString() {
                throw new AssertionError("node toString must not be called");
            }
        };

        final String rendered = AttributeCycleException.renderChain(List.of(anonymous), true);

        assertAll(
                () -> assertThat(rendered).startsWith(AttributeCycleExceptionTest.class.getName() + "$"),
                () -> assertThat(rendered).endsWith("#0"));
    }

    @Test
    @DisplayName("exception factories reject invalid arguments")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void factoriesRejectInvalidArguments() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> AttributeCycleException.cycle(null, List.of(), true))
                        .withMessage("attributeName"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> AttributeCycleException.cycle("a", null, true))
                        .withMessage("chain"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> AttributeCycleException.cycle(
                                "a", java.util.Arrays.asList(new Object(), null), true))
                        .withMessage("chain element"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> AttributeCycleException.notConverged("a", null, 1))
                        .withMessage("driverNode"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> AttributeCycleException.notConverged("a", new Object(), 0))
                        .withMessage("iterations 0 is outside 1..1000000"));
    }
}
