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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.Token;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.parse.Checkpoint;
import de.splatgames.aether.nodes.parse.ExpectationScope;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.Parsing;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;

import static de.splatgames.aether.nodes.combinator.TestGrammar.TK;
import static de.splatgames.aether.nodes.combinator.TestGrammar.kind;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Compares combinator execution with literal hand-written core-parser lowerings.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CombinatorLoweringTest {

    @Test
    @DisplayName("token, text and contextual leaves match hand-written parser primitives")
    void lowersLeaves() {
        final Syntax<Token> token = Combinators.token(kind(TK.IDENT));
        final Syntax<String> text = Combinators.text(kind(TK.IDENT));
        final Syntax<Token> contextual = Combinators.contextual(kind(TK.IDENT), "get", kind(TK.GET));

        assertEquivalent("name", token, parser -> takeToken(parser, kind(TK.IDENT)));
        assertEquivalent("1", token, parser -> takeToken(parser, kind(TK.IDENT)));
        assertEquivalent("name", text, parser -> takeText(parser, kind(TK.IDENT)));
        assertEquivalent("", text, parser -> takeText(parser, kind(TK.IDENT)));
        assertEquivalent("get", contextual, CombinatorLoweringTest::takeContextualGet);
        assertEquivalent("set", contextual, CombinatorLoweringTest::takeContextualGet);
    }

    @Test
    @DisplayName("sequence, map, node and label shapes match hand-written lowering")
    void lowersCompositeShapes() {
        final Syntax<String> sequence = Combinators.text(kind(TK.IDENT))
                .followedBy(Combinators.token(kind(TK.DOT)))
                .then(Combinators.text(kind(TK.IDENT)), (left, right) -> left + '.' + right)
                .map(String::toUpperCase)
                .node(kind(TK.TYPE))
                .label("qualified type");

        final Function<Parser, String> hand = parser -> {
            try (ExpectationScope ignored = parser.expecting("qualified type")) {
                final Marker marker = parser.open();
                final int position = parser.position();
                final String left = takeText(parser, kind(TK.IDENT));
                final Token dot = parser.take(kind(TK.DOT));
                final String right = takeText(parser, kind(TK.IDENT));
                final String value = left == null || dot.isMissing() || right == null
                        ? null : (left + '.' + right).toUpperCase();
                if (value == null && parser.position() == position) {
                    marker.abandon();
                } else {
                    marker.complete(kind(TK.TYPE));
                }
                return value;
            }
        };

        assertEquivalent("a.b", sequence, hand);
        assertEquivalent("a)", sequence, hand);
        assertEquivalent("", sequence, hand);
    }

    @Test
    @DisplayName("a sequence runs its right part after a missing left part at the minimum recovery threshold")
    void runsRightSequencePartAfterMissingLeftPart() {
        final Grammar<String> grammar = Grammar.of(TestGrammar.vocabulary(),
                Combinators.token(kind(TK.LP)).then(Combinators.text(kind(TK.IDENT))));

        final ParseResult<String> result = grammar.parseTree(TestGrammar.tokens("a"), kind(TK.ROOT),
                ParseOptions.tree().withRepeatedErrorThreshold(2), Diagnostics.create());

        assertAll(
                () -> assertThat(result.value()).isNull(),
                () -> assertThat(result.diagnostics()).extracting(
                                diagnostic -> diagnostic.message().toPlainString())
                        .containsExactly("expected `(`, found `a`"),
                () -> assertThat(result.suppressedDiagnostics()).isEmpty(),
                () -> assertThat(result.events().dump()).contains("IDENT@0..1 \"a\"")
                        .doesNotContain("AN0203"));
    }

    @Test
    @DisplayName("deterministic choice, empty success and custom parsing match hand-written lowering")
    void lowersChoiceAndCustomShapes() {
        final Syntax<String> choice = Combinators.anyOf(
                Combinators.text(kind(TK.IDENT)), Combinators.text(kind(TK.NUMBER)));
        final Syntax<String> custom = Combinators.custom(KindSet.of(kind(TK.IDENT)), parser -> {
            final String value = parser.currentText();
            parser.bump();
            return value;
        });
        final OptionalSyntax<String> empty = Combinators.succeed("empty");

        assertEquivalent("name", choice, CombinatorLoweringTest::takeIdentifierOrNumber);
        assertEquivalent("1", choice, CombinatorLoweringTest::takeIdentifierOrNumber);
        assertEquivalent(")", choice, CombinatorLoweringTest::takeIdentifierOrNumber);
        assertEquivalent("name", custom, CombinatorLoweringTest::takeCustomIdentifier);
        assertEquivalent("1", custom, CombinatorLoweringTest::takeCustomIdentifier);
        assertEquivalent("", empty, parser -> "empty");
    }

    @Test
    @DisplayName("speculative choice and forward references match hand-written lowering")
    void lowersSpeculativeChoiceAndReferences() {
        final Syntax<String> call = Combinators.text(kind(TK.IDENT))
                .followedBy(Combinators.token(kind(TK.LP)));
        final Syntax<String> member = Combinators.text(kind(TK.IDENT))
                .followedBy(Combinators.token(kind(TK.DOT)));
        final SyntaxRef<String> reference = Combinators.ref("identifier");
        reference.set(Combinators.text(kind(TK.IDENT)));

        assertEquivalent("name.", Combinators.attemptAnyOf(call, member),
                CombinatorLoweringTest::attemptCallOrMember);
        assertEquivalent("name", Combinators.attemptAnyOf(call, member),
                CombinatorLoweringTest::attemptCallOrMember);
        assertEquivalent("1", reference, CombinatorLoweringTest::takeReferencedIdentifier);
        assertEquivalent("name", reference, CombinatorLoweringTest::takeReferencedIdentifier);
    }

    @Test
    @DisplayName("repetition, separated lists and options match hand-written lowering")
    void lowersLoopAndOptionShapes() {
        final Syntax<String> identifier = Combinators.text(kind(TK.IDENT));
        final OptionalSyntax<List<String>> many = identifier.many();
        final Syntax<List<String>> atLeastOnce = identifier.atLeastOnce();
        final OptionalSyntax<List<String>> separated = identifier.separatedBy(
                Combinators.token(kind(TK.COMMA)));
        final OptionalSyntax<String> optional = identifier.optional();
        final OptionalSyntax<String> fallback = identifier.orElse("fallback");

        assertEquivalent("a b", many, parser -> repeatIdentifiers(parser, false));
        assertEquivalent("", many, parser -> repeatIdentifiers(parser, false));
        assertEquivalent("a", atLeastOnce, parser -> repeatIdentifiers(parser, true));
        assertEquivalent("", atLeastOnce, parser -> repeatIdentifiers(parser, true));
        assertEquivalent("a,b,c", separated, CombinatorLoweringTest::separatedIdentifiers);
        assertEquivalent("a,", separated, CombinatorLoweringTest::separatedIdentifiers);
        assertEquivalent("a,,b", separated, CombinatorLoweringTest::separatedIdentifiers);
        assertEquivalent("", separated, CombinatorLoweringTest::separatedIdentifiers);
        assertEquivalent("a", optional, parser -> optionalIdentifier(parser, null));
        assertEquivalent("1", optional, parser -> optionalIdentifier(parser, null));
        assertEquivalent("1", fallback, parser -> optionalIdentifier(parser, "fallback"));
    }

    @Test
    @DisplayName("list grammar pins literal malformed-input messages and event placement")
    void pinsListGrammarRecovery() {
        final Syntax<String> identifier = Combinators.text(kind(TK.IDENT));
        final OptionalSyntax<List<String>> list = identifier.separatedBy(
                Combinators.token(kind(TK.COMMA))).node(kind(TK.LIST));
        final Grammar<List<String>> grammar = Grammar.of(TestGrammar.vocabulary(),
                Combinators.token(kind(TK.LP)).then(list).followedBy(Combinators.token(kind(TK.RP))));

        final ParseResult<List<String>> trailing = grammar.parseTree(TestGrammar.tokens("(a, )"), kind(TK.ROOT));
        final ParseResult<List<String>> stray = grammar.parseTree(TestGrammar.tokens("(a b)"), kind(TK.ROOT));
        final ParseResult<List<String>> empty = grammar.parseTree(TestGrammar.tokens("()"), kind(TK.ROOT));
        final ParseResult<List<String>> truncated = grammar.parseTree(TestGrammar.tokens("("), kind(TK.ROOT));
        final ParseResult<List<String>> missingOpen = grammar.parseTree(TestGrammar.tokens("a"), kind(TK.ROOT));

        assertAll(
                () -> assertThat(trailing.diagnostics().getFirst().message().toPlainString())
                        .isEqualTo("expected identifier, found `)`"),
                () -> assertThat(trailing.events().dump()).contains(
                        "LIST@1..3", "COMMA@2..3 \",\"", "!AN0200@3..3", "RP@4..5 \")\""),
                () -> assertThat(stray.diagnostics().getFirst().message().toPlainString())
                        .isEqualTo("expected `,`, found `b`"),
                () -> assertThat(stray.events().dump()).contains(
                        "LIST@1..4", "!AN0200@2..2", "IDENT@3..4 \"b\"", "RP@4..5 \")\""),
                () -> assertThat(empty.value()).isEmpty(),
                () -> assertThat(empty.events().dump()).contains("LIST@1..1"),
                () -> assertThat(truncated.status().name()).isEqualTo("INCOMPLETE"),
                () -> assertThat(truncated.diagnostics().getFirst().message().toPlainString())
                        .isEqualTo("expected identifier or `)`, found end of input"),
                () -> assertThat(missingOpen.diagnostics()).extracting(
                                diagnostic -> diagnostic.message().toPlainString())
                        .containsExactly("expected `(`, found `a`",
                                "expected `,` or `)`, found end of input"));
    }

    /**
     * Runs both value and event modes and compares all public observations used by combinator clients.
     *
     * @param <T> the syntax value type
     * @param input the complete source text
     * @param syntax the combinator graph
     * @param hand the equivalent hand-written parser entry
     */
    private static <T> void assertEquivalent(@NotNull final String input,
                                             @NotNull final OptionalSyntax<T> syntax,
                                             @NotNull final Function<Parser, T> hand) {
        final Grammar<T> grammar = Grammar.of(TestGrammar.vocabulary(), syntax);
        final TokenBuffer valueTokens = TestGrammar.tokens(input);
        final ParseResult<T> actualValue = grammar.parse(valueTokens);
        final ParseResult<T> expectedValue = Parsing.parse(valueTokens, parser -> parser, hand);
        assertSameResult(actualValue, expectedValue, false);

        final TokenBuffer eventTokens = TestGrammar.tokens(input);
        final ParseResult<T> actualEvents = grammar.parseTree(eventTokens, kind(TK.ROOT));
        final ParseResult<T> expectedEvents = Parsing.parse(eventTokens, ParseOptions.tree(), Diagnostics.create(),
                parser -> parser, parser -> {
                    final Marker root = parser.open();
                    final T value = hand.apply(parser);
                    root.complete(kind(TK.ROOT));
                    return value;
                });
        assertSameResult(actualEvents, expectedEvents, true);
    }

    /**
     * Compares literal result observations without relying on implementation identities.
     *
     * @param <T> the result value type
     * @param actual the combinator result
     * @param expected the hand-written result
     * @param events whether event dumps are expected
     */
    private static <T> void assertSameResult(@NotNull final ParseResult<T> actual,
                                             @NotNull final ParseResult<T> expected,
                                             final boolean events) {
        assertAll(
                () -> assertThat(actual.value()).isEqualTo(expected.value()),
                () -> assertThat(actual.status()).isEqualTo(expected.status()),
                () -> assertThat(actual.aborted()).isEqualTo(expected.aborted()),
                () -> assertThat(actual.endPosition()).isEqualTo(expected.endPosition()),
                () -> assertThat(diagnosticDetails(actual.diagnostics()))
                        .isEqualTo(diagnosticDetails(expected.diagnostics())),
                () -> assertThat(diagnosticDetails(actual.suppressedDiagnostics()))
                        .isEqualTo(diagnosticDetails(expected.suppressedDiagnostics())),
                () -> {
                    if (events) {
                        assertThat(actual.events().dump()).isEqualTo(expected.events().dump());
                    } else {
                        assertThat(actual.events()).isNull();
                        assertThat(expected.events()).isNull();
                    }
                });
    }

    /**
     * Converts diagnostics to stable code, message and anchor-span strings for differential comparison.
     *
     * @param diagnostics ordered diagnostics
     * @return ordered code, message and anchor-span strings
     */
    @NotNull
    private static List<String> diagnosticDetails(@NotNull final List<Diagnostic> diagnostics) {
        return diagnostics.stream()
                .map(diagnostic -> diagnostic.code().id() + ":" + diagnostic.message().toPlainString()
                        + "@" + diagnostic.anchor().span().start() + ".." + diagnostic.anchor().span().end())
                .toList();
    }

    /**
     * Implements the token leaf's absent-value behavior.
     *
     * @param parser the active parser
     * @param kind the required kind
     * @return the consumed token or {@code null}
     */
    @Nullable
    private static Token takeToken(@NotNull final Parser parser, @NotNull final SyntaxKind kind) {
        final Token token = parser.take(kind);
        return token.isMissing() ? null : token;
    }

    /**
     * Implements the text leaf's absent-value behavior.
     *
     * @param parser the active parser
     * @param kind the required kind
     * @return the source spelling or {@code null}
     */
    @Nullable
    private static String takeText(@NotNull final Parser parser, @NotNull final SyntaxKind kind) {
        final Token token = parser.take(kind);
        return token.isMissing() ? null : parser.tokens().text(token.index());
    }

    /**
     * Implements contextual get matching and remapping.
     *
     * @param parser the active parser
     * @return the remapped token or {@code null}
     */
    @Nullable
    private static Token takeContextualGet(@NotNull final Parser parser) {
        if (parser.atText("get") && parser.current().id() == kind(TK.IDENT).id()) {
            final int index = parser.currentIndex();
            final int start = parser.tokens().start(index);
            final int end = parser.tokens().end(index);
            parser.bumpRemap(kind(TK.GET));
            return new Token(kind(TK.GET), index, start, end);
        }
        parser.errorExpected();
        return null;
    }

    /**
     * Implements deterministic identifier-or-number dispatch.
     *
     * @param parser the active parser
     * @return the matched spelling or {@code null}
     */
    @Nullable
    private static String takeIdentifierOrNumber(@NotNull final Parser parser) {
        final int current = parser.current().id();
        if (current == kind(TK.IDENT).id()) {
            return takeText(parser, kind(TK.IDENT));
        }
        if (current == kind(TK.NUMBER).id()) {
            return takeText(parser, kind(TK.NUMBER));
        }
        parser.atAny(KindSet.of(kind(TK.IDENT), kind(TK.NUMBER)));
        parser.errorExpected();
        return null;
    }

    /**
     * Implements checkpointed call-or-member speculation in caller order.
     *
     * @param parser the active parser
     * @return the selected text value, or {@code null} after a missing final candidate
     */
    @Nullable
    private static String attemptCallOrMember(@NotNull final Parser parser) {
        if (parser.current().id() != kind(TK.IDENT).id()) {
            parser.atAny(KindSet.of(kind(TK.IDENT)));
            parser.errorExpected();
            return null;
        }
        final Checkpoint checkpoint = parser.checkpoint();
        final int errors = parser.errorCount();
        final String name = takeText(parser, kind(TK.IDENT));
        final Token open = parser.take(kind(TK.LP));
        if (parser.errorCount() == errors) {
            checkpoint.close();
            return name == null || open.isMissing() ? null : name;
        }
        parser.rewind(checkpoint);
        checkpoint.close();
        final String member = takeText(parser, kind(TK.IDENT));
        final Token dot = parser.take(kind(TK.DOT));
        return member == null || dot.isMissing() ? null : member;
    }

    /**
     * Implements a reference start guard followed by its identifier definition.
     *
     * @param parser the active parser
     * @return the matched identifier spelling, or {@code null} when the guard misses
     */
    @Nullable
    private static String takeReferencedIdentifier(@NotNull final Parser parser) {
        if (parser.current().id() != kind(TK.IDENT).id()) {
            parser.atAny(KindSet.of(kind(TK.IDENT)));
            parser.errorExpected();
            return null;
        }
        return takeText(parser, kind(TK.IDENT));
    }

    /**
     * Implements a custom identifier parser with its explicit start guard.
     *
     * @param parser the active parser
     * @return the consumed spelling or {@code null}
     */
    @Nullable
    private static String takeCustomIdentifier(@NotNull final Parser parser) {
        if (parser.current().id() != kind(TK.IDENT).id()) {
            parser.atAny(KindSet.of(kind(TK.IDENT)));
            parser.errorExpected();
            return null;
        }
        final int position = parser.position();
        final String value = parser.currentText();
        parser.bump();
        parser.requireAdvanced(position);
        return value;
    }

    /**
     * Implements consuming identifier repetition.
     *
     * @param parser the active parser
     * @param atLeastOne whether the first element is committed
     * @return an unmodifiable list or {@code null} after a missing required first element
     */
    @Nullable
    private static List<String> repeatIdentifiers(@NotNull final Parser parser, final boolean atLeastOne) {
        final List<String> values = new ArrayList<>();
        if (atLeastOne) {
            final String first = takeText(parser, kind(TK.IDENT));
            if (first == null) {
                parser.atAny(KindSet.of(kind(TK.IDENT)));
                return null;
            }
            values.add(first);
        }
        while (parser.current().id() == kind(TK.IDENT).id()) {
            final int position = parser.position();
            values.add(takeText(parser, kind(TK.IDENT)));
            parser.requireAdvanced(position);
        }
        parser.atAny(KindSet.of(kind(TK.IDENT)));
        return values.isEmpty() ? List.of() : Collections.unmodifiableList(values);
    }

    /**
     * Implements comma-separated identifiers with a committed element after every separator.
     *
     * @param parser the active parser
     * @return an unmodifiable list or {@code null} after a missing committed element
     */
    @Nullable
    private static List<String> separatedIdentifiers(@NotNull final Parser parser) {
        final List<String> values = new ArrayList<>();
        if (parser.current().id() != kind(TK.IDENT).id()) {
            parser.atAny(KindSet.of(kind(TK.IDENT)));
            return List.of();
        }
        values.add(takeText(parser, kind(TK.IDENT)));
        boolean absent = false;
        while (parser.current().id() == kind(TK.COMMA).id()) {
            final int position = parser.position();
            parser.take(kind(TK.COMMA));
            final String value = takeText(parser, kind(TK.IDENT));
            parser.requireAdvanced(position);
            if (value == null) {
                absent = true;
            } else {
                values.add(value);
            }
        }
        parser.atAny(KindSet.of(kind(TK.COMMA)));
        return absent ? null : Collections.unmodifiableList(values);
    }

    /**
     * Implements optional identifier matching with a caller fallback.
     *
     * @param parser the active parser
     * @param fallback the absent value, possibly {@code null}
     * @return the identifier or fallback
     */
    @Nullable
    private static String optionalIdentifier(@NotNull final Parser parser, @Nullable final String fallback) {
        if (parser.current().id() != kind(TK.IDENT).id()) {
            parser.atAny(KindSet.of(kind(TK.IDENT)));
            return fallback;
        }
        return takeText(parser, kind(TK.IDENT));
    }
}
