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

package de.splatgames.aether.nodes;

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindRegistry;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.kind.Vocabulary;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.LexCodes;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.source.SourceLimits;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.TriviaPolicy;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies language builder validation, defaults, reuse and copying.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LanguageBuilderTest {

    @Test
    @DisplayName("builder rejects null fixed language components by parameter name")
    void rejectsNullFixedComponents() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Language.builder(null, LanguageTestSupport.KINDS.vocabulary(),
                                LanguageTestSupport.LEXER))
                        .withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Language.builder("tiny", (de.splatgames.aether.nodes.kind.Vocabulary) null,
                                LanguageTestSupport.LEXER))
                        .withMessage("vocabulary"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Language.builder("tiny", LanguageTestSupport.KINDS.vocabulary(), null))
                        .withMessage("lexer"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Language.builder("tiny", (EnumKinds<LanguageTestSupport.TinyKind>) null,
                                LanguageTestSupport.LEXER))
                        .withMessage("kinds"));
    }

    @Test
    @DisplayName("builder rejects a blank language name")
    void rejectsBlankName() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Language.builder(
                        "   ", LanguageTestSupport.KINDS.vocabulary(), LanguageTestSupport.LEXER))
                .withMessage("name must not be blank");
    }

    @Test
    @DisplayName("enum mapping builder uses the mapping's cached vocabulary")
    void usesEnumKindsVocabulary() {
        final Language language = Language.builder(
                "tiny", LanguageTestSupport.KINDS, LanguageTestSupport.LEXER).build();

        assertThat(language.vocabulary()).isSameAs(LanguageTestSupport.KINDS.vocabulary());
    }

    @Test
    @DisplayName("tree accepts an enum node constant, including one with a constant class body")
    void treeAcceptsEnumRoot() {
        final Language language = Language.builder(
                        "tiny", LanguageTestSupport.KINDS, LanguageTestSupport.LEXER)
                .tree(LanguageTestSupport.TinyKind.ROOT,
                        LanguageTestSupport.TinyGrammar::new,
                        LanguageTestSupport.TinyGrammar::file)
                .build();

        assertThat(language.rootKind())
                .isSameAs(LanguageTestSupport.kind(LanguageTestSupport.TinyKind.ROOT));
    }

    @Test
    @DisplayName("enum tree rejects null arguments in declaration order")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void treeEnumRejectsNulls() {
        final Language.Builder builder = Language.builder(
                "tiny", LanguageTestSupport.KINDS, LanguageTestSupport.LEXER);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> builder.tree(
                        (LanguageTestSupport.TinyKind) null,
                        LanguageTestSupport.TinyGrammar::new,
                        LanguageTestSupport.TinyGrammar::file)).withMessage("root"),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.tree(
                        LanguageTestSupport.TinyKind.ROOT,
                        null,
                        LanguageTestSupport.TinyGrammar::file)).withMessage("grammar"),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.tree(
                        LanguageTestSupport.TinyKind.ROOT,
                        LanguageTestSupport.TinyGrammar::new,
                        null)).withMessage("entry"));
    }

    @Test
    @DisplayName("enum tree rejects a token declaration through the existing root validation")
    void treeEnumRejectsTokenConstant() {
        final Language.Builder builder = Language.builder(
                "tiny", LanguageTestSupport.KINDS, LanguageTestSupport.LEXER);

        assertThatIllegalArgumentException().isThrownBy(() -> builder.tree(
                        LanguageTestSupport.TinyKind.IDENT,
                        LanguageTestSupport.TinyGrammar::new,
                        LanguageTestSupport.TinyGrammar::file))
                .withMessage("root must be a node kind: tinykind:IDENT");
    }

    @Test
    @DisplayName("enum tree rejects a declaration enum absent from the language registry")
    void treeEnumRejectsUnregisteredEnum() {
        final Language.Builder builder = Language.builder(
                "tiny", LanguageTestSupport.KINDS, LanguageTestSupport.LEXER);

        assertThatIllegalArgumentException().isThrownBy(() -> builder.tree(
                        UnregisteredKind.ROOT,
                        LanguageTestSupport.TinyGrammar::new,
                        LanguageTestSupport.TinyGrammar::file))
                .withMessage("root's declaration enum " + UnregisteredKind.class.getName()
                        + " is not registered in the language's kind registry");
    }

    @Test
    @DisplayName("enum tree resolves through an enum registered in a hand-built vocabulary")
    void treeEnumWorksWithVocabularyBuilder() {
        final KindRegistry registry = KindRegistry.create();
        final EnumKinds<LanguageTestSupport.TinyKind> kinds = registry.register(
                "hand", LanguageTestSupport.TinyKind.class);
        final Vocabulary vocabulary = Vocabulary.builder(registry)
                .eof(kinds.kind(LanguageTestSupport.TinyKind.EOF))
                .errorToken(kinds.kind(LanguageTestSupport.TinyKind.UNKNOWN))
                .errorNode(kinds.kind(LanguageTestSupport.TinyKind.ERROR))
                .build();
        final Lexer lexer = context -> {
            context.advanceCodePoint();
            return kinds.kind(LanguageTestSupport.TinyKind.UNKNOWN);
        };
        final Language language = Language.builder("tiny", vocabulary, lexer)
                .tree(LanguageTestSupport.TinyKind.ROOT,
                        LanguageTestSupport.TinyGrammar::new,
                        LanguageTestSupport.TinyGrammar::file)
                .build();

        assertThat(language.rootKind()).isSameAs(kinds.kind(LanguageTestSupport.TinyKind.ROOT));
    }

    @Test
    @DisplayName("tree rejects a token kind")
    void rejectsTokenRoot() {
        final Language.Builder builder = Language.builder(
                "tiny", LanguageTestSupport.KINDS, LanguageTestSupport.LEXER);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> builder.tree(
                        LanguageTestSupport.kind(LanguageTestSupport.TinyKind.IDENT),
                        LanguageTestSupport.TinyGrammar::new,
                        LanguageTestSupport.TinyGrammar::file))
                .withMessageContaining("must be a node kind");
    }

    @Test
    @DisplayName("tree rejects a kind from a foreign registry")
    void rejectsForeignRoot() {
        final EnumKinds<LanguageTestSupport.TinyKind> foreign =
                EnumKinds.of(LanguageTestSupport.TinyKind.class);
        final Language.Builder builder = Language.builder(
                "tiny", LanguageTestSupport.KINDS, LanguageTestSupport.LEXER);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> builder.tree(
                        foreign.kind(LanguageTestSupport.TinyKind.ROOT),
                        LanguageTestSupport.TinyGrammar::new,
                        LanguageTestSupport.TinyGrammar::file))
                .withMessage("root belongs to a foreign kind registry");
    }

    @Test
    @DisplayName("tree language rejects a restricted lexer range at build time")
    void rejectsRangeForTreeLanguage() {
        final Language.Builder builder = LanguageTestSupport.builder()
                .lexOptions(LexOptions.defaults().withRange(0, 2));

        assertThatIllegalArgumentException()
                .isThrownBy(builder::build)
                .withMessage("a language with a tree entry must not restrict the lexer range");
    }

    @Test
    @DisplayName("empty framework explain command is rejected at build time")
    void rejectsEmptyFrameworkExplainCommand() {
        final Language.Builder builder = LanguageTestSupport.builder().explainCommand("");

        assertThatIllegalArgumentException()
                .isThrownBy(builder::build)
                .withMessage("explainCommand must not be empty");
    }

    @Test
    @DisplayName("reusable builder creates independent languages with equal behavior")
    void buildsTwice() {
        final Language.Builder builder = LanguageTestSupport.builder();

        final Language first = builder.build();
        final Language second = builder.build();

        assertAll(
                () -> assertThat(first).isNotSameAs(second),
                () -> assertThat(first.parse("a + b").valueOrThrow().text()).isEqualTo("a + b"),
                () -> assertThat(second.parse("a + b").valueOrThrow().text()).isEqualTo("a + b"));
    }

    @Test
    @DisplayName("toBuilder preserves every configured facade setting")
    void copiesEverySetting() {
        final LexOptions lexOptions = LexOptions.defaults().withMaxTokens(128);
        final ParseOptions parseOptions = ParseOptions.defaults().withFuel(256);
        final TriviaPolicy triviaPolicy = TriviaPolicy.sameLine();
        final DiagnosticPolicy policy = DiagnosticPolicy.builder().errorLimit(4).build();
        final SourceLoader loader = SourceLoader.strict().withMaxBytes(128);
        final SourceLimits limits = SourceLimits.defaults().withMaxUnitLength(128);
        final Language original = LanguageTestSupport.builder()
                .lexOptions(lexOptions)
                .parseOptions(parseOptions)
                .triviaPolicy(triviaPolicy)
                .diagnosticPolicy(policy)
                .loader(loader)
                .sourceLimits(limits)
                .explainCommand("tiny --explain")
                .build();

        final Language copy = original.toBuilder().build();

        assertAll(
                () -> assertThat(copy).isNotSameAs(original),
                () -> assertThat(copy.name()).isEqualTo("tiny"),
                () -> assertThat(copy.vocabulary()).isSameAs(original.vocabulary()),
                () -> assertThat(copy.registry()).isSameAs(original.registry()),
                () -> assertThat(copy.lexer()).isSameAs(original.lexer()),
                () -> assertThat(copy.rootKind()).isSameAs(original.rootKind()),
                () -> assertThat(copy.lexOptions()).isSameAs(lexOptions),
                () -> assertThat(copy.parseOptions()).isSameAs(parseOptions),
                () -> assertThat(copy.triviaPolicy()).isSameAs(triviaPolicy),
                () -> assertThat(copy.diagnosticPolicy()).isSameAs(policy),
                () -> assertThat(copy.loader()).isSameAs(loader),
                () -> assertThat(copy.sourceLimits()).isSameAs(limits),
                () -> assertThat(copy.codeSpace()).isNull(),
                () -> assertThat(copy.codes()).isSameAs(original.codes()),
                () -> assertThat(copy.parse("a").valueOrThrow().text()).isEqualTo("a"),
                () -> assertThat(copy.parse("?").render())
                        .contains("for more information about this error, try `tiny --explain AN0100`"));
    }

    @Test
    @DisplayName("untouched builder exposes all documented defaults")
    void usesDefaults() {
        final Language language = Language.builder(
                "tiny", LanguageTestSupport.KINDS, LanguageTestSupport.LEXER).build();

        assertAll(
                () -> assertThat(language.lexOptions()).isSameAs(LexOptions.defaults()),
                () -> assertThat(language.parseOptions()).isSameAs(ParseOptions.defaults()),
                () -> assertThat(language.diagnosticPolicy()).isSameAs(DiagnosticPolicy.DEFAULT),
                () -> assertThat(language.loader()).isEqualTo(SourceLoader.strict()),
                () -> assertThat(language.sourceLimits()).isEqualTo(SourceLimits.defaults()),
                () -> assertThat(language.rootKind()).isNull(),
                () -> assertThat(language.hasTreeEntry()).isFalse(),
                () -> assertThat(language.codeSpace()).isNull());
    }

    @Test
    @DisplayName("language and builder string forms are bounded configuration summaries")
    void summarizesConfiguration() {
        final Language treeLanguage = LanguageTestSupport.language();
        final Language valueLanguage = LanguageTestSupport.valueLanguage();

        final int codes = frameworkCodeCount();

        assertAll(
                () -> assertThat(treeLanguage)
                        .hasToString("Language[name=tiny, root=tinykind:ROOT, codes=" + codes + "]"),
                () -> assertThat(valueLanguage)
                        .hasToString("Language[name=tiny, root=<none>, codes=" + codes + "]"),
                () -> assertThat(LanguageTestSupport.builder())
                        .hasToString("Language.Builder[name=tiny]"));
    }

    @Test
    @DisplayName("builder setters reject null values by parameter name")
    void settersRejectNulls() {
        final Language.Builder builder = Language.builder(
                "tiny", LanguageTestSupport.KINDS, LanguageTestSupport.LEXER);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> builder.lexOptions(null))
                        .withMessage("options"),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.parseOptions(null))
                        .withMessage("options"),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.triviaPolicy(null))
                        .withMessage("policy"),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.diagnosticPolicy(null))
                        .withMessage("policy"),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.renderer(null))
                        .withMessage("renderer"),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.loader(null))
                        .withMessage("loader"),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.sourceLimits(null))
                        .withMessage("limits"));
    }

    /**
     * Declares a root whose enum is intentionally absent from the language registry.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum UnregisteredKind implements KindDeclaration {

        /**
         * Unregistered node declaration.
         */
        ROOT(KindSpec.node());

        /**
         * Immutable registration properties.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates the unregistered declaration.
         *
         * @param spec the immutable kind properties
         */
        UnregisteredKind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns immutable kind properties.
         *
         * @return the declaration specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }

    /**
     * Supplies one tiny language shared by facade tests without depending on the testkit module.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class LanguageTestSupport {

        /**
         * Complete enum mapping and vocabulary for the test language.
         */
        @NotNull
        static final EnumKinds<TinyKind> KINDS = EnumKinds.of(TinyKind.class);

        /**
         * Lossless scanner with explicit lexical diagnostics for unknown and unterminated input.
         */
        @NotNull
        static final Lexer LEXER = context -> {
            if (context.eatIf(CharClass.ASCII_IDENT_START)) {
                context.eatWhile(CharClass.ASCII_IDENT_PART);
                return kind(TinyKind.IDENT);
            }
            if (context.eatIf(CharClass.ASCII_DIGIT)) {
                context.eatWhile(CharClass.ASCII_DIGIT);
                return kind(TinyKind.NUMBER);
            }
            if (context.eatIf(CharClass.PATTERN_WHITE_SPACE)) {
                context.eatWhile(CharClass.PATTERN_WHITE_SPACE);
                return kind(TinyKind.WHITESPACE);
            }
            if (context.eat('+')) {
                return kind(TinyKind.PLUS);
            }
            if (context.eat('"')) {
                if (!context.eatThrough("\"")) {
                    context.error(LexCodes.UNTERMINATED,
                            LexCodes.UNTERMINATED.template().bind(Arg.text("construct", "string literal")));
                }
                return kind(TinyKind.STRING);
            }
            context.advanceCodePoint();
            context.error(LexCodes.UNEXPECTED_CHARACTER,
                    LexCodes.UNEXPECTED_CHARACTER.template().bind(Arg.code("char", context.lexeme())));
            return kind(TinyKind.UNKNOWN);
        };

        /**
         * Prevents construction of the static test fixture.
         */
        private LanguageTestSupport() {
        }

        /**
         * Creates a fresh builder with the flat tree grammar installed.
         *
         * @return a reusable tiny-language builder
         */
        @NotNull
        static Language.Builder builder() {
            return Language.builder("tiny", KINDS, LEXER)
                    .tree(kind(TinyKind.ROOT), TinyGrammar::new, TinyGrammar::file);
        }

        /**
         * Creates the standard tree language.
         *
         * @return an immutable tiny-language facade
         */
        @NotNull
        static Language language() {
            return builder().build();
        }

        /**
         * Creates the standard value-only language.
         *
         * @return an immutable value-language facade
         */
        @NotNull
        static Language valueLanguage() {
            return Language.builder("tiny", KINDS, LEXER).build();
        }

        /**
         * Creates a standalone unit for level-two tests.
         *
         * @param text the exact source contents
         * @return a sole root unit in a new lineage
         */
        @NotNull
        static SourceUnit unit(@NotNull final String text) {
            return SourceUnit.standalone(SourceText.of("tiny.test", text));
        }

        /**
         * Resolves one enum declaration to its registered kind.
         *
         * @param declaration the test declaration
         * @return the interned syntax kind
         */
        @NotNull
        static SyntaxKind kind(@NotNull final TinyKind declaration) {
            return KINDS.kind(declaration);
        }

        /**
         * Declares token and node roles for the facade test language.
         *
         * @author Erik Pförtner
         * @since 0.1.0
         */
        @SuppressWarnings("ImmutableEnumChecker")
        enum TinyKind implements KindDeclaration {

            /**
             * Identifier token.
             */
            IDENT(KindSpec.token()),

            /**
             * Decimal integer token.
             */
            NUMBER(KindSpec.token()),

            /**
             * Plus-sign token.
             */
            PLUS(KindSpec.fixed("+")),

            /**
             * Quoted string token.
             */
            STRING(KindSpec.token()),

            /**
             * Whitespace trivia.
             */
            WHITESPACE(KindSpec.trivia()),

            /**
             * Required token used for malformed characters.
             */
            UNKNOWN(KindSpec.errorToken()),

            /**
             * Required end-of-file token.
             */
            EOF(KindSpec.eof()),

            /**
             * Driver-owned document root with a constant-specific class body.
             */
            ROOT(KindSpec.node()) { },

            /**
             * Expression node used by relexing and recovery tests.
             */
            BINARY(KindSpec.node()),

            /**
             * Required parser fallback node.
             */
            ERROR(KindSpec.errorNode());

            /**
             * Immutable properties copied during registration.
             */
            @NotNull
            private final KindSpec spec;

            /**
             * Creates one test declaration.
             *
             * @param spec the immutable kind properties
             */
            TinyKind(@NotNull final KindSpec spec) {
                this.spec = spec;
            }

            /**
             * Returns immutable kind properties.
             *
             * @return the declaration specification
             */
            @NotNull
            @Override
            public KindSpec spec() {
                return this.spec;
            }
        }

        /**
         * Implements flat tree and small value entries directly on the parser primitive.
         *
         * @author Erik Pförtner
         * @since 0.1.0
         */
        static final class TinyGrammar {

            /**
             * Parser cursor owned by the active run.
             */
            @NotNull
            private final Parser parser;

            /**
             * Captures one active parser cursor.
             *
             * @param parser the active parser
             */
            TinyGrammar(@NotNull final Parser parser) {
                this.parser = parser;
            }

            /**
             * Consumes every significant token under the driver-owned root.
             */
            void file() {
                while (!this.parser.atEof()) {
                    this.parser.bump();
                }
            }

            /**
             * Consumes the file and then reports a missing plus token at EOF.
             */
            void fileThenExpectPlus() {
                this.file();
                this.parser.expect(kind(TinyKind.PLUS));
            }

            /**
             * Parses one decimal number.
             *
             * @return the parsed long, or {@code null} after an expected-token error
             */
            @Nullable
            Long number() {
                if (!this.parser.at(kind(TinyKind.NUMBER))) {
                    this.parser.errorExpected();
                    return null;
                }
                final long value = Long.parseLong(this.parser.currentText());
                this.parser.bump();
                return value;
            }

            /**
             * Evaluates a left-to-right sum of decimal numbers.
             *
             * @return the sum, or {@code null} after malformed syntax
             */
            @Nullable
            Long expression() {
                final Long first = this.number();
                if (first == null) {
                    return null;
                }
                long value = first;
                while (this.parser.eat(kind(TinyKind.PLUS))) {
                    final Long right = this.number();
                    if (right == null) {
                        return null;
                    }
                    value += right;
                }
                return value;
            }

            /**
             * Returns no value and emits no diagnostic.
             *
             * @return always {@code null}
             */
            @Nullable
            Long nothing() {
                return null;
            }

            /**
             * Reports one syntax error and returns no value.
             *
             * @return always {@code null}
             */
            @Nullable
            Long errorNothing() {
                this.parser.error("expected a value");
                return null;
            }

            /**
             * Violates the parser contract by consuming EOF.
             *
             * @return never returns normally
             */
            @Nullable
            Long bug() {
                while (!this.parser.atEof()) {
                    this.parser.bump();
                }
                this.parser.bump();
                return null;
            }

            /**
             * Propagates an application exception unchanged.
             *
             * @return never returns normally
             * @throws IllegalStateException always with the test sentinel message
             */
            @Nullable
            Long throwsBoom() {
                throw new IllegalStateException("boom");
            }
        }
    }

    /**
     * Returns the number of codes a language registers when it declares none of its own.
     *
     * <p>The string form states what a language configured, not how many codes the framework happens to ship; the
     * exact set is pinned by the code lock files.
     *
     * @return the framework code count
     */
    private static int frameworkCodeCount() {
        return Language.builder("baseline", LanguageTestSupport.KINDS, LanguageTestSupport.LEXER)
                .build()
                .codes()
                .codes()
                .size();
    }
}
