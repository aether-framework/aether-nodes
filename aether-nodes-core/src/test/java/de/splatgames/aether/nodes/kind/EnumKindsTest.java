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

package de.splatgames.aether.nodes.kind;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies enum binding, bidirectional conversion, set creation and vocabulary derivation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ImmutableEnumChecker")
class EnumKindsTest {

    @Test
    @DisplayName("of is safe during enum initialization and maps constants by ordinal")
    void createsBindingFromEnumStaticInitializer() {
        assertAll(
                () -> assertThat(CalcKind.KINDS.namespace()).isEqualTo("calckind"),
                () -> assertThat(CalcKind.KINDS.type()).isSameAs(CalcKind.class),
                () -> assertThat(CalcKind.KINDS.registry().size()).isEqualTo(26),
                () -> assertThat(CalcKind.KINDS.kind(CalcKind.EOF).isEof()).isTrue(),
                () -> assertThat(CalcKind.KINDS.kinds()).extracting(SyntaxKind::id)
                        .containsExactly(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12,
                                13, 14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24, 25));
    }

    @Test
    @DisplayName("kind and constant convert every declaration in both directions")
    @SuppressWarnings("EnumOrdinal")
    void convertsEveryConstantInBothDirections() {
        for (final CalcKind constant : CalcKind.values()) {
            final SyntaxKind kind = CalcKind.KINDS.kind(constant);
            assertAll(
                    () -> assertThat(kind.id()).isEqualTo(constant.ordinal()),
                    () -> assertThat(CalcKind.KINDS.constant(kind)).isSameAs(constant),
                    () -> assertThat(CalcKind.KINDS.require(kind)).isSameAs(constant),
                    () -> assertThat(kind.declaration()).isSameAs(constant));
        }
        assertThat(CalcKind.KINDS.constant(CalcKind.KINDS.kind(CalcKind.ERROR)))
                .isSameAs(CalcKind.ERROR);
    }

