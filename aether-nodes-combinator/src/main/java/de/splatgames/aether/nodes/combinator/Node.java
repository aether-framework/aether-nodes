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

import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.grammar.OperatorTable;
import de.splatgames.aether.nodes.parse.grammar.PrattValues;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * Represents one identity-compared grammar graph node.
 *
 * <p>Implementations retain children without recursive equality or rendering so cyclic reference graphs and deep
 * grammar chains remain bounded under ordinary object operations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
sealed interface Node permits Node.TokenNode, Node.TextNode, Node.ContextualNode, Node.SequenceNode, Node.MapNode,
        Node.MarkNode, Node.LabelNode, Node.ChoiceNode, Node.RefNode, Node.SucceedNode, Node.CustomNode,
        Node.ExpressionNode, Node.BetweenNode, Node.RepeatNode, Node.SeparatedNode, Node.OptionNode {

    /**
     * Maximum number of UTF-16 units retained from user text in a one-level summary.
     */
    int SUMMARY_LIMIT = 32;

    /**
     * Truncates user text for a bounded object summary without splitting a surrogate pair.
     *
     * @param text the source text
     * @return the original text or a prefix followed by an ellipsis
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    static String summarize(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        if (text.length() <= SUMMARY_LIMIT) {
            return text;
        }
        int end = SUMMARY_LIMIT;
        if (Character.isHighSurrogate(text.charAt(end - 1)) && Character.isLowSurrogate(text.charAt(end))) {
            end--;
        }
        return text.substring(0, end) + "...";
    }

    /**
     * Escapes a bounded user string for an object summary.
     *
     * @param text the source text
     * @return a quoted, bounded representation
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    static String quote(@NotNull final String text) {
        final String bounded = summarize(text);
        final StringBuilder result = new StringBuilder(bounded.length() + 2);
        result.append('"');
        for (int index = 0; index < bounded.length(); index++) {
            final char character = bounded.charAt(index);
            switch (character) {
                case '\\' -> result.append("\\\\");
                case '"' -> result.append("\\\"");
                case '\n' -> result.append("\\n");
                case '\r' -> result.append("\\r");
                case '\t' -> result.append("\\t");
                default -> result.append(character);
            }
        }
        return result.append('"').toString();
    }

    /**
     * Matches and returns a token value.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    final class TokenNode implements Node {

        /**
         * Token kind required by this leaf.
         */
        @NotNull
        final SyntaxKind kind;

        /**
         * Creates a token leaf.
         *
         * @param kind the required token kind
         * @throws NullPointerException if {@code kind} is {@code null}
         */
        TokenNode(@NotNull final SyntaxKind kind) {
            this.kind = Objects.requireNonNull(kind, "kind");
        }

        /**
         * Returns a bounded one-level shape summary.
         *
         * @return the token shape and kind name
         */
        @NotNull
        @Override
        public String toString() {
            return "token " + this.kind.name();
        }
    }

    /**
     * Matches a token and returns its source spelling.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    final class TextNode implements Node {

        /**
         * Token kind required by this leaf.
         */
        @NotNull
        final SyntaxKind kind;

        /**
         * Creates a text leaf.
         *
         * @param kind the required token kind
         * @throws NullPointerException if {@code kind} is {@code null}
         */
        TextNode(@NotNull final SyntaxKind kind) {
            this.kind = Objects.requireNonNull(kind, "kind");
        }

        /**
         * Returns a bounded one-level shape summary.
         *
         * @return the text shape and kind name
         */
        @NotNull
        @Override
        public String toString() {
            return "text " + this.kind.name();
        }
    }

    /**
     * Matches an identifier spelling and records a remapped token kind.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    final class ContextualNode implements Node {

        /**
         * Identifier kind present in the token input.
         */
        @NotNull
        final SyntaxKind identifier;

        /**
         * Required identifier spelling.
         */
        @NotNull
        final String text;

        /**
         * Kind recorded and returned for a match.
         */
        @NotNull
        final SyntaxKind kind;

        /**
         * Creates a contextual-token leaf.
         *
         * @param identifier the source identifier kind
         * @param text the required spelling
         * @param kind the remapped kind
         * @throws NullPointerException if an argument is {@code null}
         */
        ContextualNode(@NotNull final SyntaxKind identifier, @NotNull final String text,
                       @NotNull final SyntaxKind kind) {
            this.identifier = Objects.requireNonNull(identifier, "identifier");
            this.text = Objects.requireNonNull(text, "text");
            this.kind = Objects.requireNonNull(kind, "kind");
        }

        /**
         * Returns a bounded one-level shape summary.
         *
         * @return the source kind, spelling and remapped kind
         */
        @NotNull
        @Override
        public String toString() {
            return "contextual " + this.identifier.name() + ' ' + quote(this.text) + ' ' + this.kind.name();
        }
    }

    /**
     * Selects how a sequence produces its value.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum SequenceMode {
        /**
         * Produces the right child value.
         */
        RIGHT,
        /**
         * Produces the left child value.
         */
        LEFT,
        /**
         * Applies a combining function to both child values.
         */
        COMBINE
    }

    /**
     * Runs two child nodes in order.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    final class SequenceNode implements Node {

        /**
         * First child.
         */
        @NotNull
        final Node left;

        /**
         * Second child.
         */
        @NotNull
        final Node right;

        /**
         * Value-selection mode.
         */
        @NotNull
        final SequenceMode mode;

        /**
         * User combiner for {@link SequenceMode#COMBINE}, otherwise {@code null}.
         */
        @Nullable
        final BiFunction<Object, Object, Object> combine;

        /**
         * Creates a sequence node.
         *
         * @param left the first child
         * @param right the second child
         * @param mode the value-selection mode
         * @param combine the erased user combiner, or {@code null} outside combine mode
         * @throws NullPointerException if a required argument is {@code null}
         */
        SequenceNode(@NotNull final Node left, @NotNull final Node right, @NotNull final SequenceMode mode,
                     @Nullable final BiFunction<Object, Object, Object> combine) {
            this.left = Objects.requireNonNull(left, "left");
            this.right = Objects.requireNonNull(right, "right");
            this.mode = Objects.requireNonNull(mode, "mode");
            this.combine = combine;
        }

        /**
         * Returns the sequence shape without traversing children.
         *
         * @return {@code then}
         */
        @NotNull
        @Override
        public String toString() {
            return "then";
        }
    }

    /**
     * Applies a user mapping function after a child succeeds.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    final class MapNode implements Node {

        /**
         * Mapped child.
         */
        @NotNull
        final Node inner;

        /**
         * Erased user mapping function.
         */
        @NotNull
        final Function<Object, Object> mapper;

        /**
         * Creates a mapping node.
         *
         * @param inner the mapped child
         * @param mapper the erased user function
         * @throws NullPointerException if an argument is {@code null}
         */
        MapNode(@NotNull final Node inner, @NotNull final Function<Object, Object> mapper) {
            this.inner = Objects.requireNonNull(inner, "inner");
            this.mapper = Objects.requireNonNull(mapper, "mapper");
        }

        /**
         * Returns the mapping shape without traversing its child.
         *
         * @return {@code map}
         */
        @NotNull
        @Override
        public String toString() {
            return "map";
        }
    }

    /**
     * Wraps a child's events in a syntax node.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    final class MarkNode implements Node {

        /**
         * Wrapped child.
         */
        @NotNull
        final Node inner;

        /**
         * Node kind used to complete the marker.
         */
        @NotNull
        final SyntaxKind kind;

        /**
         * Creates a marker node.
         *
         * @param inner the wrapped child
         * @param kind the completed node kind
         * @throws NullPointerException if an argument is {@code null}
         */
        MarkNode(@NotNull final Node inner, @NotNull final SyntaxKind kind) {
            this.inner = Objects.requireNonNull(inner, "inner");
            this.kind = Objects.requireNonNull(kind, "kind");
        }

        /**
         * Returns a bounded marker shape summary.
         *
         * @return the node shape and kind name
         */
        @NotNull
        @Override
        public String toString() {
            return "node " + this.kind.name();
        }
    }

    /**
     * Replaces a child's implementation-level expectations with one grammar label.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    final class LabelNode implements Node {

        /**
         * Labelled child.
         */
        @NotNull
        final Node inner;

        /**
         * User-facing expectation label.
         */
        @NotNull
        final String label;

        /**
         * Creates a labelled node.
         *
         * @param inner the labelled child
         * @param label the user-facing label
         * @throws NullPointerException if an argument is {@code null}
         */
        LabelNode(@NotNull final Node inner, @NotNull final String label) {
            this.inner = Objects.requireNonNull(inner, "inner");
            this.label = Objects.requireNonNull(label, "label");
        }

        /**
         * Returns a bounded label shape summary.
         *
         * @return the label shape and escaped label
         */
        @NotNull
        @Override
        public String toString() {
            return "label " + quote(this.label);
        }
    }

    /**
     * Selects one deterministic or speculative alternative.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    final class ChoiceNode implements Node {

        /**
         * Alternatives in caller order.
         */
        @NotNull
        final Node[] alternatives;

        /**
         * Whether alternatives sharing a start may be tried with checkpoints.
         */
        final boolean speculative;

        /**
         * Creates a choice node with an owned alternatives array.
         *
         * @param alternatives the alternatives in caller order
         * @param speculative whether to use checkpointed alternatives
         * @throws NullPointerException if {@code alternatives} is {@code null}
         */
        ChoiceNode(@NotNull final Node[] alternatives, final boolean speculative) {
            this.alternatives = Objects.requireNonNull(alternatives, "alternatives").clone();
            this.speculative = speculative;
        }

        /**
         * Returns the choice mode and number of alternatives.
         *
         * @return a bounded one-level choice summary
         */
        @NotNull
        @Override
        public String toString() {
            return (this.speculative ? "attemptAnyOf " : "anyOf ") + this.alternatives.length;
        }
    }

    /**
     * Enters the definition assigned to a forward reference.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    final class RefNode implements Node {

        /**
         * Owning facade, bound during that facade's construction and never changed afterwards.
         */
        @Nullable
        private SyntaxRef<?> reference;

        /**
         * Creates an unbound node used only while its owning facade is under construction.
         */
        RefNode() {
        }

        /**
         * Binds the owning facade exactly once before either object is published.
         *
         * @param ref the owning reference facade
         * @throws NullPointerException if {@code ref} is {@code null}
         * @throws IllegalStateException if an owner was already bound
         */
        void bind(@NotNull final SyntaxRef<?> ref) {
            Objects.requireNonNull(ref, "ref");
            if (this.reference != null) {
                throw new IllegalStateException("reference node already bound");
            }
            this.reference = ref;
        }

        /**
         * Returns the facade whose definition this node enters.
         *
         * @return the construction-time owner
         * @throws IllegalStateException if construction did not bind an owner
         */
        @NotNull
        SyntaxRef<?> ref() {
            final SyntaxRef<?> result = this.reference;
            if (result == null) {
                throw new IllegalStateException("reference node is not bound");
            }
            return result;
        }

        /**
         * Returns a reference shape without traversing its definition.
         *
         * @return {@code ref}
         */
        @NotNull
        @Override
        public String toString() {
            return "ref";
        }
    }

    /**
     * Succeeds without consuming input and produces a retained value.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    final class SucceedNode implements Node {

        /**
         * Produced value, including a present {@code null}.
         */
        @Nullable
        final Object value;

        /**
         * Creates an empty success node.
         *
         * @param value the produced value, possibly {@code null}
         */
        SucceedNode(@Nullable final Object value) {
            this.value = value;
        }

        /**
         * Returns the empty-success shape without rendering its value.
         *
         * @return {@code succeed}
         */
        @NotNull
        @Override
        public String toString() {
            return "succeed";
        }
    }

    /**
     * Runs a user parser function behind an explicit non-empty FIRST set.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    final class CustomNode implements Node {

        /**
         * Kinds that may start the custom parser.
         */
        @NotNull
        final KindSet first;

        /**
         * Erased user parser function.
         */
        @NotNull
        final Function<Parser, Object> function;

        /**
         * Creates a custom parser node.
         *
         * @param first the explicit FIRST set
         * @param function the erased parser function
         * @throws NullPointerException if an argument is {@code null}
         */
        CustomNode(@NotNull final KindSet first, @NotNull final Function<Parser, Object> function) {
            this.first = Objects.requireNonNull(first, "first");
            this.function = Objects.requireNonNull(function, "function");
        }

        /**
         * Returns the custom-parser shape without invoking user code.
         *
         * @return {@code custom}
         */
        @NotNull
        @Override
        public String toString() {
            return "custom";
        }
    }

    /**
     * Evaluates one Pratt expression through a consuming atom syntax.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    final class ExpressionNode implements Node {

        /**
         * Immutable operator table controlling precedence and tree node kinds.
         */
        @NotNull
        final OperatorTable table;

        /**
         * Consuming syntax used for every primary operand.
         */
        @NotNull
        final Node atom;

        /**
         * Erased callbacks that combine present operand values.
         */
        @NotNull
        final PrattValues<Object> values;

        /**
         * Creates one expression node.
         *
         * @param table the immutable operator table
         * @param atom the consuming operand syntax
         * @param values the erased value callbacks
         * @throws NullPointerException if an argument is {@code null}
         */
        ExpressionNode(@NotNull final OperatorTable table, @NotNull final Node atom,
                       @NotNull final PrattValues<Object> values) {
            this.table = Objects.requireNonNull(table, "table");
            this.atom = Objects.requireNonNull(atom, "atom");
            this.values = Objects.requireNonNull(values, "values");
        }

        /**
         * Returns the bounded expression shape without traversing its atom.
         *
         * @return {@code expression}
         */
        @NotNull
        @Override
        public String toString() {
            return "expression";
        }
    }

    /**
     * Parses an opening syntax, an inner syntax and a closing syntax as one nested group.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    final class BetweenNode implements Node {

        /**
         * Opening consuming syntax.
         */
        @NotNull
        final Node open;

        /**
         * Inner syntax whose value is retained.
         */
        @NotNull
        final Node inner;

        /**
         * Closing consuming syntax.
         */
        @NotNull
        final Node close;

        /**
         * Creates a delimited-group node.
         *
         * @param open the opening syntax
         * @param inner the inner syntax
         * @param close the closing syntax
         * @throws NullPointerException if an argument is {@code null}
         */
        BetweenNode(@NotNull final Node open, @NotNull final Node inner, @NotNull final Node close) {
            this.open = Objects.requireNonNull(open, "open");
            this.inner = Objects.requireNonNull(inner, "inner");
            this.close = Objects.requireNonNull(close, "close");
        }

        /**
         * Returns the group shape without traversing its children.
         *
         * @return {@code between}
         */
        @NotNull
        @Override
        public String toString() {
            return "between";
        }
    }

    /**
     * Repeats a consuming element zero or more times or one or more times.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    final class RepeatNode implements Node {

        /**
         * Repeated consuming element.
         */
        @NotNull
        final Node element;

        /**
         * Whether the first element is mandatory.
         */
        final boolean atLeastOne;

        /**
         * Creates a repetition node.
         *
         * @param element the repeated consuming element
         * @param atLeastOne whether the first match is mandatory
         * @throws NullPointerException if {@code element} is {@code null}
         */
        RepeatNode(@NotNull final Node element, final boolean atLeastOne) {
            this.element = Objects.requireNonNull(element, "element");
            this.atLeastOne = atLeastOne;
        }

        /**
         * Returns the repetition mode without traversing its child.
         *
         * @return {@code many} or {@code atLeastOnce}
         */
        @NotNull
        @Override
        public String toString() {
            return this.atLeastOne ? "atLeastOnce" : "many";
        }
    }

    /**
     * Repeats a consuming element separated by another consuming syntax.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    final class SeparatedNode implements Node {

        /**
         * Repeated element.
         */
        @NotNull
        final Node element;

        /**
         * Consuming separator whose values are discarded.
         */
        @NotNull
        final Node separator;

        /**
         * Whether a final separator may be present without another element.
         */
        final boolean allowTrailing;

        /**
         * Creates a separated repetition node.
         *
         * @param element the repeated element
         * @param separator the separator
         * @param allowTrailing whether a final separator is accepted
         * @throws NullPointerException if an argument is {@code null}
         */
        SeparatedNode(@NotNull final Node element, @NotNull final Node separator, final boolean allowTrailing) {
            this.element = Objects.requireNonNull(element, "element");
            this.separator = Objects.requireNonNull(separator, "separator");
            this.allowTrailing = allowTrailing;
        }

        /**
         * Returns the separated-repetition mode without traversing children.
         *
         * @return {@code separatedBy} or {@code separatedByAllowTrailing}
         */
        @NotNull
        @Override
        public String toString() {
            return this.allowTrailing ? "separatedByAllowTrailing" : "separatedBy";
        }
    }

    /**
     * Makes a consuming syntax optional with either a null or caller-supplied fallback.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    final class OptionNode implements Node {

        /**
         * Optional consuming child.
         */
        @NotNull
        final Node inner;

        /**
         * Whether a caller-supplied fallback is produced when absent.
         */
        final boolean orElse;

        /**
         * Caller-supplied fallback, or {@code null} for ordinary optional syntax.
         */
        @Nullable
        final Object fallback;

        /**
         * Creates an option node.
         *
         * @param inner the optional child
         * @param orElse whether absence produces the fallback
         * @param fallback the fallback value, or {@code null} for ordinary optional syntax
         * @throws NullPointerException if {@code inner} is {@code null}
         */
        OptionNode(@NotNull final Node inner, final boolean orElse, @Nullable final Object fallback) {
            this.inner = Objects.requireNonNull(inner, "inner");
            this.orElse = orElse;
            this.fallback = fallback;
        }

        /**
         * Returns the option mode without traversing its child.
         *
         * @return {@code optional} or {@code orElse}
         */
        @NotNull
        @Override
        public String toString() {
            return this.orElse ? "orElse" : "optional";
        }
    }
}
