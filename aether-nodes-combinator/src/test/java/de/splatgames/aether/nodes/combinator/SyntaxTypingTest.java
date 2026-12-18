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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static de.splatgames.aether.nodes.combinator.TestGrammar.TK;
import static de.splatgames.aether.nodes.combinator.TestGrammar.kind;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the compile-time consuming and optional typing matrix.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SyntaxTypingTest {

    @Test
    @DisplayName("sequence overloads preserve the consuming guarantee")
    void preservesConsumingType() {
        final Syntax<String> identifier = Combinators.text(kind(TK.IDENT));
        final OptionalSyntax<String> optional = identifier.optional();

        final Syntax<String> consumingThenOptional = identifier.then(optional);
        final Syntax<String> optionalThenConsuming = optional.then(identifier);
        final OptionalSyntax<String> optionalThenOptional = optional.then(optional);
        final Syntax<String> combinedConsumingOptional = identifier.then(optional,
                (left, right) -> left + right);
        final Syntax<String> combinedOptionalConsuming = optional.then(identifier,
                (left, right) -> left + right);
        final OptionalSyntax<String> combinedOptional = optional.then(optional,
                (left, right) -> left + right);
        final Syntax<String> followedByConsuming = optional.followedBy(identifier);

        assertThat(List.of(consumingThenOptional, optionalThenConsuming, optionalThenOptional,
                combinedConsumingOptional, combinedOptionalConsuming, combinedOptional, followedByConsuming))
                .doesNotContainNull();
    }

    @Test
    @DisplayName("generic inference accepts constructor references and a shared sealed target")
    void infersGenericTargets() {
        final Syntax<String> identifier = Combinators.text(kind(TK.IDENT));
        final SyntaxRef<String> reference = Combinators.ref("reference");
        reference.set(identifier);

        final Syntax<Parameter> parameter = reference.then(identifier, Parameter::new);
        final Syntax<Pair> pair = identifier.then(identifier.many(), Pair::new);
        final Syntax<Value> value = Combinators.anyOf(identifier.map(NumberValue::new),
                identifier.map(NameValue::new));

        assertThat(List.of(parameter, pair, value)).doesNotContainNull();
    }

    /**
     * Holds two inferred string values.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Parameter {

        /**
         * First constructor argument.
         */
        @NotNull
        private final String first;

        /**
         * Second constructor argument.
         */
        @NotNull
        private final String second;

        /**
         * Creates an inferred parameter value.
         *
         * @param first the first text
         * @param second the second text
         */
        private Parameter(@NotNull final String first, @NotNull final String second) {
            this.first = first;
            this.second = second;
        }
    }

    /**
     * Holds one string and a repeated suffix.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Pair {

        /**
         * Leading value.
         */
        @NotNull
        private final String first;

        /**
         * Repeated values.
         */
        @NotNull
        private final List<String> rest;

        /**
         * Creates an inferred pair value.
         *
         * @param first the leading value
         * @param rest the repeated values
         */
        private Pair(@NotNull final String first, @NotNull final List<String> rest) {
            this.first = first;
            this.rest = rest;
        }
    }

    /**
     * Provides a closed target for covariant alternatives.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private sealed interface Value permits NumberValue, NameValue {
    }

    /**
     * Represents a numeric branch value.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NumberValue implements Value {

        /**
         * Retained source spelling.
         */
        @NotNull
        private final String text;

        /**
         * Creates a numeric branch value.
         *
         * @param text the source spelling
         */
        private NumberValue(@NotNull final String text) {
            this.text = text;
        }
    }

    /**
     * Represents a name branch value.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NameValue implements Value {

        /**
         * Retained source spelling.
         */
        @NotNull
        private final String text;

        /**
         * Creates a name branch value.
         *
         * @param text the source spelling
         */
        private NameValue(@NotNull final String text) {
            this.text = text;
        }
    }
}
