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
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Objects;

/**
 * Implements stack-safe structural operations shared by recursive structured nodes.
 *
 * <p>The recursive records cannot use generated equality, hashing or text because a valid deeply nested CFG can exceed
 * the Java call stack. All tree work here uses explicit heap stacks; bounded leaf formatting avoids rendering complete
 * target or move lists.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class StructureNodes {

    /**
     * Number of flat list entries retained in bounded text.
     */
    private static final int TEXT_ENTRY_LIMIT = 8;

    /**
     * Prevents construction of the static helper.
     */
    private StructureNodes() {
    }

    /**
     * Returns children in tree order for the shared shape.
     *
     * @param node the node to inspect
     * @return its immutable ordered child list
     * @throws NullPointerException if {@code node} is {@code null}
     */
    @NotNull
    @Unmodifiable
    static List<? extends StructuredNode> children(@NotNull final StructuredNode node) {
        Objects.requireNonNull(node, "node");
        return switch (node) {
            case StructuredNode.Sequence(final List<StructuredNode> children) -> children;
            case StructuredNode.Block(_, final StructuredNode body) -> List.of(body);
            case StructuredNode.Loop(_, final StructuredNode body) -> List.of(body);
            case StructuredNode.If(_, final StructuredNode whenTrue, final StructuredNode whenFalse) ->
                    List.of(whenTrue, whenFalse);
            case StructuredNode.Switch _, StructuredNode.Actions _, StructuredNode.Branch _,
                 StructuredNode.Return _, StructuredNode.Unreachable _, StructuredNode.Moves _,
                 StructuredNode.SetDispatch _ -> List.of();
        };
    }

    /**
     * Compares two complete node trees by an explicit lockstep stack.
     *
     * @param root the non-null left root
     * @param other the candidate right root
     * @return {@code true} when both tree serializations are identical
     */
    @SuppressWarnings("ReferenceEquality")
    static boolean equalsTree(@NotNull final StructuredNode root, @Nullable final Object other) {
        if (root == other) {
            return true;
        }
        if (!(other instanceof StructuredNode rightRoot)) {
            return false;
        }
        final ArrayDeque<StructuredNode> left = new ArrayDeque<>();
        final ArrayDeque<StructuredNode> right = new ArrayDeque<>();
        left.push(root);
        right.push(rightRoot);
        while (!left.isEmpty()) {
            final StructuredNode leftNode = left.pop();
            final StructuredNode rightNode = right.pop();
            if (leftNode == rightNode) {
                continue;
            }
            if (leftNode.getClass() != rightNode.getClass()) {
                return false;
            }
            switch (leftNode) {
                case StructuredNode.Sequence(final List<StructuredNode> leftChildren) -> {
                    final List<StructuredNode> rightChildren =
                            ((StructuredNode.Sequence) rightNode).children();
                    if (leftChildren.size() != rightChildren.size()) {
                        return false;
                    }
                    for (int index = leftChildren.size() - 1; index >= 0; index--) {
                        left.push(leftChildren.get(index));
                        right.push(rightChildren.get(index));
                    }
                }
                case StructuredNode.Block(final LabelId leftLabel, final StructuredNode leftBody) -> {
                    final StructuredNode.Block rightBlock = (StructuredNode.Block) rightNode;
                    if (!leftLabel.equals(rightBlock.label())) {
                        return false;
                    }
                    left.push(leftBody);
                    right.push(rightBlock.body());
                }
                case StructuredNode.Loop(final LabelId leftLabel, final StructuredNode leftBody) -> {
                    final StructuredNode.Loop rightLoop = (StructuredNode.Loop) rightNode;
                    if (!leftLabel.equals(rightLoop.label())) {
                        return false;
                    }
                    left.push(leftBody);
                    right.push(rightLoop.body());
                }
                case StructuredNode.If(final de.splatgames.aether.nodes.ir.cfg.BlockId leftBlock,
                        final StructuredNode leftTrue,
                        final StructuredNode leftFalse) -> {
                    final StructuredNode.If rightIf = (StructuredNode.If) rightNode;
                    if (!leftBlock.equals(rightIf.block())) {
                        return false;
                    }
                    left.push(leftFalse);
                    right.push(rightIf.whenFalse());
                    left.push(leftTrue);
                    right.push(rightIf.whenTrue());
                }
                case StructuredNode.Switch _, StructuredNode.Actions _, StructuredNode.Branch _,
                     StructuredNode.Return _, StructuredNode.Unreachable _, StructuredNode.Moves _,
                     StructuredNode.SetDispatch _ -> {
                    if (!leftNode.equals(rightNode)) {
                        return false;
                    }
                }
            }
        }
        return right.isEmpty();
    }

    /**
     * Hashes a complete tree as a pre-order serialization with node kinds, scalars and child counts.
     *
     * @param root the non-null tree root
     * @return a structural hash consistent with {@link #equalsTree(StructuredNode, Object)}
     */
    static int hashTree(@NotNull final StructuredNode root) {
        final ArrayDeque<StructuredNode> stack = new ArrayDeque<>();
        stack.push(root);
        int hash = 1;
        while (!stack.isEmpty()) {
            final StructuredNode node = stack.pop();
            hash = 31 * hash + kind(node);
            switch (node) {
                case StructuredNode.Sequence(final List<StructuredNode> children) -> {
                    hash = 31 * hash + children.size();
                    for (int index = children.size() - 1; index >= 0; index--) {
                        stack.push(children.get(index));
                    }
                }
                case StructuredNode.Block(final LabelId label, final StructuredNode body) -> {
                    hash = 31 * hash + label.hashCode();
                    hash = 31 * hash + 1;
                    stack.push(body);
                }
                case StructuredNode.Loop(final LabelId label, final StructuredNode body) -> {
                    hash = 31 * hash + label.hashCode();
                    hash = 31 * hash + 1;
                    stack.push(body);
                }
                case StructuredNode.If(final de.splatgames.aether.nodes.ir.cfg.BlockId block,
                        final StructuredNode whenTrue,
                        final StructuredNode whenFalse) -> {
                    hash = 31 * hash + block.hashCode();
                    hash = 31 * hash + 2;
                    stack.push(whenFalse);
                    stack.push(whenTrue);
                }
                case StructuredNode.Switch switchNode -> {
                    hash = 31 * hash + Objects.hashCode(switchNode.block());
                    hash = 31 * hash + switchNode.targets().hashCode();
                    hash = 31 * hash + switchNode.defaultTarget().hashCode();
                }
                case StructuredNode.Actions actions -> hash = 31 * hash + actions.block().hashCode();
                case StructuredNode.Branch branch -> hash = 31 * hash + branch.target().hashCode();
                case StructuredNode.Return returnNode -> hash = 31 * hash + returnNode.block().hashCode();
                case StructuredNode.Unreachable _ -> hash = 31 * hash;
                case StructuredNode.Moves moves -> hash = 31 * hash + moves.moves().hashCode();
                case StructuredNode.SetDispatch set -> {
                    hash = 31 * hash + set.local().hashCode();
                    hash = 31 * hash + set.index();
                }
            }
        }
        return hash;
    }

    /**
     * Assigns a stable non-zero tag to each frozen node kind.
     *
     * @param node the node whose kind is encoded
     * @return an integer in {@code [1, 11]}
     */
    private static int kind(@NotNull final StructuredNode node) {
        return switch (node) {
            case StructuredNode.Sequence _ -> 1;
            case StructuredNode.Block _ -> 2;
            case StructuredNode.Loop _ -> 3;
            case StructuredNode.If _ -> 4;
            case StructuredNode.Switch _ -> 5;
            case StructuredNode.Actions _ -> 6;
            case StructuredNode.Branch _ -> 7;
            case StructuredNode.Return _ -> 8;
            case StructuredNode.Unreachable _ -> 9;
            case StructuredNode.Moves _ -> 10;
            case StructuredNode.SetDispatch _ -> 11;
        };
    }

    /**
     * Formats a sequence without its child values.
     *
     * @param node the sequence to summarize
     * @return a bounded one-line summary
     */
    @NotNull
    static String sequenceText(@NotNull final StructuredNode.Sequence node) {
        return "Sequence[children=" + node.children().size() + "]";
    }

    /**
     * Formats a block without its body.
     *
     * @param node the block to summarize
     * @return a bounded one-line summary
     */
    @NotNull
    static String blockText(@NotNull final StructuredNode.Block node) {
        return "Block[label=" + node.label() + "]";
    }

    /**
     * Formats a loop without its body.
     *
     * @param node the loop to summarize
     * @return a bounded one-line summary
     */
    @NotNull
    static String loopText(@NotNull final StructuredNode.Loop node) {
        return "Loop[label=" + node.label() + "]";
    }

    /**
     * Formats a conditional without either arm.
     *
     * @param node the conditional to summarize
     * @return a bounded one-line summary
     */
    @NotNull
    static String ifText(@NotNull final StructuredNode.If node) {
        return "If[block=" + node.block() + "]";
    }

    /**
     * Formats a switch with at most eight targets.
     *
     * @param node the switch to summarize
     * @return a bounded one-line summary
     */
    @NotNull
    static String switchText(@NotNull final StructuredNode.Switch node) {
        final StringBuilder text = new StringBuilder("Switch[block=")
                .append(node.block() == null ? "dispatch" : node.block())
                .append(", targets=");
        appendBounded(text, node.targets());
        return text.append(", default=").append(node.defaultTarget()).append(']').toString();
    }

    /**
     * Formats moves with at most eight assignments.
     *
     * @param node the move node to summarize
     * @return a bounded one-line summary
     */
    @NotNull
    static String movesText(@NotNull final StructuredNode.Moves node) {
        final StringBuilder text = new StringBuilder("Moves[");
        final List<Move> moves = node.moves();
        final int shown = Math.min(moves.size(), TEXT_ENTRY_LIMIT);
        for (int index = 0; index < shown; index++) {
            if (index != 0) {
                text.append(", ");
            }
            final Move move = moves.get(index);
            text.append(move.target()).append(" <- ").append(move.source());
        }
        if (shown < moves.size()) {
            if (shown != 0) {
                text.append(", ");
            }
            text.append("...");
        }
        return text.append(']').toString();
    }

    /**
     * Appends an abbreviated list using element text.
     *
     * @param text the destination builder
     * @param values the flat values to abbreviate
     */
    private static void appendBounded(@NotNull final StringBuilder text,
            @NotNull final List<?> values) {
        text.append('[');
        final int shown = Math.min(values.size(), TEXT_ENTRY_LIMIT);
        for (int index = 0; index < shown; index++) {
            if (index != 0) {
                text.append(", ");
            }
            text.append(values.get(index));
        }
        if (shown < values.size()) {
            if (shown != 0) {
                text.append(", ");
            }
            text.append("...");
        }
        text.append(']');
    }
}
