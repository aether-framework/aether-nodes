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

package de.splatgames.aether.nodes.examples.snippets.core;

import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindRegistry;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.kind.Vocabulary;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Supplies complete syntax-kind examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class KindSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private KindSnippets() {
    }

    // @formatter:off
    // @start region="declareEnum"
    /**
     * Declares the closed syntax kinds of a small calculator language.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    enum CalcKind implements KindDeclaration {

        /**
         * Numeric literal token.
         */
        NUMBER(KindSpec.token().withDisplay("number")),

        /**
         * Addition operator.
         */
        PLUS(KindSpec.fixed("+")),

        /**
         * Subtraction operator.
         */
        MINUS(KindSpec.fixed("-")),

        /**
         * Multiplication operator.
         */
        STAR(KindSpec.fixed("*")),

        /**
         * Opening parenthesis.
         */
        L_PAREN(KindSpec.fixed("(")),

        /**
         * Closing parenthesis.
         */
        R_PAREN(KindSpec.fixed(")")),

        /**
         * Variable-declaration keyword.
         */
        LET(KindSpec.keyword("let")),

        /**
         * Whitespace trivia.
         */
        WHITESPACE(KindSpec.trivia()),

        /**
         * Unrecognized-input token.
         */
        UNKNOWN(KindSpec.errorToken()),

        /**
         * End-of-input token.
         */
        EOF(KindSpec.eof()),

        /**
         * Binary-expression node.
         */
        BINARY(KindSpec.node()),

        /**
         * Recovered error node.
         */
        ERROR(KindSpec.errorNode());

        /**
         * Maps every declaration constant to one registry's kinds.
         */
        static final EnumKinds<CalcKind> KINDS = EnumKinds.of(CalcKind.class);

        /**
         * Retains the properties copied during registration.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one declaration constant.
         *
         * @param spec the immutable kind properties
         */
        CalcKind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns the properties copied into the registered syntax kind.
         *
         * @return the constant's immutable specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }
    // @end
    // @formatter:on

    /**
     * Converts a syntax kind back to its enum before an exhaustive switch.
     *
     * @param kind the kind to describe
     * @return {@code operator}, {@code other} or {@code foreign}
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    @NotNull
    public static String describe(@NotNull final SyntaxKind kind) {
        // @formatter:off
        // @start region="switchOnKind"
        final CalcKind constant = CalcKind.KINDS.constant(kind);
        if (constant == null) {
            return "foreign";
        }
        return switch (constant) {
            case PLUS, MINUS, STAR -> "operator";
            default -> "other";
        };
        // PLUS, MINUS and STAR produce "operator".
        // @end
        // @formatter:on
    }

    /**
     * Extends an enum vocabulary with one directly registered plugin operator.
     *
     * @return fixed texts in maximal-munch order
     */
    @NotNull
    public static @Unmodifiable List<String> pluginKinds() {
        // @formatter:off
        // @start region="pluginKinds"
        final KindRegistry registry = KindRegistry.create();
        final EnumKinds<CalcKind> base = registry.register("calc", CalcKind.class);
        final SyntaxKind power = registry.register("calc.power", "STAR_STAR", KindSpec.fixed("**"));
        final Vocabulary vocabulary = base.vocabulary()
                .toBuilder()
                .include(KindSet.of(power))
                .build();
        final List<String> punctuation = new ArrayList<>();
        for (final SyntaxKind kind : vocabulary.punctuation()) {
            punctuation.add(Objects.requireNonNull(kind.fixedText()));
        }
        // ["**", "+", "-", "*", "(", ")"]
        return List.copyOf(punctuation);
        // @end
        // @formatter:on
    }

    /**
     * Builds a set directly from enum constants and tests one mapped kind.
     *
     * @return {@code true}
     */
    public static boolean kindSet() {
        // @formatter:off
        // @start region="kindSet"
        final KindSet operators = CalcKind.KINDS.setOf(CalcKind.PLUS, CalcKind.MINUS, CalcKind.STAR);
        final boolean containsStar = operators.contains(CalcKind.KINDS.kind(CalcKind.STAR));
        // true
        return containsStar;
        // @end
        // @formatter:on
    }

    /**
     * Looks up a keyword in a region of a larger input string.
     *
     * @return the syntax kind mapped to {@code LET}
     */
    @NotNull
    public static SyntaxKind keywordLookup() {
        // @formatter:off
        // @start region="keywordLookup"
        final SyntaxKind keyword = CalcKind.KINDS.vocabulary().keyword("let x = 1", 0, 3);
        // calckind:LET
        return Objects.requireNonNull(keyword);
        // @end
        // @formatter:on
    }
}
