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

package de.splatgames.aether.nodes.combinator;

import de.splatgames.aether.nodes.kind.SyntaxKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Objects;

/**
 * Produces the bounded deterministic grammar notation with an explicit render-action stack.
 *
 * <p>References are rendered by name and receive separate definition lines, so recursive graphs terminate. Shared
 * non-reference nodes are expanded at each use as written; the cap stops exponentially expanding DAGs without first
 * materializing their complete text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class GrammarDescriber {

    /**
     * Maximum description prefix measured in UTF-16 units.
     */
    private static final int OUTPUT_LIMIT = 100_000;

    /**
     * Marker appended after a description exceeds the prefix cap.
     */
    @NotNull
    private static final String TRUNCATION_MARKER = "\n... (truncated)";

    /**
     * Context in which a choice needs parentheses.
     */
    private static final int CHOICE_OPERAND = 1;

    /**
     * Prevents utility-class construction.
     */
    private GrammarDescriber() {
        throw new AssertionError("no instances");
    }

    /**
     * Describes one immutable analyzed program.
     *
     * @param program the program to render
     * @return the bounded deterministic description
     * @throws NullPointerException if {@code program} is {@code null}
     */
    @NotNull
    static String describe(@NotNull final Program program) {
        Objects.requireNonNull(program, "program");
        final CappedBuilder output = new CappedBuilder();
        output.append("root = ");
        renderExpression(program, 0, output);
        output.append(" ;");
        for (int index = 0; index < program.size() && !output.truncated; index++) {
            if (program.node(index) instanceof Node.RefNode) {
                output.append("\n");
                output.append(program.referenceName(index));
                output.append(" = ");
                renderExpression(program, program.referenceDefinition(index), output);
                output.append(" ;");
            }
        }
        return output.finish();
    }

    /**
     * Expands one expression using actions rather than Java recursion.
     *
     * @param program the analyzed program
     * @param root the expression root index
     * @param output the capped destination
     */
    private static void renderExpression(@NotNull final Program program, final int root,
                                         @NotNull final CappedBuilder output) {
        final ArrayDeque<Action> actions = new ArrayDeque<>();
        actions.push(Action.node(root, 0));
        while (!actions.isEmpty() && !output.truncated) {
            final Action action = actions.pop();
            if (action.text != null) {
                output.append(action.text);
            } else {
                expand(program, action.nodeIndex, action.context, actions);
            }
        }
    }

    /**
     * Pushes one node's representation in reverse output order.
     *
     * @param program the analyzed program
     * @param nodeIndex the node index
     * @param context parent precedence context
     * @param actions the render-action stack
     */
    private static void expand(@NotNull final Program program, final int nodeIndex, final int context,
                               @NotNull final ArrayDeque<Action> actions) {
        final Node node = program.node(nodeIndex);
        switch (node) {
            case Node.TokenNode token -> actions.push(Action.text(kindLeaf(token.kind)));
            case Node.TextNode text -> actions.push(Action.text(kindLeaf(text.kind)));
            case Node.ContextualNode contextual -> actions.push(Action.text('`' + contextual.text + '`'));
            case Node.SucceedNode ignored -> actions.push(Action.text("empty"));
            case Node.CustomNode custom -> actions.push(Action.text(customLeaf(custom.first.toList())));
            case Node.RefNode ignored -> actions.push(Action.text(program.referenceName(nodeIndex)));
            case Node.MapNode map -> actions.push(Action.node(program.indexOf(map.inner), context));
            case Node.MarkNode mark -> actions.push(Action.node(program.indexOf(mark.inner), context));
            case Node.LabelNode label -> actions.push(Action.node(program.indexOf(label.inner), context));
            case Node.SequenceNode sequence -> {
                actions.push(Action.node(program.indexOf(sequence.right), CHOICE_OPERAND));
                actions.push(Action.text(" "));
                actions.push(Action.node(program.indexOf(sequence.left), CHOICE_OPERAND));
            }
            case Node.ChoiceNode choice -> pushChoice(program, choice, context, actions);
            case Node.ExpressionNode expression -> {
                actions.push(Action.text(")"));
                actions.push(Action.node(program.indexOf(expression.atom), 0));
                actions.push(Action.text("expression("));
            }
            case Node.BetweenNode between -> {
                actions.push(Action.node(program.indexOf(between.close), CHOICE_OPERAND));
                actions.push(Action.text(" "));
                actions.push(Action.node(program.indexOf(between.inner), CHOICE_OPERAND));
                actions.push(Action.text(" "));
                actions.push(Action.node(program.indexOf(between.open), CHOICE_OPERAND));
            }
            case Node.RepeatNode repeat -> {
                if (repeat.atLeastOne) {
                    actions.push(Action.text(" }+"));
                } else {
                    actions.push(Action.text(" }"));
                }
                actions.push(Action.node(program.indexOf(repeat.element), 0));
                actions.push(Action.text("{ "));
            }
            case Node.SeparatedNode separated -> {
                actions.push(Action.text(" ]"));
                if (separated.allowTrailing) {
                    actions.push(Action.text(" ]"));
                    actions.push(Action.node(program.indexOf(separated.separator), CHOICE_OPERAND));
                    actions.push(Action.text(" [ "));
                }
                actions.push(Action.text(" }"));
                actions.push(Action.node(program.indexOf(separated.element), CHOICE_OPERAND));
                actions.push(Action.text(" "));
                actions.push(Action.node(program.indexOf(separated.separator), CHOICE_OPERAND));
                actions.push(Action.text(" { "));
                actions.push(Action.node(program.indexOf(separated.element), CHOICE_OPERAND));
                actions.push(Action.text("[ "));
            }
            case Node.OptionNode option -> {
                actions.push(Action.text(" ]"));
                actions.push(Action.node(program.indexOf(option.inner), 0));
                actions.push(Action.text("[ "));
            }
        }
    }

    /**
     * Pushes a choice with caller-order alternatives and required parentheses.
     *
     * @param program the analyzed program
     * @param choice the choice node
     * @param context parent precedence context
     * @param actions the render-action stack
     */
    private static void pushChoice(@NotNull final Program program, @NotNull final Node.ChoiceNode choice,
                                   final int context, @NotNull final ArrayDeque<Action> actions) {
        final boolean parenthesized = context == CHOICE_OPERAND;
        if (parenthesized) {
            actions.push(Action.text(" )"));
        }
        final String separator = choice.speculative ? " / " : " | ";
        for (int index = choice.alternatives.length - 1; index >= 0; index--) {
            actions.push(Action.node(program.indexOf(choice.alternatives[index]), CHOICE_OPERAND));
            if (index != 0) {
                actions.push(Action.text(separator));
            }
        }
        if (parenthesized) {
            actions.push(Action.text("( "));
        }
    }

    /**
     * Renders a kind leaf by fixed spelling when present and by kind name otherwise.
     *
     * @param kind the leaf kind
     * @return the notation leaf
     */
    @NotNull
    private static String kindLeaf(@NotNull final SyntaxKind kind) {
        final String fixed = kind.fixedText();
        return fixed == null ? kind.name() : '`' + fixed + '`';
    }

    /**
     * Renders the sorted FIRST set of a custom parser.
     *
     * @param kinds the kinds in id order
     * @return the custom leaf notation
     */
    @NotNull
    private static String customLeaf(@NotNull final List<SyntaxKind> kinds) {
        final StringBuilder result = new StringBuilder("custom(");
        for (int index = 0; index < kinds.size(); index++) {
            if (index != 0) {
                result.append(", ");
            }
            result.append(kindLeaf(kinds.get(index)));
        }
        return result.append(')').toString();
    }

    /**
     * Represents one pending text append or node expansion.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Action {

        /**
         * Literal text to append, or {@code null} for a node action.
         */
        @Nullable
        private final String text;

        /**
         * Node index for an expansion action.
         */
        private final int nodeIndex;

        /**
         * Parent precedence context for an expansion action.
         */
        private final int context;

        /**
         * Creates one action.
         *
         * @param text literal text, or {@code null} for node expansion
         * @param nodeIndex the node index
         * @param context the parent context
         */
        private Action(@Nullable final String text, final int nodeIndex, final int context) {
            this.text = text;
            this.nodeIndex = nodeIndex;
            this.context = context;
        }

        /**
         * Creates a literal append action.
         *
         * @param text the literal text
         * @return the append action
         * @throws NullPointerException if {@code text} is {@code null}
         */
        @NotNull
        private static Action text(@NotNull final String text) {
            return new Action(Objects.requireNonNull(text, "text"), -1, 0);
        }

        /**
         * Creates a node expansion action.
         *
         * @param nodeIndex the node index
         * @param context the parent context
         * @return the expansion action
         */
        @NotNull
        private static Action node(final int nodeIndex, final int context) {
            return new Action(null, nodeIndex, context);
        }
    }

    /**
     * Appends directly into a UTF-16 prefix cap and records whether content was omitted.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CappedBuilder {

        /**
         * Retained description prefix.
         */
        @NotNull
        private final StringBuilder value = new StringBuilder();

        /**
         * Whether an append exceeded the cap.
         */
        private boolean truncated;

        /**
         * Creates an empty bounded builder.
         */
        private CappedBuilder() {
        }

        /**
         * Appends as much text as fits without splitting a surrogate pair.
         *
         * @param text the next output chunk
         */
        private void append(@NotNull final String text) {
            if (this.truncated) {
                return;
            }
            final int remaining = OUTPUT_LIMIT - this.value.length();
            if (text.length() <= remaining) {
                this.value.append(text);
                return;
            }
            int end = Math.max(0, remaining);
            if (end > 0 && end < text.length()
                    && Character.isHighSurrogate(text.charAt(end - 1))
                    && Character.isLowSurrogate(text.charAt(end))) {
                end--;
            }
            this.value.append(text, 0, end);
            this.truncated = true;
        }

        /**
         * Returns the retained prefix with a marker only when content was omitted.
         *
         * @return the completed bounded description
         */
        @NotNull
        private String finish() {
            if (this.truncated) {
                this.value.append(TRUNCATION_MARKER);
            }
            return this.value.toString();
        }
    }
}
