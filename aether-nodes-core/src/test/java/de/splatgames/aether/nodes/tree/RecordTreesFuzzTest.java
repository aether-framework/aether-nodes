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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Fuzzes cross-operation invariants over bounded acyclic record-node graphs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RecordTreesFuzzTest {

    @FuzzTest
    @DisplayName("record tree helpers preserve identity, structure, hashes and deterministic dumps")
    void recordTreeInvariants(@NotNull final FuzzedDataProvider data) {
        final RecordFixtures.Expr root = generate(data);
        final RecordTrees<RecordFixtures.Expr> trees = RecordFixtures.TREES;
        final RecordFixtures.Expr identity = trees.rewriter().bottomUp(root, Strategy.identity());
        if (!sameIdentity(identity, root)) {
            throw new AssertionError("identity rewrite changed the root");
        }

        final String firstDump = trees.dump(root);
        final String secondDump = trees.dump(root);
        if (!firstDump.equals(secondDump)) {
            throw new AssertionError("repeated dumps differ");
        }
        final RecordFixtures.Expr unshared = trees.unshare(root);
        if (!firstDump.equals(trees.dump(unshared))) {
            throw new AssertionError("unsharing changed the dump");
        }

        final RecordFixtures.Expr deepCopy = trees.rewriter().bottomUp(root, node -> trees.copy(node));
        if (!trees.equal(root, deepCopy)) {
            throw new AssertionError("deep copy is not structurally equal");
        }
        if (trees.hash(root) != trees.hash(deepCopy)) {
            throw new AssertionError("equal deep copy has a different hash");
        }

        final int independentCount = occurrenceCount(trees, root);
        if (trees.traversal().size(root) != independentCount) {
            throw new AssertionError("traversal size differs from independent occurrence count");
        }
        for (final RecordFixtures.Expr node : trees.traversal().preorder(root)) {
            final List<? extends RecordFixtures.Expr> children = trees.children(node);
            if (!sameIdentity(trees.withChildren(node, children), node)) {
                throw new AssertionError("identity child replacement rebuilt a node");
            }
        }
    }

    /**
     * Builds a bounded acyclic graph whose children always refer to earlier generated nodes.
     *
     * @param data the fuzz byte provider
     * @return the last generated node as root
     */
    @NotNull
    private static RecordFixtures.Expr generate(@NotNull final FuzzedDataProvider data) {
        final int count = data.consumeInt(1, 12);
        final List<RecordFixtures.Expr> nodes = new ArrayList<>(count);
        nodes.add(new RecordFixtures.Num(data.consumeInt(-100, 100)));
        for (int index = 1; index < count; index++) {
            final RecordFixtures.Expr first = nodes.get(data.consumeInt(0, nodes.size() - 1));
            final RecordFixtures.Expr second = nodes.get(data.consumeInt(0, nodes.size() - 1));
            final RecordFixtures.Expr node = switch (data.consumeInt(0, 4)) {
                case 0 -> new RecordFixtures.Num(data.consumeInt(-100, 100));
                case 1 -> new RecordFixtures.Neg(data.consumeBoolean() ? first : null);
                case 2 -> new RecordFixtures.Add(first, second);
                case 3 -> new RecordFixtures.Mul(first, second);
                default -> new RecordFixtures.Call(
                        data.consumeAsciiString(8),
                        data.consumeBoolean() ? List.of(first) : List.of(first, second),
                        data.consumeBoolean() ? Optional.of(second) : Optional.empty(),
                        data.consumeBoolean()
                                ? new RecordFixtures.Expr[]{first}
                                : new RecordFixtures.Expr[]{first, second},
                        data.consumeBoolean() ? RecordFixtures.Op.PLUS : RecordFixtures.Op.MINUS);
            };
            nodes.add(node);
        }
        return nodes.getLast();
    }

    /**
     * Counts child occurrences with a separate explicit stack.
     *
     * @param trees the record shape
     * @param root the generated root
     * @return the occurrence count including the root
     */
    private static int occurrenceCount(@NotNull final RecordTrees<RecordFixtures.Expr> trees,
            @NotNull final RecordFixtures.Expr root) {
        final ArrayDeque<RecordFixtures.Expr> pending = new ArrayDeque<>();
        pending.push(root);
        int result = 0;
        while (!pending.isEmpty()) {
            final RecordFixtures.Expr node = pending.pop();
            result++;
            final List<? extends RecordFixtures.Expr> children = trees.children(node);
            for (int index = children.size() - 1; index >= 0; index--) {
                pending.push(children.get(index));
            }
        }
        return result;
    }

    /**
     * Compares node references by identity.
     *
     * @param first the first node
     * @param second the second node
     * @return {@code true} only for the same object
     */
    @SuppressWarnings("ReferenceEquality")
    private static boolean sameIdentity(@NotNull final RecordFixtures.Expr first,
            @NotNull final RecordFixtures.Expr second) {
        return first == second;
    }
}