    @Test
    @DisplayName("constant returns null and require rejects direct or foreign kinds")
    void rejectsKindsOutsideTheBinding() {
        final KindRegistry registry = KindRegistry.create();
        final EnumKinds<CalcKind> local = registry.register("calckind", CalcKind.class);
        final SyntaxKind plugin = registry.register("plugin", "POWER", KindSpec.fixed("**"));
        final EnumKinds<CalcKind> isolated = KindRegistry.create().register("calckind", CalcKind.class);
        final SyntaxKind isolatedPlus = isolated.kind(CalcKind.PLUS);

        assertAll(
                () -> assertThat(local.constant(plugin)).isNull(),
                () -> assertThat(local.constant(isolatedPlus)).isNull(),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> local.require(plugin))
                        .withMessage("kind plugin:POWER is not declared by enum "
                                + CalcKind.class.getName() + " in this registry"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> local.require(isolatedPlus))
                        .withMessage("kind calckind:PLUS is not declared by enum "
                                + CalcKind.class.getName() + " in this registry"));
    }

    @Test
    @DisplayName("the same enum registered in two registries has distinct interned kinds")
    void isolatesBindingsAcrossRegistries() {
        final EnumKinds<CalcKind> first = KindRegistry.create().register("calc", CalcKind.class);
        final EnumKinds<CalcKind> second = KindRegistry.create().register("calc", CalcKind.class);

        assertAll(
                () -> assertThat(first).isNotSameAs(second),
                () -> assertThat(first.kind(CalcKind.PLUS)).isNotSameAs(second.kind(CalcKind.PLUS)),
                () -> assertThat(first.kind(CalcKind.PLUS).id()).isEqualTo(second.kind(CalcKind.PLUS).id()),
                () -> assertThat(first.constant(second.kind(CalcKind.PLUS))).isNull());
    }

    @Test
    @DisplayName("setOf maps constants and removes duplicates")
    void createsKindSetsFromConstants() {
        final KindSet set = CalcKind.KINDS.setOf(CalcKind.PLUS, CalcKind.MINUS, CalcKind.PLUS);

        assertAll(
                () -> assertThat(set).hasToString("{PLUS, MINUS}"),
                () -> assertThat(set.toList()).containsExactly(
                        CalcKind.KINDS.kind(CalcKind.PLUS),
                        CalcKind.KINDS.kind(CalcKind.MINUS)));
    }

    @Test
    @DisplayName("vocabulary derives required roles and conventional complete bracket pairs")
    void derivesVocabulary() {
        final Vocabulary vocabulary = CalcKind.KINDS.vocabulary();

        assertAll(
                () -> assertThat(vocabulary).isSameAs(CalcKind.KINDS.vocabulary()),
                () -> assertThat(vocabulary.eof()).isSameAs(CalcKind.KINDS.kind(CalcKind.EOF)),
                () -> assertThat(vocabulary.errorToken()).isSameAs(CalcKind.KINDS.kind(CalcKind.UNKNOWN)),
                () -> assertThat(vocabulary.errorNode()).isSameAs(CalcKind.KINDS.kind(CalcKind.ERROR)),
                () -> assertThat(vocabulary.brackets()).containsExactly(
                        new BracketPair(
                                CalcKind.KINDS.kind(CalcKind.L_PAREN),
                                CalcKind.KINDS.kind(CalcKind.R_PAREN)),
                        new BracketPair(
                                CalcKind.KINDS.kind(CalcKind.L_BRACKET),
                                CalcKind.KINDS.kind(CalcKind.R_BRACKET))));
    }

    @Test
    @DisplayName("keyword and contextual bracket spellings do not form bracket pairs")
    void ignoresKeywordAndContextualBracketSpellings() {
        final EnumKinds<KeywordBracketKind> binding = EnumKinds.of(KeywordBracketKind.class);

        assertThat(binding.vocabulary().brackets()).isEmpty();
    }

    @Test
    @DisplayName("duplicate fixed text rejects every vocabulary derivation")
    void rejectsDuplicateFixedTextWithoutCachingFailure() {
        final EnumKinds<DuplicateFixedTextKind> binding = EnumKinds.of(DuplicateFixedTextKind.class);
        final String message = "fixed text \"+\" is declared by both duplicatefixedtextkind:FIRST and "
                + "duplicatefixedtextkind:SECOND";

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(binding::vocabulary).withMessage(message),
                () -> assertThatIllegalStateException().isThrownBy(binding::vocabulary).withMessage(message));
    }

    @Test
    @DisplayName("required vocabulary roles report absent and duplicate declarations in role order")
    void validatesDerivedVocabularyRoles() {
        final EnumKinds<NoEofKind> noEof = EnumKinds.of(NoEofKind.class);
        final EnumKinds<TwoEofKind> twoEof = EnumKinds.of(TwoEofKind.class);
        final EnumKinds<NoErrorTokenKind> noErrorToken = EnumKinds.of(NoErrorTokenKind.class);
        final EnumKinds<TwoErrorTokenKind> twoErrorToken = EnumKinds.of(TwoErrorTokenKind.class);
        final EnumKinds<NoErrorNodeKind> noErrorNode = EnumKinds.of(NoErrorNodeKind.class);
        final EnumKinds<TwoErrorNodeKind> twoErrorNode = EnumKinds.of(TwoErrorNodeKind.class);

        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(noEof::vocabulary)
                        .withMessage("enum " + NoEofKind.class.getName() + " declares no eof kind"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(twoEof::vocabulary)
                        .withMessage("enum " + TwoEofKind.class.getName()
                                + " declares 2 eof kinds: EOF, END"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(noErrorToken::vocabulary)
                        .withMessage("enum " + NoErrorTokenKind.class.getName()
                                + " declares no error token kind"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(twoErrorToken::vocabulary)
                        .withMessage("enum " + TwoErrorTokenKind.class.getName()
                                + " declares 2 error token kinds: UNKNOWN, INVALID"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(noErrorNode::vocabulary)
                        .withMessage("enum " + NoErrorNodeKind.class.getName()
                                + " declares no error node kind"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(twoErrorNode::vocabulary)
                        .withMessage("enum " + TwoErrorNodeKind.class.getName()
                                + " declares 2 error node kinds: ERROR, BROKEN"));
    }

    @Test
    @DisplayName("a failed vocabulary derivation is attempted and rejected on every call")
    void doesNotCacheVocabularyFailures() {
        final EnumKinds<NoEofKind> binding = EnumKinds.of(NoEofKind.class);

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(binding::vocabulary)
                        .withMessage("enum " + NoEofKind.class.getName() + " declares no eof kind"),
                () -> assertThatIllegalStateException().isThrownBy(binding::vocabulary)
                        .withMessage("enum " + NoEofKind.class.getName() + " declares no eof kind"));
    }

    @Test
    @DisplayName("namespace derivation uses the root locale and rejects a non-ASCII simple name")
    @SuppressWarnings("UnicodeInCode")
    void derivesNamespaceIndependentlyOfDefaultLocale() {
        final Locale original = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            assertAll(
                    () -> assertThat(EnumKinds.of(Ident.class).namespace()).isEqualTo("ident"),
                    () -> assertThatIllegalArgumentException()
                            .isThrownBy(() -> EnumKinds.of(Größe.class))
                            .withMessage("cannot derive a kind namespace from enum " + Größe.class.getName()
                                    + ": \"größe\" does not match [a-z][a-z0-9._-]{0,63}; use "
                                    + "KindRegistry.create().register(namespace, type)"));
        } finally {
            Locale.setDefault(original);
        }
    }

    @Test
    @DisplayName("toString includes namespace, binary enum name and constant count")
    void rendersStableSummary() {
        assertThat(CalcKind.KINDS).hasToString(
                "EnumKinds[calckind: de.splatgames.aether.nodes.kind.CalcKind, 26 kinds]");
    }

    @Test
    @DisplayName("public conversion and set methods reject null with parameter names")
    @SuppressWarnings({"unchecked", "NullArgumentForNonNullParameter"})
    void rejectsNullParameters() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> EnumKinds.of(null))
                        .withMessage("type"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CalcKind.KINDS.kind(null))
                        .withMessage("constant"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CalcKind.KINDS.constant(null))
                        .withMessage("kind"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CalcKind.KINDS.require(null))
                        .withMessage("kind"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CalcKind.KINDS.setOf(null))
                        .withMessage("first"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CalcKind.KINDS.setOf(CalcKind.PLUS, (CalcKind[]) null))
                        .withMessage("rest"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CalcKind.KINDS.setOf(CalcKind.PLUS, CalcKind.MINUS, null))
                        .withMessage("rest"));
    }

    /**
     * Stores a specification in each small role-validation enum.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private interface SpecHolder extends KindDeclaration {
        /**
         * Returns the stored fixture specification.
         *
         * @return the fixture specification
         */
        @NotNull
        @Override
        KindSpec spec();
    }

    /**
     * Declares required error roles without an end-of-input kind.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum NoEofKind implements SpecHolder {
        /**
         * Error-token role.
         */
        UNKNOWN(KindSpec.errorToken()),
        /**
         * Error-node role.
         */
        ERROR(KindSpec.errorNode());

        /**
         * Retains the fixture specification.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one role declaration.
         *
         * @param spec the role specification
         */
        NoEofKind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns the retained role specification.
         *
         * @return the role specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }

    /**
     * Declares two end-of-input kinds before valid error roles.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum TwoEofKind implements SpecHolder {
        /**
         * First end-of-input role.
         */
        EOF(KindSpec.eof()),
        /**
         * Second end-of-input role.
         */
        END(KindSpec.eof()),
        /**
         * Error-token role.
         */
        UNKNOWN(KindSpec.errorToken()),
        /**
         * Error-node role.
         */
        ERROR(KindSpec.errorNode());

        /**
         * Retains the fixture specification.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one role declaration.
         *
         * @param spec the role specification
         */
        TwoEofKind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns the retained role specification.
         *
         * @return the role specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }

    /**
     * Declares end-of-input and error-node roles without an error token.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum NoErrorTokenKind implements SpecHolder {
        /**
         * End-of-input role.
         */
        EOF(KindSpec.eof()),
        /**
         * Error-node role.
         */
        ERROR(KindSpec.errorNode());

        /**
         * Retains the fixture specification.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one role declaration.
         *
         * @param spec the role specification
         */
        NoErrorTokenKind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns the retained role specification.
         *
         * @return the role specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }

    /**
     * Declares two error tokens before a valid error node.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum TwoErrorTokenKind implements SpecHolder {
        /**
         * End-of-input role.
         */
        EOF(KindSpec.eof()),
        /**
         * First error-token role.
         */
        UNKNOWN(KindSpec.errorToken()),
        /**
         * Second error-token role.
         */
        INVALID(KindSpec.errorToken()),
        /**
         * Error-node role.
         */
        ERROR(KindSpec.errorNode());

        /**
         * Retains the fixture specification.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one role declaration.
         *
         * @param spec the role specification
         */
        TwoErrorTokenKind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns the retained role specification.
         *
         * @return the role specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }

    /**
     * Declares end-of-input and error-token roles without an error node.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum NoErrorNodeKind implements SpecHolder {
        /**
         * End-of-input role.
         */
        EOF(KindSpec.eof()),
        /**
         * Error-token role.
         */
        UNKNOWN(KindSpec.errorToken());

        /**
         * Retains the fixture specification.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one role declaration.
         *
         * @param spec the role specification
         */
        NoErrorNodeKind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns the retained role specification.
         *
         * @return the role specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }

    /**
     * Declares two error nodes after valid earlier roles.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum TwoErrorNodeKind implements SpecHolder {
        /**
         * End-of-input role.
         */
        EOF(KindSpec.eof()),
        /**
         * Error-token role.
         */
        UNKNOWN(KindSpec.errorToken()),
        /**
         * First error-node role.
         */
        ERROR(KindSpec.errorNode()),
        /**
         * Second error-node role.
         */
        BROKEN(KindSpec.errorNode());

        /**
         * Retains the fixture specification.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one role declaration.
         *
         * @param spec the role specification
         */
        TwoErrorNodeKind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns the retained role specification.
         *
         * @return the role specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }

    /**
     * Declares bracket spellings that are keywords rather than punctuation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum KeywordBracketKind implements KindDeclaration {
        /**
         * End-of-input role.
         */
        EOF,
        /**
         * Error-token role.
         */
        UNKNOWN,
        /**
         * Error-node role.
         */
        ERROR,
        /**
         * Keyword spelling of an opening parenthesis.
         */
        L_PAREN,
        /**
         * Contextual spelling of a closing parenthesis.
         */
        R_PAREN;

        /**
         * Returns the fixture specification for the selected constant.
         *
         * @return the specification associated with the constant
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return switch (this) {
                case EOF -> KindSpec.eof();
                case UNKNOWN -> KindSpec.errorToken();
                case ERROR -> KindSpec.errorNode();
                case L_PAREN -> KindSpec.keyword("(");
                case R_PAREN -> KindSpec.contextual(")");
            };
        }
    }

    /**
     * Declares two non-contextual fixed kinds with the same spelling.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum DuplicateFixedTextKind implements KindDeclaration {
        /**
         * End-of-input role.
         */
        EOF,
        /**
         * Error-token role.
         */
        UNKNOWN,
        /**
         * Error-node role.
         */
        ERROR,
        /**
         * First duplicate fixed-text kind.
         */
        FIRST,
        /**
         * Second duplicate fixed-text kind.
         */
        SECOND;

        /**
         * Returns the fixture specification for the selected constant.
         *
         * @return the specification associated with the constant
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return switch (this) {
                case EOF -> KindSpec.eof();
                case UNKNOWN -> KindSpec.errorToken();
                case ERROR -> KindSpec.errorNode();
                case FIRST, SECOND -> KindSpec.fixed("+");
            };
        }
    }

    /**
     * Uses an ASCII simple name containing the Turkish locale-sensitive letter {@code I}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Ident implements KindDeclaration {
        /**
         * Sole declaration.
         */
        TOKEN;

        /**
         * Returns an ordinary token specification.
         *
         * @return a token specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return KindSpec.token();
        }
    }

    /**
     * Uses a non-ASCII simple name that cannot form an implicit namespace.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("UnicodeInCode")
    private enum Größe implements KindDeclaration {
        /**
         * Sole declaration.
         */
        TOKEN;

        /**
         * Returns an ordinary token specification.
         *
         * @return a token specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return KindSpec.token();
        }
    }
}
