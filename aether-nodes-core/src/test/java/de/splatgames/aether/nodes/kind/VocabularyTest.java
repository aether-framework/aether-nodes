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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies vocabulary lookup tables, ordering, snapshots, brackets and builder validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class VocabularyTest {

    @Test
    @DisplayName("derived punctuation is sorted by descending UTF-16 length and ascending id")
    void ordersPunctuationForMaximalMunch() {
        assertThat(CalcKind.KINDS.vocabulary().punctuation())
                .extracting(SyntaxKind::name)
                .containsExactly(
                        "LT_LT_EQ",
                        "STAR_STAR",
                        "LT_LT",
                        "LT_EQ",
                        "PLUS",
                        "MINUS",
                        "STAR",
                        "LT",
                        "L_PAREN",
                        "R_PAREN",
                        "L_BRACKET",
                        "R_BRACKET",
                        "L_CURLY");
    }

    @Test
    @DisplayName("keyword lookup is exact case-sensitive and excludes contextual text")
    void looksUpReservedKeywords() {
        final Vocabulary vocabulary = CalcKind.KINDS.vocabulary();

        assertAll(
                () -> assertThat(vocabulary.keyword("let", 0, 3))
                        .isSameAs(CalcKind.KINDS.kind(CalcKind.LET)),
                () -> assertThat(vocabulary.keyword("in", 0, 2))
                        .isSameAs(CalcKind.KINDS.kind(CalcKind.IN)),
                () -> assertThat(vocabulary.keyword("version", 0, 7)).isNull(),
                () -> assertThat(vocabulary.keyword("le", 0, 2)).isNull(),
                () -> assertThat(vocabulary.keyword("LET", 0, 3)).isNull(),
                () -> assertThat(vocabulary.keyword("let", 1, 1)).isNull());
    }

    @Test
    @DisplayName("keyword lookup matches only the requested half-open region")
    void looksUpKeywordRegions() {
        final KindRegistry registry = KindRegistry.create();
        final Vocabulary.Builder builder = configuredBuilder(registry);
        final SyntaxKind or = registry.register("word", "OR", KindSpec.keyword("or"));
        final Vocabulary vocabulary = builder.build();

        assertAll(
                () -> assertThat(vocabulary.keyword("xor", 1, 3)).isSameAs(or),
                () -> assertThat(vocabulary.keyword("orchid", 0, 6)).isNull(),
                () -> assertThat(vocabulary.keyword("or", 0, 2)).isSameAs(or),
                () -> assertThat(vocabulary.keyword("xory", 1, 3)).isSameAs(or));
    }

    @Test
    @DisplayName("colliding keyword hashes remain independently reachable")
    void resolvesKeywordHashCollisions() {
        final KindRegistry registry = KindRegistry.create();
        final Vocabulary.Builder builder = configuredBuilder(registry);
        final SyntaxKind aa = registry.register("word", "AA", KindSpec.keyword("Aa"));
        final SyntaxKind bb = registry.register("word", "BB", KindSpec.keyword("BB"));
        final Vocabulary vocabulary = builder.build();

        assertAll(
                () -> assertThat("Aa".hashCode()).isEqualTo(2_112),
                () -> assertThat("BB".hashCode()).isEqualTo(2_112),
                () -> assertThat(vocabulary.keyword("Aa", 0, 2)).isSameAs(aa),
                () -> assertThat(vocabulary.keyword("BB", 0, 2)).isSameAs(bb),
                () -> assertThat(vocabulary.keyword("xAax", 1, 3)).isSameAs(aa));
    }

    @Test
    @DisplayName("keyword bounds use JDK half-open range validation even with no keywords")
    void validatesKeywordBounds() {
        final Vocabulary withKeywords = CalcKind.KINDS.vocabulary();
        final KindRegistry registry = KindRegistry.create();
        final Vocabulary withoutKeywords = configuredBuilder(registry)
                .include(KindSet.empty(registry))
                .build();

        assertAll(
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> withKeywords.keyword("let", 2, 1))
                        .withMessage("Range [2, 1) out of bounds for length 3"),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> withKeywords.keyword("let", 0, 4))
                        .withMessage("Range [0, 4) out of bounds for length 3"),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> withoutKeywords.keyword("x", -1, 0))
                        .withMessage("Range [-1, 0) out of bounds for length 1"));
    }

    @Test
    @DisplayName("bracket queries use ids and return the paired closer only for openers")
    void queriesBrackets() {
        final Vocabulary vocabulary = CalcKind.KINDS.vocabulary();
        final SyntaxKind open = CalcKind.KINDS.kind(CalcKind.L_PAREN);
        final SyntaxKind close = CalcKind.KINDS.kind(CalcKind.R_PAREN);

        assertAll(
                () -> assertThat(vocabulary.closerOf(open)).isSameAs(close),
                () -> assertThat(vocabulary.closerOf(close)).isNull(),
                () -> assertThat(vocabulary.isOpenBracket(13)).isTrue(),
                () -> assertThat(vocabulary.isOpenBracket(14)).isFalse(),
                () -> assertThat(vocabulary.isCloseBracket(14)).isTrue(),
                () -> assertThat(vocabulary.isCloseBracket(17)).isFalse(),
                () -> assertThat(vocabulary.isOpenBracket(-5)).isFalse(),
                () -> assertThat(vocabulary.isOpenBracket(70_000)).isFalse(),
                () -> assertThat(vocabulary.isCloseBracket(-5)).isFalse(),
                () -> assertThat(vocabulary.isCloseBracket(70_000)).isFalse());
    }

    @Test
    @DisplayName("closerOf rejects a kind from another registry")
    void rejectsForeignCloserQuery() {
        final SyntaxKind foreign = KindRegistry.create().register("other", "OPEN", KindSpec.fixed("("));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> CalcKind.KINDS.vocabulary().closerOf(foreign))
                .withMessage("kind other:OPEN belongs to a different registry");
    }

    @Test
    @DisplayName("a builder without include snapshots all current fixed kinds at each build")
    void automaticInclusionObservesKindsRegisteredBeforeEachBuild() {
        final KindRegistry registry = KindRegistry.create();
        final Vocabulary.Builder builder = configuredBuilder(registry);
        final SyntaxKind first = registry.register("word", "FIRST", KindSpec.keyword("first"));
        final Vocabulary before = builder.build();
        final SyntaxKind late = registry.register("word", "LATE", KindSpec.keyword("late"));
        final Vocabulary after = builder.build();
        final Vocabulary rebuiltBefore = before.toBuilder().build();

        assertAll(
                () -> assertThat(before.keyword("first", 0, 5)).isSameAs(first),
                () -> assertThat(before.keyword("late", 0, 4)).isNull(),
                () -> assertThat(after.keyword("late", 0, 4)).isSameAs(late),
                () -> assertThat(rebuiltBefore.keyword("late", 0, 4)).isSameAs(late),
                () -> assertThat(before).isNotSameAs(after));
    }

    @Test
    @DisplayName("an explicit empty include set produces no keyword or punctuation entries")
    void explicitEmptyInclusionDisablesAutomaticSnapshot() {
        final KindRegistry registry = KindRegistry.create();
        final Vocabulary.Builder builder = configuredBuilder(registry);
        registry.register("word", "LET", KindSpec.keyword("let"));
        registry.register("punct", "PLUS", KindSpec.fixed("+"));

        final Vocabulary vocabulary = builder.include(KindSet.empty(registry)).build();

        assertAll(
                () -> assertThat(vocabulary.keyword("let", 0, 3)).isNull(),
                () -> assertThat(vocabulary.punctuation()).isEmpty(),
                () -> assertThat(vocabulary.toBuilder().build().punctuation()).isEmpty());
    }

    @Test
    @DisplayName("explicit includes accumulate and derived enum vocabularies admit only requested plugins")
    void includesPluginKindsExplicitly() {
        final KindRegistry registry = KindRegistry.create();
        final EnumKinds<CalcKind> base = registry.register("calc", CalcKind.class);
        final Vocabulary original = base.vocabulary();
        final SyntaxKind power = registry.register("calc.power", "STAR_STAR_STAR", KindSpec.fixed("***"));
        final SyntaxKind unrelated = registry.register("calc.other", "AT", KindSpec.fixed("@"));
        final Vocabulary unchanged = original.toBuilder().build();
        final Vocabulary extended = original.toBuilder().include(KindSet.of(power)).build();

        assertAll(
                () -> assertThat(unchanged.punctuation()).doesNotContain(power, unrelated),
                () -> assertThat(extended.punctuation()).startsWith(
                        base.kind(CalcKind.LT_LT_EQ), power),
                () -> assertThat(extended.punctuation()).contains(power),
                () -> assertThat(extended.punctuation()).doesNotContain(unrelated));
    }

    @Test
    @DisplayName("repeated build calls create independent snapshots with equal content")
    void reusesBuilderWithoutSharingVocabularyIdentity() {
        final KindRegistry registry = KindRegistry.create();
        final Vocabulary.Builder builder = configuredBuilder(registry);
        registry.register("punct", "PLUS", KindSpec.fixed("+"));

        final Vocabulary first = builder.build();
        final Vocabulary second = builder.build();

        assertAll(
                () -> assertThat(first).isNotSameAs(second),
                () -> assertThat(first.eof()).isSameAs(second.eof()),
                () -> assertThat(first.errorToken()).isSameAs(second.errorToken()),
                () -> assertThat(first.errorNode()).isSameAs(second.errorNode()),
                () -> assertThat(first.brackets()).isEqualTo(second.brackets()),
                () -> assertThat(first.punctuation()).isEqualTo(second.punctuation()));
    }

    @Test
    @DisplayName("missing required roles are reported in eof error-token error-node order")
    void validatesRequiredRolesInOrder() {
        final KindRegistry registry = KindRegistry.create();
        final SyntaxKind eof = registry.register("role", "EOF", KindSpec.eof());
        final SyntaxKind errorToken = registry.register("role", "UNKNOWN", KindSpec.errorToken());
        final Vocabulary.Builder empty = Vocabulary.builder(registry);
        final Vocabulary.Builder onlyEof = Vocabulary.builder(registry).eof(eof);
        final Vocabulary.Builder withoutErrorNode = Vocabulary.builder(registry)
                .eof(eof)
                .errorToken(errorToken);

        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(empty::build)
                        .withMessage("vocabulary has no eof kind"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(onlyEof::build)
                        .withMessage("vocabulary has no error token kind"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(withoutErrorNode::build)
                        .withMessage("vocabulary has no error node kind"));
    }

    @Test
    @DisplayName("role setters replace earlier valid role kinds")
    void replacesRoles() {
        final KindRegistry registry = KindRegistry.create();
        final SyntaxKind eofFirst = registry.register("role", "EOF", KindSpec.eof());
        final SyntaxKind eofSecond = registry.register("role", "END", KindSpec.eof());
        final SyntaxKind tokenFirst = registry.register("role", "UNKNOWN", KindSpec.errorToken());
        final SyntaxKind tokenSecond = registry.register("role", "INVALID", KindSpec.errorToken());
        final SyntaxKind nodeFirst = registry.register("role", "ERROR", KindSpec.errorNode());
        final SyntaxKind nodeSecond = registry.register("role", "BROKEN", KindSpec.errorNode());

        final Vocabulary vocabulary = Vocabulary.builder(registry)
                .eof(eofFirst)
                .eof(eofSecond)
                .errorToken(tokenFirst)
                .errorToken(tokenSecond)
                .errorNode(nodeFirst)
                .errorNode(nodeSecond)
                .build();

        assertAll(
                () -> assertThat(vocabulary.eof()).isSameAs(eofSecond),
                () -> assertThat(vocabulary.errorToken()).isSameAs(tokenSecond),
                () -> assertThat(vocabulary.errorNode()).isSameAs(nodeSecond));
    }

    @Test
    @DisplayName("role setters reject wrong flags and foreign registry identities immediately")
    void validatesRoleSetterArguments() {
        final KindRegistry registry = CalcKind.KINDS.registry();
        final SyntaxKind plus = CalcKind.KINDS.kind(CalcKind.PLUS);
        final SyntaxKind errorToken = CalcKind.KINDS.kind(CalcKind.UNKNOWN);
        final SyntaxKind errorNode = CalcKind.KINDS.kind(CalcKind.ERROR);
        final SyntaxKind foreignEof = KindRegistry.create().register("other", "EOF", KindSpec.eof());
        final Vocabulary.Builder builder = Vocabulary.builder(registry);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> builder.eof(plus))
                        .withMessage("kind calckind:PLUS is not an eof kind"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> builder.errorToken(errorNode))
                        .withMessage("kind calckind:ERROR is not an error token kind"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> builder.errorNode(errorToken))
                        .withMessage("kind calckind:UNKNOWN is not an error node kind"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> builder.eof(foreignEof))
                        .withMessage("kind other:EOF belongs to a different registry"));
    }

    @Test
    @DisplayName("a kind may belong to only one bracket pair in either role")
    void rejectsReusedBracketKinds() {
        final Vocabulary.Builder builder = Vocabulary.builder(CalcKind.KINDS.registry());
        final SyntaxKind open = CalcKind.KINDS.kind(CalcKind.L_PAREN);
        final SyntaxKind close = CalcKind.KINDS.kind(CalcKind.R_PAREN);
        builder.bracket(open, close);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> builder.bracket(open, close))
                        .withMessage("kind calckind:L_PAREN already belongs to a bracket pair"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> builder.bracket(close, open))
                        .withMessage("kind calckind:L_PAREN already belongs to a bracket pair"));
    }

    @Test
    @DisplayName("include rejects foreign sets and members without fixed text before changing state")
    void validatesExplicitIncludes() {
        final KindRegistry registry = CalcKind.KINDS.registry();
        final Vocabulary.Builder builder = Vocabulary.builder(registry);
        final KindSet noText = KindSet.of(CalcKind.KINDS.kind(CalcKind.NUMBER));
        final SyntaxKind foreign = KindRegistry.create().register("other", "PLUS", KindSpec.fixed("+"));
        final KindSet foreignSet = KindSet.of(foreign);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> builder.include(noText))
                        .withMessage("kind calckind:NUMBER has no fixed text"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> builder.include(foreignSet))
                        .withMessage("kind sets belong to different registries"));
    }

    @Test
    @DisplayName("duplicate non-contextual fixed text is rejected in ascending id order")
    void rejectsDuplicateFixedText() {
        assertDuplicateFixedText(KindSpec.keyword("let"), KindSpec.keyword("let"), "let");
        assertDuplicateFixedText(KindSpec.fixed("<"), KindSpec.fixed("<"), "<");
        assertDuplicateFixedText(KindSpec.keyword("and"), KindSpec.fixed("and"), "and");
    }

    @Test
    @DisplayName("contextual fixed text may duplicate a keyword and enters neither lookup table")
    void excludesContextualTextFromAutomaticLookup() {
        final KindRegistry registry = KindRegistry.create();
        final Vocabulary.Builder builder = configuredBuilder(registry);
        final SyntaxKind keyword = registry.register("word", "KEYWORD", KindSpec.keyword("version"));
        registry.register("word", "CONTEXTUAL", KindSpec.contextual("version"));

        final Vocabulary vocabulary = builder.build();

        assertAll(
                () -> assertThat(vocabulary.keyword("version", 0, 7)).isSameAs(keyword),
                () -> assertThat(vocabulary.punctuation()).isEmpty());
    }

    @Test
    @DisplayName("toBuilder preserves roles bracket order and explicit include mode")
    void roundTripsThroughBuilder() {
        final Vocabulary original = CalcKind.KINDS.vocabulary();
        final Vocabulary rebuilt = original.toBuilder().build();

        assertAll(
                () -> assertThat(rebuilt.registry()).isSameAs(original.registry()),
                () -> assertThat(rebuilt.eof()).isSameAs(original.eof()),
                () -> assertThat(rebuilt.errorToken()).isSameAs(original.errorToken()),
                () -> assertThat(rebuilt.errorNode()).isSameAs(original.errorNode()),
                () -> assertThat(rebuilt.brackets()).isEqualTo(original.brackets()),
                () -> assertThat(rebuilt.punctuation()).isEqualTo(original.punctuation()),
                () -> assertThat(rebuilt.keyword("let", 0, 3)).isSameAs(original.keyword("let", 0, 3)));
    }

    @Test
    @DisplayName("summaries expose stable role names and bounded counts")
    void rendersStableSummaries() {
        assertAll(
                () -> assertThat(CalcKind.KINDS.vocabulary()).hasToString(
                        "Vocabulary[eof=calckind:EOF, errorToken=calckind:UNKNOWN, "
                                + "errorNode=calckind:ERROR, brackets=2, keywords=2, punctuation=13]"),
                () -> assertThat(Vocabulary.builder(CalcKind.KINDS.registry()))
                        .hasToString("Vocabulary.Builder[registry size=26]"));
    }

    @Test
    @DisplayName("returned bracket and punctuation snapshots are unmodifiable")
    void exposesUnmodifiableCollections() {
        final Vocabulary vocabulary = CalcKind.KINDS.vocabulary();

        assertAll(
                () -> assertThatThrownBy(() -> vocabulary.brackets().add(vocabulary.brackets().getFirst()))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> vocabulary.punctuation()
                        .add(CalcKind.KINDS.kind(CalcKind.PLUS)))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("all public reference parameters reject null with parameter names")
    void rejectsNullParameters() {
        final Vocabulary vocabulary = CalcKind.KINDS.vocabulary();
        final Vocabulary.Builder builder = Vocabulary.builder(CalcKind.KINDS.registry());
        final SyntaxKind open = CalcKind.KINDS.kind(CalcKind.L_PAREN);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Vocabulary.builder(null))
                        .withMessage("registry"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> vocabulary.closerOf(null))
                        .withMessage("open"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> vocabulary.keyword(null, 0, 0))
                        .withMessage("text"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> builder.eof(null))
                        .withMessage("kind"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> builder.errorToken(null))
                        .withMessage("kind"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> builder.errorNode(null))
                        .withMessage("kind"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> builder.bracket(null, open))
                        .withMessage("open"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> builder.bracket(open, null))
                        .withMessage("close"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> builder.include(null))
                        .withMessage("kinds"));
    }

    /**
     * Creates a builder with freshly registered required role kinds.
     *
     * @param registry the empty registry to populate
     * @return a builder holding all three valid roles
     */
    @NotNull
    private static Vocabulary.Builder configuredBuilder(@NotNull final KindRegistry registry) {
        final SyntaxKind eof = registry.register("role", "EOF", KindSpec.eof());
        final SyntaxKind errorToken = registry.register("role", "UNKNOWN", KindSpec.errorToken());
        final SyntaxKind errorNode = registry.register("role", "ERROR", KindSpec.errorNode());
        return Vocabulary.builder(registry)
                .eof(eof)
                .errorToken(errorToken)
                .errorNode(errorNode);
    }

    /**
     * Asserts duplicate validation for two non-contextual fixed-text specifications.
     *
     * @param first the lower-id specification
     * @param second the higher-id specification
     * @param text the shared fixed text
     */
    private static void assertDuplicateFixedText(@NotNull final KindSpec first, @NotNull final KindSpec second,
                                                 @NotNull final String text) {
        final KindRegistry registry = KindRegistry.create();
        final Vocabulary.Builder builder = configuredBuilder(registry);
        registry.register("dup", "A", first);
        registry.register("dup", "B", second);

        assertThatIllegalStateException()
                .isThrownBy(builder::build)
                .withMessage("fixed text \"" + text + "\" is declared by both dup:A and dup:B");
    }
}
