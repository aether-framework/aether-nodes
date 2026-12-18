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
import de.splatgames.aether.nodes.lex.Token;
import de.splatgames.aether.nodes.parse.InputStatus;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.ParseResult;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.COMMA;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.END;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.IDENT;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.LP;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.ROOT;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.RP;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.SEMI;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.kind;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies delimited-group nesting, closer recovery, scope balance and value propagation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BetweenTest {

    @Test
    @DisplayName("between retains its inner value and records a lossless ordinary group")
    void parsesDelimitedValuesAndEvents() {
        final Grammar<List<String>> grammar = Grammar.of(ExpressionFixture.vocabulary(),
                Combinators.text(kind(IDENT)).separatedBy(Combinators.token(kind(COMMA))).between(
                        Combinators.token(kind(LP)), Combinators.token(kind(RP))));

        final ParseResult<List<String>> result = grammar.parseTree(
                ExpressionFixture.tokens("(a, b)"), kind(ROOT));

        assertAll(
                () -> assertThat(result.value()).containsExactly("a", "b"),
                () -> assertThat(result.diagnostics()).isEmpty(),
                () -> assertThat(Objects.requireNonNull(result.events()).dump()).isEqualTo("""
                        ROOT@0..6
                          LP@0..1 "("
                          IDENT@1..2 "a"
                          COMMA@2..3 ","
                          IDENT@4..5 "b"
                          RP@5..6 ")"
                          EOF@6..6 ""
                        """));
    }

    @Test
    @DisplayName("between skips balanced junk before an ordinary closer")
    void skipsToOrdinaryCloser() {
        final Grammar<String> grammar = Grammar.of(ExpressionFixture.vocabulary(),
                Combinators.text(kind(IDENT)).between(
                        Combinators.token(kind(LP)), Combinators.token(kind(RP))));

        final ParseResult<String> plain = grammar.parse(ExpressionFixture.tokens("(a b)"));
        final ParseResult<String> balanced = grammar.parse(ExpressionFixture.tokens("(a [x] b)"));

        assertAll(
                () -> assertThat(plain.value()).isEqualTo("a"),
                () -> assertThat(messages(plain)).containsExactly("expected `)`, found `b`"),
                () -> assertThat(balanced.value()).isEqualTo("a"),
                () -> assertThat(messages(balanced)).containsExactly("expected `)`, found `[`"));
    }

    @Test
    @DisplayName("between recovery consumes foreign closers and retains later list elements")
    void recoversForeignClosersAndLaterListElements() {
        final Grammar<List<String>> grammar = Grammar.of(ExpressionFixture.vocabulary(),
                Combinators.text(kind(IDENT)).many().between(
                        Combinators.token(kind(LP)), Combinators.token(kind(RP))));

        final ParseResult<List<String>> foreignCloser = grammar.parse(ExpressionFixture.tokens("(a ] b)"));
        final ParseResult<List<String>> laterElement = grammar.parse(ExpressionFixture.tokens("(a b ; c)"));

        assertAll(
                () -> assertThat(foreignCloser.value()).containsExactly("a"),
                () -> assertThat(messages(foreignCloser))
                        .containsExactly("expected identifier or `)`, found `]`"),
                () -> assertThat(laterElement.value()).containsExactly("a", "b", "c"),
                () -> assertThat(messages(laterElement)).containsExactly("expected identifier, found `;`"));
    }

    @Test
    @DisplayName("guarded closers report in place instead of kind-only skip recovery")
    void leavesGuardedCloserMismatchInPlace() {
        final Syntax<Token> guardedClose = Combinators.contextual(kind(IDENT), "end", kind(END));
        final Grammar<String> grammar = Grammar.of(ExpressionFixture.vocabulary(),
                Combinators.text(kind(IDENT)).between(
                        Combinators.token(kind(LP)), guardedClose));

        final ParseResult<String> result = grammar.parse(ExpressionFixture.tokens("(a b end"));

        assertAll(
                () -> assertThat(result.value()).isNull(),
                () -> assertThat(messages(result)).containsExactly("expected `end`, found `b`"));
    }

    @Test
    @DisplayName("a mixed closer reports an unknown token in place instead of kind-only recovery")
    void leavesOrdinaryAlternativeOfMixedCloserInPlace() {
        final Syntax<?> close = Combinators.anyOf(Combinators.token(kind(RP)),
                Combinators.contextual(kind(IDENT), "end", kind(END)));
        final Grammar<String> grammar = Grammar.of(ExpressionFixture.vocabulary(),
                Combinators.text(kind(IDENT)).between(Combinators.token(kind(LP)), close));

        final ParseResult<String> result = grammar.parse(ExpressionFixture.tokens("(a ! )"));

        assertAll(
                () -> assertThat(result.value()).isNull(),
                () -> assertThat(messages(result)).containsExactly("expected `)` or `end`, found `!`"));
    }

    @Test
    @DisplayName("a guarded mixed closer remains available after an in-place mismatch")
    void doesNotSkipPastGuardedAlternativeOfMixedCloser() {
        final Syntax<?> close = Combinators.anyOf(Combinators.token(kind(RP)),
                Combinators.contextual(kind(IDENT), "end", kind(END)));
        final Grammar<String> grammar = Grammar.of(ExpressionFixture.vocabulary(),
                Combinators.text(kind(IDENT)).between(Combinators.token(kind(LP)), close));

        final ParseResult<String> result = grammar.parseTree(ExpressionFixture.tokens("(a b end"), kind(ROOT));

        assertAll(
                () -> assertThat(result.value()).isNull(),
                () -> assertThat(messages(result)).containsExactly("expected `)` or `end`, found `b`"),
                () -> assertThat(Objects.requireNonNull(result.events()).dump()).doesNotContain(
                        "unexpected tokens before closing delimiter",
                        "expected `)` or `end`, found end of input"));
    }

    @Test
    @DisplayName("a missing opener or closer makes the group value absent")
    void propagatesDelimiterAbsence() {
        final Grammar<String> grammar = Grammar.of(ExpressionFixture.vocabulary(),
                Combinators.text(kind(IDENT)).between(
                        Combinators.token(kind(LP)), Combinators.token(kind(RP))));
        final Grammar<List<String>> emptyInner = Grammar.of(ExpressionFixture.vocabulary(),
                Combinators.text(kind(IDENT)).many().between(
                        Combinators.token(kind(LP)), Combinators.token(kind(RP))));

        final ParseResult<String> missingOpen = grammar.parse(ExpressionFixture.tokens("a)"));
        final ParseResult<String> missingClose = grammar.parse(ExpressionFixture.tokens("(a"));
        final ParseResult<List<String>> empty = emptyInner.parse(ExpressionFixture.tokens("()"));

        assertAll(
                () -> assertThat(missingOpen.value()).isNull(),
                () -> assertThat(messages(missingOpen)).containsExactly("expected `(`, found `a`"),
                () -> assertThat(missingClose.value()).isNull(),
                () -> assertThat(missingClose.status()).isEqualTo(InputStatus.INCOMPLETE),
                () -> assertThat(empty.value()).isEmpty(),
                () -> assertThat(empty.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("between nesting overflow skips the inner balanced group and remains structurally finished")
    void boundsRecursiveBetweenNesting() {
        final SyntaxRef<String> item = Combinators.ref("item");
        item.set(Combinators.anyOf(Combinators.text(kind(IDENT)), item.between(
                Combinators.token(kind(LP)), Combinators.token(kind(RP)))));
        final Grammar<String> grammar = Grammar.of(ExpressionFixture.vocabulary(), item);
        final ParseOptions options = ParseOptions.defaults().withMaxNesting(1);

        final ParseResult<String> valid = grammar.parse(
                ExpressionFixture.tokens("(a)"), options, Diagnostics.create());
        final ParseResult<String> overflow = grammar.parseTree(
                ExpressionFixture.tokens("((a))"), kind(ROOT),
                ParseOptions.tree().withMaxNesting(1), Diagnostics.create());

        assertAll(
                () -> assertThat(valid.value()).isEqualTo("a"),
                () -> assertThat(valid.status()).isEqualTo(InputStatus.COMPLETE),
                () -> assertThat(overflow.value()).isNull(),
                () -> assertThat(messages(overflow)).containsExactly("nesting too deep (limit 1)"),
                () -> assertThat(Objects.requireNonNull(overflow.events()).dump())
                        .contains("ERROR_NODE@1..4", "EOF@5..5"));
    }

    @Test
    @DisplayName("between closes nesting and recovery scopes before speculative rewind")
    void balancesScopesUnderSpeculation() {
        final Syntax<List<String>> group = Combinators.text(kind(IDENT)).many().between(
                Combinators.token(kind(LP)), Combinators.token(kind(RP)));
        final Grammar<List<String>> grammar = Grammar.of(ExpressionFixture.vocabulary(),
                Combinators.attemptAnyOf(
                        group.followedBy(Combinators.token(kind(SEMI))),
                        group.followedBy(Combinators.token(kind(COMMA)))));

        final ParseResult<List<String>> result = grammar.parse(ExpressionFixture.tokens("(a b),"));

        assertAll(
                () -> assertThat(result.value()).containsExactly("a", "b"),
                () -> assertThat(result.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("nested list recovery closes scopes in last-in-first-out order")
    void balancesNestedListScopes() {
        final SyntaxRef<String> item = Combinators.ref("item");
        final Syntax<String> nested = item.separatedBy(Combinators.token(kind(COMMA)))
                .between(Combinators.token(kind(LP)), Combinators.token(kind(RP)))
                .map(List::toString);
        item.set(Combinators.anyOf(Combinators.text(kind(IDENT)), nested));
        final Grammar<String> grammar = Grammar.of(ExpressionFixture.vocabulary(), item);

        final ParseResult<String> result = grammar.parseTree(
                ExpressionFixture.tokens("((a, (b c)), d)"), kind(ROOT));

        assertAll(
                () -> assertThat(messages(result)).containsExactly("expected `,`, found `c`"),
                () -> assertThat(Objects.requireNonNull(result.events()).dump()).isEqualTo("""
                        ROOT@0..15
                          LP@0..1 "("
                          LP@1..2 "("
                          IDENT@2..3 "a"
                          COMMA@3..4 ","
                          LP@5..6 "("
                          IDENT@6..7 "b"
                          !AN0200@7..7 "expected `,`, found `c`"
                          IDENT@8..9 "c"
                          RP@9..10 ")"
                          RP@10..11 ")"
                          COMMA@11..12 ","
                          IDENT@13..14 "d"
                          RP@14..15 ")"
                          EOF@15..15 ""
                        """));
    }

    @Test
    @DisplayName("junk skipped before EOF makes a later missing closer invalid")
    void skipsBeforeEofMakesInputInvalid() {
        final Grammar<List<String>> grammar = Grammar.of(ExpressionFixture.vocabulary(),
                Combinators.text(kind(IDENT)).many().between(
                        Combinators.token(kind(LP)), Combinators.token(kind(RP))));

        final ParseResult<List<String>> result = grammar.parse(ExpressionFixture.tokens("(a !"));

        assertAll(
                () -> assertThat(result.value()).isNull(),
                () -> assertThat(result.status()).isEqualTo(InputStatus.INVALID),
                () -> assertThat(messages(result)).containsExactly("expected identifier, found `!`"));
    }

    /**
     * Extracts visible diagnostic messages in report order.
     *
     * @param result the parse result
     * @return an immutable message list
     */
    @NotNull
    private static List<String> messages(@NotNull final ParseResult<?> result) {
        final List<String> messages = new ArrayList<>();
        for (final Diagnostic diagnostic : result.diagnostics()) {
            messages.add(diagnostic.message().toPlainString());
        }
        return List.copyOf(messages);
    }
}
