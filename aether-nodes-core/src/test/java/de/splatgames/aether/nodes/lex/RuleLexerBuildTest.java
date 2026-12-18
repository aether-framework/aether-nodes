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

package de.splatgames.aether.nodes.lex;

import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies rule-lexer builder lifecycle, local validation and cross-rule validation order.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RuleLexerBuildTest {

    @Test
    @DisplayName("builder rejects a null vocabulary with its parameter name")
    void rejectsNullVocabulary() {
        assertThatNullPointerException()
                .isThrownBy(() -> RuleLexer.builder((de.splatgames.aether.nodes.kind.Vocabulary) null))
                .withMessage("vocabulary");
    }

    @Test
    @DisplayName("enum builder rejects null mappings and mappings without required vocabulary roles")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsInvalidEnumMappings() {
        final EnumKinds<MissingRolesKind> missing = EnumKinds.of(MissingRolesKind.class);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> RuleLexer.builder((EnumKinds<RuleKind>) null))
                        .withMessage("kinds"),
                () -> assertThatIllegalStateException().isThrownBy(() -> RuleLexer.builder(missing))
                        .withMessage("enum " + MissingRolesKind.class.getName() + " declares no eof kind"));
    }

    @Test
    @DisplayName("enum builder rejects every null reference argument by name")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void enumBuilderRejectsNullArguments() {
        final RuleLexer.EnumBuilder<RuleKind> identifiers = enumFresh();
        final RuleLexer.EnumBuilder<RuleKind> whitespace = enumFresh();
        final RuleLexer.EnumBuilder<RuleKind> newlines = enumFresh();
        final RuleLexer.EnumBuilder<RuleKind> line = enumFresh();
        final RuleLexer.EnumBuilder<RuleKind> block = enumFresh();
        final RuleLexer.EnumBuilder<RuleKind> quoted = enumFresh();
        final RuleLexer.EnumBuilder<RuleKind> number = enumFresh();
        final RuleLexer.EnumBuilder<RuleKind> custom = enumFresh();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> identifiers.identifiers(
                        null, CharClass.ASCII_IDENT_PART, RuleKind.IDENT)).withMessage("start"),
                () -> assertThatNullPointerException().isThrownBy(() -> identifiers.identifiers(
                        CharClass.ASCII_IDENT_START, null, RuleKind.IDENT)).withMessage("part"),
                () -> assertThatNullPointerException().isThrownBy(() -> identifiers.identifiers(
                        CharClass.ASCII_IDENT_START, CharClass.ASCII_IDENT_PART, null)).withMessage("kind"),
                () -> assertThatNullPointerException().isThrownBy(() -> whitespace.whitespace(
                        null, RuleKind.WHITESPACE)).withMessage("chars"),
                () -> assertThatNullPointerException().isThrownBy(() -> whitespace.whitespace(
                        CharClass.HORIZONTAL_SPACE, null)).withMessage("kind"),
                () -> assertThatNullPointerException().isThrownBy(() -> newlines.newlines(null))
                        .withMessage("kind"),
                () -> assertThatNullPointerException().isThrownBy(() -> line.lineComment(null, RuleKind.LINE_COMMENT))
                        .withMessage("prefix"),
                () -> assertThatNullPointerException().isThrownBy(() -> line.lineComment("//", null))
                        .withMessage("kind"),
                () -> assertThatNullPointerException().isThrownBy(() -> block.blockComment(
                        null, "*/", false, RuleKind.BLOCK_COMMENT)).withMessage("open"),
                () -> assertThatNullPointerException().isThrownBy(() -> block.blockComment(
                        "/*", null, false, RuleKind.BLOCK_COMMENT)).withMessage("close"),
                () -> assertThatNullPointerException().isThrownBy(() -> block.blockComment(
                        "/*", "*/", false, null)).withMessage("kind"),
                () -> assertThatNullPointerException().isThrownBy(() -> quoted.quoted('"', '\\', false, null))
                        .withMessage("kind"),
                () -> assertThatNullPointerException().isThrownBy(() -> number.number(null, RuleKind.NUMBER))
                        .withMessage("shape"),
                () -> assertThatNullPointerException().isThrownBy(() -> number.number(
                        NumberShape.decimalInteger(), null)).withMessage("kind"),
                () -> assertThatNullPointerException().isThrownBy(() -> custom.custom(
                        null, context -> RuleKind.kind(RuleKind.IDENT))).withMessage("firstChars"),
                () -> assertThatNullPointerException().isThrownBy(() -> custom.custom(
                        CharClass.ASCII_LETTER, null)).withMessage("scanner"));
    }

    @Test
    @DisplayName("enum builder lifecycle failure precedes argument validation")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void enumBuilderChecksClosedLifecycleFirst() {
        final RuleLexer.EnumBuilder<RuleKind> builder = enumFresh().punctuation();
        assertThat(builder.build()).isNotNull();
        final List<Runnable> calls = List.of(
                builder::punctuation,
                () -> builder.identifiers(null, null, null),
                () -> builder.whitespace(null, null),
                () -> builder.newlines(null),
                () -> builder.lineComment(null, null),
                () -> builder.blockComment(null, null, false, null),
                () -> builder.quoted('\n', -2, false, null),
                () -> builder.number(null, null),
                () -> builder.custom(null, null));

        for (final Runnable call : calls) {
            assertThatIllegalStateException().isThrownBy(call::run)
                    .withMessage("rule lexer builder was already built");
        }
    }

    @Test
    @DisplayName("enum builder toString reports rules and lifecycle exactly")
    void enumBuilderRendersExactString() {
        final RuleLexer.EnumBuilder<RuleKind> builder = enumFresh()
                .punctuation()
                .identifiers(CharClass.ASCII_IDENT_START, CharClass.ASCII_IDENT_PART, RuleKind.IDENT);
        assertThat(builder.toString()).isEqualTo(
                "RuleLexer.EnumBuilder[rules=punctuation, identifiers, built=false]");
        assertThat(builder.build()).isNotNull();

        assertThat(builder.toString()).isEqualTo(
                "RuleLexer.EnumBuilder[rules=punctuation, identifiers, built=true]");
    }

    @Test
    @DisplayName("build rejects an empty rule set")
    void rejectsEmptyRuleSet() {
        assertThatIllegalStateException()
                .isThrownBy(() -> RuleLexer.builder(RuleKind.KINDS.vocabulary()).build())
                .withMessage("no lexer rule was added");
    }

    @Test
    @DisplayName("build is single use and all mutators reject calls after success")
    void rejectsUseAfterBuild() {
        final RuleLexer.Builder builder = RuleLexer.builder(RuleKind.KINDS.vocabulary()).punctuation();
        final Lexer builtLexer = builder.build();
        assertThat(builtLexer).isNotNull();

        final List<Runnable> calls = List.of(
                () -> assertThat(builder.build()).isNotNull(),
                builder::punctuation,
                () -> builder.identifiers(CharClass.ASCII_IDENT_START, CharClass.ASCII_IDENT_PART,
                        RuleKind.kind(RuleKind.IDENT)),
                () -> builder.whitespace(CharClass.HORIZONTAL_SPACE, RuleKind.kind(RuleKind.WHITESPACE)),
                () -> builder.newlines(RuleKind.kind(RuleKind.NEWLINE)),
                () -> builder.lineComment("//", RuleKind.kind(RuleKind.LINE_COMMENT)),
                () -> builder.blockComment("/*", "*/", false, RuleKind.kind(RuleKind.BLOCK_COMMENT)),
                () -> builder.quoted('"', '\\', false, RuleKind.kind(RuleKind.STRING)),
                () -> builder.number(NumberShape.decimalInteger(), RuleKind.kind(RuleKind.NUMBER)),
                () -> builder.custom(CharClass.of("@"), cx -> RuleKind.kind(RuleKind.IDENT)));

        for (final Runnable call : calls) {
            assertThatIllegalStateException()
                    .isThrownBy(call::run)
                    .withMessage("rule lexer builder was already built");
        }
    }

    @Test
    @DisplayName("single-category rules reject a duplicate registration immediately")
    void rejectsDuplicateSingleCategories() {
        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(() ->
                                RuleLexer.builder(RuleKind.KINDS.vocabulary()).punctuation().punctuation())
                        .withMessageContaining("punctuation"),
                () -> assertThatIllegalStateException().isThrownBy(() ->
                                RuleLexer.builder(RuleKind.KINDS.vocabulary())
                                        .identifiers(CharClass.ASCII_IDENT_START, CharClass.ASCII_IDENT_PART,
                                                RuleKind.kind(RuleKind.IDENT))
                                        .identifiers(CharClass.ASCII_IDENT_START, CharClass.ASCII_IDENT_PART,
                                                RuleKind.kind(RuleKind.IDENT)))
                        .withMessageContaining("identifiers"),
                () -> assertThatIllegalStateException().isThrownBy(() ->
                                RuleLexer.builder(RuleKind.KINDS.vocabulary())
                                        .whitespace(CharClass.HORIZONTAL_SPACE, RuleKind.kind(RuleKind.WHITESPACE))
                                        .whitespace(CharClass.HORIZONTAL_SPACE, RuleKind.kind(RuleKind.WHITESPACE)))
                        .withMessageContaining("whitespace"),
                () -> assertThatIllegalStateException().isThrownBy(() ->
                                RuleLexer.builder(RuleKind.KINDS.vocabulary())
                                        .newlines(RuleKind.kind(RuleKind.NEWLINE))
                                        .newlines(RuleKind.kind(RuleKind.NEWLINE)))
                        .withMessageContaining("newlines"),
                () -> assertThatIllegalStateException().isThrownBy(() ->
                                RuleLexer.builder(RuleKind.KINDS.vocabulary())
                                        .number(NumberShape.decimalInteger(), RuleKind.kind(RuleKind.NUMBER))
                                        .number(NumberShape.decimalInteger(), RuleKind.kind(RuleKind.NUMBER)))
                        .withMessageContaining("number"));
    }

    @Test
    @DisplayName("every public reference argument rejects null at its configuration call")
    void rejectsNullArguments() {
        final RuleLexer.Builder identifiers = fresh();
        final RuleLexer.Builder whitespace = fresh();
        final RuleLexer.Builder newlines = fresh();
        final RuleLexer.Builder line = fresh();
        final RuleLexer.Builder block = fresh();
        final RuleLexer.Builder quoted = fresh();
        final RuleLexer.Builder number = fresh();
        final RuleLexer.Builder custom = fresh();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() ->
                                identifiers.identifiers(null, CharClass.ASCII_IDENT_PART,
                                        RuleKind.kind(RuleKind.IDENT)))
                        .withMessage("start"),
                () -> assertThatNullPointerException().isThrownBy(() ->
                                identifiers.identifiers(CharClass.ASCII_IDENT_START, null,
                                        RuleKind.kind(RuleKind.IDENT)))
                        .withMessage("part"),
                () -> assertThatNullPointerException().isThrownBy(() ->
                                identifiers.identifiers(CharClass.ASCII_IDENT_START,
                                        CharClass.ASCII_IDENT_PART, null))
                        .withMessage("kind"),
                () -> assertThatNullPointerException().isThrownBy(() ->
                                whitespace.whitespace(null, RuleKind.kind(RuleKind.WHITESPACE)))
                        .withMessage("chars"),
                () -> assertThatNullPointerException().isThrownBy(() ->
                                whitespace.whitespace(CharClass.HORIZONTAL_SPACE, null))
                        .withMessage("kind"),
                () -> assertThatNullPointerException().isThrownBy(() -> newlines.newlines(null))
                        .withMessage("kind"),
                () -> assertThatNullPointerException().isThrownBy(() ->
                                line.lineComment(null, RuleKind.kind(RuleKind.LINE_COMMENT)))
                        .withMessage("prefix"),
                () -> assertThatNullPointerException().isThrownBy(() -> line.lineComment("//", null))
                        .withMessage("kind"),
                () -> assertThatNullPointerException().isThrownBy(() ->
                                block.blockComment(null, "*/", false, RuleKind.kind(RuleKind.BLOCK_COMMENT)))
                        .withMessage("open"),
                () -> assertThatNullPointerException().isThrownBy(() ->
                                block.blockComment("/*", null, false, RuleKind.kind(RuleKind.BLOCK_COMMENT)))
                        .withMessage("close"),
                () -> assertThatNullPointerException().isThrownBy(() ->
                                block.blockComment("/*", "*/", false, null))
                        .withMessage("kind"),
                () -> assertThatNullPointerException().isThrownBy(() -> quoted.quoted('"', '\\', false, null))
                        .withMessage("kind"),
                () -> assertThatNullPointerException().isThrownBy(() ->
                                number.number(null, RuleKind.kind(RuleKind.NUMBER)))
                        .withMessage("shape"),
                () -> assertThatNullPointerException().isThrownBy(() ->
                                number.number(NumberShape.decimalInteger(), null))
                        .withMessage("kind"),
                () -> assertThatNullPointerException().isThrownBy(() ->
                                custom.custom(null, cx -> RuleKind.kind(RuleKind.IDENT)))
                        .withMessage("firstChars"),
                () -> assertThatNullPointerException().isThrownBy(() ->
                                custom.custom(CharClass.ASCII_LETTER, null))
                        .withMessage("scanner"));
    }

    @Test
    @DisplayName("provably empty first-character classes are rejected at registration")
    void rejectsProvablyEmptyClasses() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> fresh()
                                .identifiers(CharClass.NONE, CharClass.ASCII_IDENT_PART,
                                        RuleKind.kind(RuleKind.IDENT)))
                        .withMessageContaining("identifier start"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> fresh()
                                .identifiers(CharClass.ASCII_IDENT_START, CharClass.NONE,
                                        RuleKind.kind(RuleKind.IDENT)))
                        .withMessageContaining("identifier part"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> fresh()
                                .whitespace(CharClass.NONE, RuleKind.kind(RuleKind.WHITESPACE)))
                        .withMessageContaining("whitespace"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> fresh()
                                .custom(CharClass.NONE, cx -> RuleKind.kind(RuleKind.IDENT)))
                        .withMessageContaining("custom firstChars"));
    }

    @Test
    @DisplayName("comment delimiter validation rejects empty, multiline and ambiguous nested forms")
    void rejectsInvalidCommentDelimiters() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> fresh()
                                .lineComment("", RuleKind.kind(RuleKind.LINE_COMMENT)))
                        .withMessageContaining("empty"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> fresh()
                                .lineComment("//\n", RuleKind.kind(RuleKind.LINE_COMMENT)))
                        .withMessageContaining("LF or CR"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> fresh()
                                .blockComment("", "*/", false, RuleKind.kind(RuleKind.BLOCK_COMMENT)))
                        .withMessageContaining("empty"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> fresh()
                                .blockComment("/*", "", false, RuleKind.kind(RuleKind.BLOCK_COMMENT)))
                        .withMessageContaining("empty"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> fresh()
                                .blockComment("/*\r", "*/", false, RuleKind.kind(RuleKind.BLOCK_COMMENT)))
                        .withMessageContaining("LF or CR"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> fresh()
                                .blockComment("/*", "*/\n", false, RuleKind.kind(RuleKind.BLOCK_COMMENT)))
                        .withMessageContaining("LF or CR"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> fresh()
                                .blockComment("/*", "/*", true, RuleKind.kind(RuleKind.BLOCK_COMMENT)))
                        .withMessageContaining("must differ"));
    }

    @Test
    @DisplayName("quoted rule validation rejects line, surrogate, equal and out-of-range delimiters")
    void rejectsInvalidQuotedConfiguration() {
        final int[] invalidEscapes = {-2, 0x10000, '\n', '\r', 0xD800, 0xDFFF, '"'};

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                                fresh().quoted('\n', '\\', false, RuleKind.kind(RuleKind.STRING)))
                        .withMessageContaining("quote"),
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                                fresh().quoted('\r', '\\', false, RuleKind.kind(RuleKind.STRING)))
                        .withMessageContaining("quote"),
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                                fresh().quoted('\uD800', '\\', false, RuleKind.kind(RuleKind.STRING)))
                        .withMessageContaining("quote"));
        for (final int escape : invalidEscapes) {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> fresh().quoted('"', escape, false, RuleKind.kind(RuleKind.STRING)))
                    .withMessageContaining("escape");
        }
    }

    @Test
    @DisplayName("every kind-taking rule rejects node, virtual, EOF and foreign token kinds at build")
    void rejectsInvalidKindsForEveryRule() {
        final List<Function<SyntaxKind, RuleLexer.Builder>> registrations = kindRegistrations();
        final List<SyntaxKind> invalid = List.of(
                RuleKind.kind(RuleKind.FILE),
                RuleKind.kind(RuleKind.VIRTUAL),
                RuleKind.kind(RuleKind.EOF),
                ForeignKind.KINDS.kind(ForeignKind.TOKEN));

        for (final Function<SyntaxKind, RuleLexer.Builder> registration : registrations) {
            for (final SyntaxKind kind : invalid) {
                assertThatIllegalStateException()
                        .isThrownBy(() -> registration.apply(kind).build())
                        .withMessageContaining(kind.qualifiedName());
            }
        }
    }

    @Test
    @DisplayName("kind validation follows registration order before vocabulary-dependent checks")
    void validatesKindsInRegistrationOrder() {
        final RuleLexer.Builder builder = fresh()
                .whitespace(CharClass.HORIZONTAL_SPACE, RuleKind.kind(RuleKind.FILE))
                .newlines(RuleKind.kind(RuleKind.EOF));

        assertThatIllegalStateException()
                .isThrownBy(builder::build)
                .withMessageContaining("whitespace kind")
                .withMessageContaining(RuleKind.kind(RuleKind.FILE).qualifiedName());
    }

    @Test
    @DisplayName("punctuation requires a fixed non-keyword token in the vocabulary")
    void rejectsEmptyVocabularyPunctuation() {
        assertThat(NoPunctuationKind.KINDS.vocabulary().punctuation()).isEmpty();

        assertThatIllegalStateException()
                .isThrownBy(() -> RuleLexer.builder(NoPunctuationKind.KINDS.vocabulary())
                        .punctuation()
                        .build())
                .withMessageContaining("KindSpec.fixed");
    }

    @Test
    @DisplayName("duplicate repeatable delimiter keys are rejected during build")
    void rejectsDuplicateDelimiterKeys() {
        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(() -> fresh()
                                .quoted('"', '\\', false, RuleKind.kind(RuleKind.STRING))
                                .quoted('"', -1, true, RuleKind.kind(RuleKind.STRING))
                                .build())
                        .withMessageContaining("duplicate quoted"),
                () -> assertThatIllegalStateException().isThrownBy(() -> fresh()
                                .lineComment("//", RuleKind.kind(RuleKind.LINE_COMMENT))
                                .lineComment("//", RuleKind.kind(RuleKind.LINE_COMMENT))
                                .build())
                        .withMessageContaining("//"),
                () -> assertThatIllegalStateException().isThrownBy(() -> fresh()
                                .blockComment("/*", "*/", false, RuleKind.kind(RuleKind.BLOCK_COMMENT))
                                .blockComment("/*", "end", false, RuleKind.kind(RuleKind.BLOCK_COMMENT))
                                .build())
                        .withMessageContaining("/*"));
    }

    @Test
    @DisplayName("identifier digits conflict with number starts regardless of registration order")
    void rejectsIdentifierNumberOverlap() {
        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(() -> fresh()
                                .identifiers(CharClass.ASCII_IDENT_PART, CharClass.ASCII_IDENT_PART,
                                        RuleKind.kind(RuleKind.IDENT))
                                .number(NumberShape.decimalInteger(), RuleKind.kind(RuleKind.NUMBER))
                                .build())
                        .withMessageContaining("ASCII digit"),
                () -> assertThatIllegalStateException().isThrownBy(() -> fresh()
                                .number(NumberShape.decimalInteger(), RuleKind.kind(RuleKind.NUMBER))
                                .identifiers(CharClass.ASCII_IDENT_PART, CharClass.ASCII_IDENT_PART,
                                        RuleKind.kind(RuleKind.IDENT))
                                .build())
                        .withMessageContaining("ASCII digit"));
    }

    @Test
    @DisplayName("newline rules reject whitespace classes containing LF or CR")
    void rejectsWhitespaceNewlineOverlap() {
        assertThatIllegalStateException()
                .isThrownBy(() -> fresh()
                        .whitespace(CharClass.PATTERN_WHITE_SPACE, RuleKind.kind(RuleKind.WHITESPACE))
                        .newlines(RuleKind.kind(RuleKind.NEWLINE))
                        .build())
                .withMessageContaining("HORIZONTAL_SPACE")
                .withMessageContaining("LINE_TERMINATOR");
    }

    @Test
    @DisplayName("horizontal whitespace and newline rules are valid together")
    void acceptsSeparatedWhitespaceAndNewlines() {
        final Lexer lexer = fresh()
                .whitespace(CharClass.HORIZONTAL_SPACE, RuleKind.kind(RuleKind.WHITESPACE))
                .newlines(RuleKind.kind(RuleKind.NEWLINE))
                .build();

        assertThat(lexer).isNotNull();
    }

    @Test
    @DisplayName("construction and build never invoke a custom scanner")
    void defersCustomScannerUntilLexing() {
        final AtomicInteger calls = new AtomicInteger();
        final Lexer lexer = fresh()
                .custom(CharClass.of("@"), cx -> {
                    calls.incrementAndGet();
                    cx.advance();
                    return RuleKind.kind(RuleKind.IDENT);
                })
                .build();

        assertThat(calls).hasValue(0);
        final TokenBuffer tokens = Tokenizer.tokenize(
                RuleKind.unit("@"), RuleKind.KINDS.vocabulary(), lexer);
        assertAll(
                () -> assertThat(tokens.size()).isEqualTo(2),
                () -> assertThat(calls).hasValue(1));
    }

    /**
     * Creates a fresh builder for the shared vocabulary.
     *
     * @return a new empty builder
     */
    @NotNull
    private static RuleLexer.Builder fresh() {
        return RuleLexer.builder(RuleKind.KINDS.vocabulary());
    }

    /**
     * Creates a fresh enum-facing builder for the shared mapping.
     *
     * @return a new empty enum builder
     */
    @NotNull
    private static RuleLexer.EnumBuilder<RuleKind> enumFresh() {
        return RuleLexer.builder(RuleKind.KINDS);
    }

    /**
     * Returns one registration function for every rule carrying a supplied kind.
     *
     * @return the registration functions in API order
     */
    @NotNull
    private static List<Function<SyntaxKind, RuleLexer.Builder>> kindRegistrations() {
        return List.of(
                kind -> fresh().identifiers(CharClass.ASCII_IDENT_START, CharClass.ASCII_IDENT_PART, kind),
                kind -> fresh().whitespace(CharClass.HORIZONTAL_SPACE, kind),
                kind -> fresh().newlines(kind),
                kind -> fresh().lineComment("//", kind),
                kind -> fresh().blockComment("/*", "*/", false, kind),
                kind -> fresh().quoted('"', '\\', false, kind),
                kind -> fresh().number(NumberShape.decimalInteger(), kind));
    }

    /**
     * Declares a separate registry used to prove foreign-token rejection.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum ForeignKind implements KindDeclaration {

        /**
         * Foreign ordinary token.
         */
        TOKEN(KindSpec.token()),

        /**
         * Foreign error token.
         */
        ERROR_TOKEN(KindSpec.errorToken()),

        /**
         * Foreign EOF token.
         */
        EOF(KindSpec.eof()),

        /**
         * Foreign root node.
         */
        ROOT(KindSpec.node()),

        /**
         * Foreign error node.
         */
        ERROR_NODE(KindSpec.errorNode());

        /**
         * Foreign mapping and vocabulary.
         */
        @NotNull
        private static final EnumKinds<ForeignKind> KINDS = EnumKinds.of(ForeignKind.class);

        /**
         * Immutable registration properties.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one foreign declaration.
         *
         * @param spec the immutable registration properties
         */
        ForeignKind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns properties copied into the foreign registry.
         *
         * @return the immutable kind specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }

    /**
     * Declares an enum mapping whose vocabulary lacks every required role.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum MissingRolesKind implements KindDeclaration {

        /**
         * One ordinary token without a required role.
         */
        TOKEN(KindSpec.token());

        /**
         * Immutable registration properties.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one incomplete declaration.
         *
         * @param spec the immutable registration properties
         */
        MissingRolesKind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns properties copied into the incomplete registry.
         *
         * @return the immutable kind specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }

    /**
     * Declares a vocabulary with no punctuation kinds.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum NoPunctuationKind implements KindDeclaration {

        /**
         * Ordinary token without fixed text.
         */
        TOKEN(KindSpec.token()),

        /**
         * Required error token.
         */
        ERROR_TOKEN(KindSpec.errorToken()),

        /**
         * Required EOF token.
         */
        EOF(KindSpec.eof()),

        /**
         * Ordinary root node.
         */
        ROOT(KindSpec.node()),

        /**
         * Required error node.
         */
        ERROR_NODE(KindSpec.errorNode());

        /**
         * Mapping whose vocabulary has an empty punctuation list.
         */
        @NotNull
        private static final EnumKinds<NoPunctuationKind> KINDS = EnumKinds.of(NoPunctuationKind.class);

        /**
         * Immutable registration properties.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one no-punctuation declaration.
         *
         * @param spec the immutable registration properties
         */
        NoPunctuationKind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns properties copied into the no-punctuation registry.
         *
         * @return the immutable kind specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }
}
