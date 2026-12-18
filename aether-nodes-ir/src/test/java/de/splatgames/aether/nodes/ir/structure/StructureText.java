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

package de.splatgames.aether.nodes.ir.structure;

import org.jetbrains.annotations.NotNull;

import java.util.ArrayDeque;
import java.util.List;

/**
 * Prints deterministic one-node-per-line structure text for literal fixture expectations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class StructureText {

    /**
     * Prevents construction of the printer utility.
     */
    private StructureText() {
    }

    /**
     * Prints a complete tree iteratively with two spaces per child depth.
     *
     * @param root the tree root
     * @return text ending with a newline
     */
    @NotNull
    static String print(@NotNull final StructuredNode root) {
        final StringBuilder text = new StringBuilder();
        final ArrayDeque<Item> stack = new ArrayDeque<>();
        stack.push(new Item(root, 0));
        while (!stack.isEmpty()) {
            final Item item = stack.pop();
            text.append("  ".repeat(item.depth));
            final List<? extends StructuredNode> children = StructuredFunction.shape().children(item.node);
            switch (item.node) {
                case StructuredNode.Sequence sequence -> text.append("sequence ").append(sequence.children().size());
                case StructuredNode.Block block -> text.append("block ").append(block.label());
                case StructuredNode.Loop loop -> text.append("loop ").append(loop.label());
                case StructuredNode.If conditional -> text.append("if ").append(conditional.block());
                case StructuredNode.Switch switchNode -> text.append("switch ")
                        .append(switchNode.block() == null ? "dispatch" : switchNode.block())
                        .append(' ').append(switchNode.targets());
                case StructuredNode.Actions actions -> text.append("actions ").append(actions.block());
                case StructuredNode.Branch branch -> text.append("branch ").append(branch.target());
                case StructuredNode.Return returnNode -> text.append("return ").append(returnNode.block());
                case StructuredNode.Unreachable _ -> text.append("unreachable");
                case StructuredNode.Moves moves -> text.append("moves ").append(moves.moves());
                case StructuredNode.SetDispatch set -> text.append("dispatch ")
                        .append(set.local()).append(" = ").append(set.index());
            }
            text.append('\n');
            for (int index = children.size() - 1; index >= 0; index--) {
                stack.push(new Item(children.get(index), item.depth + 1));
            }
        }
        return text.toString();
    }

    /**
     * Stores one pending print item.
     *
     * @param node the node to print
     * @param depth its indentation depth
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Item(@NotNull StructuredNode node, int depth) {
    }
}
