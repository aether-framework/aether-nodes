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

import org.jetbrains.annotations.Debug;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.net.URI;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Objects;

/**
 * Groups an ordered immutable list of runner-agnostic test nodes under one display name.
 *
 * <p>The child list is copied defensively and may be empty. Structural equality and hashing are iterative, preserving
 * record-compatible component semantics without overflowing the Java stack for deeply nested test trees. The bounded
 * string rendering reports only the child count.
 *
 * <h2>Thread safety</h2>
 * Group structure is immutable and thread-safe. Callbacks reachable through child cases remain responsible for their
 * captured state.
 *
 * @param name non-blank display name
 * @param source optional navigable source URI
 * @param children ordered child nodes, copied defensively
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TestCase
 */
@Debug.Renderer(text = "name()", childrenArray = "children().toArray()", hasChildren = "!children().isEmpty()")
public record TestGroup(@NotNull String name,
        @Nullable URI source,
        @NotNull @Unmodifiable List<TestNode> children) implements TestNode {

    /**
     * Validates the name and freezes the child sequence.
     *
     * @throws NullPointerException if {@code name}, {@code children}, or a child is {@code null}
     * @throws IllegalArgumentException if {@code name} is blank according to {@link String#isBlank()}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public TestGroup {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(children, "children");
        if (name.isBlank()) {
            throw new IllegalArgumentException("test name must not be blank");
        }
        children = List.copyOf(children);
    }

    /**
     * Compares complete test-tree structure without recursive calls for nested groups.
     *
     * <p>Cases retain their record equality, including callback equality; group names, sources and child order must all
     * match.
     *
     * @param other candidate value
     * @return {@code true} when the complete node structures are equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof final TestGroup otherGroup)) {
            return false;
        }
        final ArrayDeque<NodePair> pending = new ArrayDeque<>();
        pending.push(new NodePair(this, otherGroup));
        while (!pending.isEmpty()) {
            final NodePair pair = pending.pop();
            final TestNode left = pair.left();
            final TestNode right = pair.right();
            if (left instanceof final TestCase leftCase && right instanceof final TestCase rightCase) {
                if (!leftCase.equals(rightCase)) {
                    return false;
                }
            } else if (left instanceof final TestGroup leftGroup && right instanceof final TestGroup rightGroup) {
                if (!leftGroup.name().equals(rightGroup.name())
                        || !Objects.equals(leftGroup.source(), rightGroup.source())
                        || leftGroup.children().size() != rightGroup.children().size()) {
                    return false;
                }
                for (int index = leftGroup.children().size() - 1; index >= 0; index--) {
                    pending.push(new NodePair(leftGroup.children().get(index), rightGroup.children().get(index)));
                }
            } else {
                return false;
            }
        }
        return true;
    }

    /**
     * Computes record-compatible structural hashing by iterative post-order traversal.
     *
     * @return hash derived from name, source and ordered child hashes
     */
    @Override
    public int hashCode() {
        final ArrayDeque<HashTask> tasks = new ArrayDeque<>();
        final ArrayDeque<Integer> values = new ArrayDeque<>();
        tasks.push(new HashTask(this, false));
        while (!tasks.isEmpty()) {
            final HashTask task = tasks.pop();
            if (task.node() instanceof final TestCase testCase) {
                values.push(testCase.hashCode());
            } else {
                final TestGroup group = (TestGroup) task.node();
                if (!task.expanded()) {
                    tasks.push(new HashTask(group, true));
                    for (final TestNode child : group.children()) {
                        tasks.push(new HashTask(child, false));
                    }
                } else {
                    int childrenHash = 1;
                    for (int index = 0; index < group.children().size(); index++) {
                        childrenHash = 31 * childrenHash + values.pop();
                    }
                    final int groupHash = 31 * (31 * group.name().hashCode() + Objects.hashCode(group.source()))
                            + childrenHash;
                    values.push(groupHash);
                }
            }
        }
        return values.pop();
    }

    /**
     * Renders identity, source and child count without recursively rendering descendants.
     *
     * @return bounded group rendering
     */
    @Override
    @NotNull
    public String toString() {
        return "TestGroup[name=" + this.name + ", source=" + this.source + ", children=" + this.children.size() + ']';
    }

    /**
     * Pairs corresponding nodes during iterative equality.
     *
     * @param left node from the first tree
     * @param right node from the second tree
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record NodePair(@NotNull TestNode left, @NotNull TestNode right) {
    }

    /**
     * Marks whether a node's children have already been scheduled for post-order hashing.
     *
     * @param node node to hash
     * @param expanded whether all child tasks were pushed
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record HashTask(@NotNull TestNode node, boolean expanded) {
    }
}
