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

package de.splatgames.aether.nodes.testkit;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies test-group validation, defensive copying and iterative structural operations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TestGroupTest {

    /**
     * Stable callback used by all structural test leaves.
     */
    private static final TestBody BODY = () -> {
    };

    @Test
    @DisplayName("a test group rejects null and blank components")
    void validatesComponents() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new TestGroup(null, null, List.of()).toString())
                        .withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new TestGroup("g", null, null).toString())
                        .withMessage("children"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new TestGroup(
                                "g",
                                null,
                                java.util.Arrays.asList((TestNode) null)).toString()),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new TestGroup(" ", null, List.of()))
                        .withMessage("test name must not be blank"));
    }

    @Test
    @DisplayName("children are copied defensively and exposed as an unmodifiable list")
    void childrenAreFrozen() {
        final List<TestNode> source = new ArrayList<>();
        source.add(new TestCase("a", null, BODY));
        final TestGroup group = new TestGroup("g", null, source);
        source.add(new TestCase("b", null, BODY));

        assertAll(
                () -> assertThat(group.children()).extracting(TestNode::name).containsExactly("a"),
                () -> assertThat(catchThrowable(() -> group.children().add(new TestCase("c", null, BODY))))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("equality and hashing preserve complete ordered structure")
    void structuralEquality() {
        final TestGroup first = new TestGroup(
                "g",
                URI.create("file:///x"),
                List.of(new TestCase("a", null, BODY), new TestGroup("nested", null, List.of())));
        final TestGroup equal = new TestGroup(
                "g",
                URI.create("file:///x"),
                List.of(new TestCase("a", null, BODY), new TestGroup("nested", null, List.of())));
        final TestGroup reordered = new TestGroup(
                "g",
                URI.create("file:///x"),
                List.of(new TestGroup("nested", null, List.of()), new TestCase("a", null, BODY)));

        assertAll(
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(first).isNotEqualTo(reordered),
                () -> assertThat(first).isNotEqualTo(new TestCase("g", null, BODY)));
    }

    @Test
    @DisplayName("toString reports only the child count")
    void boundedToString() {
        final TestGroup group = new TestGroup(
                "g",
                URI.create("file:///x"),
                List.of(new TestCase("a", null, BODY), new TestCase("b", null, BODY)));

        assertThat(group.toString()).isEqualTo("TestGroup[name=g, source=file:///x, children=2]");
    }

    @Test
    @DisplayName("one hundred thousand nested groups compare, hash and render without recursive overflow")
    void deepTreesAreIterative() {
        final TestGroup first = chain(100_000);
        final TestGroup second = chain(100_000);

        assertAll(
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(first.hashCode()).isEqualTo(second.hashCode()),
                () -> assertThat(first.toString()).isEqualTo("TestGroup[name=g99999, source=null, children=1]"));
    }

    /**
     * Builds a deeply nested single-child chain without recursive test setup.
     *
     * @param depth number of enclosing groups
     * @return root group
     */
    @NotNull
    private static TestGroup chain(final int depth) {
        final TestNode[] current = {new TestCase("leaf", null, BODY)};
        for (int index = 0; index < depth; index++) {
            current[0] = new TestGroup("g" + index, null, List.of(current[0]));
        }
        return (TestGroup) current[0];
    }
}
