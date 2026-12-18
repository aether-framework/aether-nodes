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
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.Parsing;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.COMMA;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.GET;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.IDENT;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.LIST;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.LP;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.ROOT;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.RP;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.EK.SEMI;
import static de.splatgames.aether.nodes.combinator.ExpressionFixture.kind;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies known-FOLLOW list recovery, unknown-FOLLOW stopping and trailing separators.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LoopRecoveryTest {

    @Test
    @DisplayName("delimited separated lists tolerate missing separators and skip isolated junk")
    void recoversDelimitedSeparatedLists() {
        final Grammar<List<String>> grammar = delimitedList(false);
        final ParseResult<List<String>> missing = grammar.parse(ExpressionFixture.tokens("(a b)"));
        final ParseResult<List<String>> junk = grammar.parse(ExpressionFixture.tokens("(a ! b)"));
        final ParseResult<List<String>> laterMissing = grammar.parse(ExpressionFixture.tokens("(a, b c)"));

        assertAll(
                () -> assertThat(missing.value()).isNull(),
                () -> assertThat(messages(missing)).containsExactly("expected `,`, found `b`"),
                () -> assertThat(junk.value()).isNull(),
                () -> assertThat(messages(junk)).containsExactly("expected `,`, found `!`"),
                () -> assertThat(laterMissing.value()).isNull(),
                () -> assertThat(messages(laterMissing)).containsExactly("expected `,`, found `c`"));
    }

    @Test
    @DisplayName("missing separators and skipped junk stay inside the separated-list node")
    void recordsRecoveredSeparatedListTrees() {
        final Syntax<String> identifier = Combinators.text(kind(IDENT));
        final Grammar<List<String>> grammar = Grammar.of(ExpressionFixture.vocabulary(),
                identifier.separatedBy(Combinators.token(kind(COMMA))).node(kind(LIST)).between(
                        Combinators.token(kind(LP)), Combinators.token(kind(RP))));

        final String missing = Objects.requireNonNull(grammar.parseTree(
                ExpressionFixture.tokens("(a b)"), kind(ROOT)).events()).dump();
        final String junk = Objects.requireNonNull(grammar.parseTree(
                ExpressionFixture.tokens("(a ! b)"), kind(ROOT)).events()).dump();

        assertAll(
                () -> assertThat(missing).isEqualTo("""
                        ROOT@0..5
                          LP@0..1 "("
                          LIST@1..4
                            IDENT@1..2 "a"
                            !AN0200@2..2 "expected `,`, found `b`"
                            IDENT@3..4 "b"
                          RP@4..5 ")"
                          EOF@5..5 ""
                        """),
                () -> assertThat(junk).isEqualTo("""
                        ROOT@0..7
                          LP@0..1 "("
                          LIST@1..6
                            IDENT@1..2 "a"
                            !AN0200@2..2 "expected `,`, found `!`"
                            ERROR_NODE@3..4
                              !AN0201@3..4 "unexpected token in list" [suppressed]
                              BANG@3..4 "!"
                            !AN0200@4..4 "expected `,`, found `b`" [suppressed]
                            IDENT@5..6 "b"
                          RP@6..7 ")"
                          EOF@7..7 ""
                        """));
    }

    @Test
    @DisplayName("outer sequence follows stop a separated list before an element sharing the follow kind")
    void preservesLlGreedinessAtKnownFollow() {
        final Syntax<String> identifier = Combinators.text(kind(IDENT));
        final Syntax<?> comma = Combinators.token(kind(COMMA));
        final Grammar<List<String>> grammar = Grammar.of(ExpressionFixture.vocabulary(),
                identifier.separatedBy(comma).then(identifier, (values, tail) -> values));

        final ParseResult<List<String>> result = grammar.parse(ExpressionFixture.tokens("a, b c"));

        assertAll(
                () -> assertThat(result.value()).containsExactly("a", "b"),
                () -> assertThat(result.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("unknown root follows leave non-starting input to a parseWith caller")
    void stopsAtUnknownParseWithFollow() {
        final Grammar<List<String>> many = Grammar.of(ExpressionFixture.vocabulary(),
                Combinators.text(kind(IDENT)).many());

        final ParseResult<List<String>> clean = Parsing.parse(ExpressionFixture.tokens("a b ;"), parser -> parser,
                parser -> {
                    final List<String> value = many.parseWith(parser);
                    parser.take(kind(SEMI));
                    return value;
                });
        final ParseResult<List<String>> junk = Parsing.parse(ExpressionFixture.tokens("a ! ;"), parser -> parser,
                parser -> {
                    final List<String> value = many.parseWith(parser);
                    parser.take(kind(SEMI));
                    return value;
                });

        assertAll(
                () -> assertThat(clean.value()).containsExactly("a", "b"),
                () -> assertThat(clean.diagnostics()).isEmpty(),
                () -> assertThat(junk.value()).containsExactly("a"),
                () -> assertThat(messages(junk))
                        .containsExactly("expected identifier or `;`, found `!`"));
    }

    @Test
    @DisplayName("unknown root follows do not infer a missing separator")
    void stopsSeparatedListAtUnknownFollow() {
        final Grammar<List<String>> list = Grammar.of(ExpressionFixture.vocabulary(),
                Combinators.text(kind(IDENT)).separatedBy(Combinators.token(kind(COMMA))));

        final ParseResult<List<String>> result = Parsing.parse(ExpressionFixture.tokens("a, b c"), parser -> parser,
                parser -> {
                    final List<String> value = list.parseWith(parser);
                    parser.take(kind(IDENT));
                    return value;
                });

        assertAll(
                () -> assertThat(result.value()).containsExactly("a", "b"),
                () -> assertThat(result.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("speculative list recovery rewinds failed-candidate events before accepting the next candidate")
    void rewindsRecoveredSpeculativeCandidate() {
        final Syntax<String> identifier = Combinators.text(kind(IDENT));
        final Grammar<List<String>> grammar = Grammar.of(ExpressionFixture.vocabulary(),
                Combinators.attemptAnyOf(
                        identifier.many().followedBy(Combinators.token(kind(SEMI))),
                        identifier.many().followedBy(Combinators.token(kind(COMMA)))));

        final ParseResult<List<String>> result = grammar.parseTree(
                ExpressionFixture.tokens("a ! b ,"), kind(ROOT));

        assertAll(
                () -> assertThat(result.value()).containsExactly("a", "b"),
                () -> assertThat(messages(result)).containsExactly("expected identifier, found `!`"),
                () -> assertThat(Objects.requireNonNull(result.events()).dump()).isEqualTo("""
                        ROOT@0..7
                          IDENT@0..1 "a"
                          !AN0200@1..1 "expected identifier, found `!`"
                          ERROR_NODE@2..3
                            !AN0201@2..3 "unexpected token in list" [suppressed]
                            BANG@2..3 "!"
                          IDENT@4..5 "b"
                          COMMA@6..7 ","
                          EOF@7..7 ""
                        """));
    }

    @Test
    @DisplayName("recovery reachability propagates through references")
    void propagatesRecoveryThroughReference() {
        final SyntaxRef<List<String>> list = Combinators.ref("list");
        list.set(Combinators.text(kind(IDENT)).atLeastOnce());
        final Grammar<List<String>> grammar = Grammar.of(ExpressionFixture.vocabulary(),
                list.followedBy(Combinators.token(kind(SEMI))));

        final ParseResult<List<String>> clean = grammar.parse(ExpressionFixture.tokens("a b ;"));
        final ParseResult<List<String>> recovered = grammar.parse(ExpressionFixture.tokens("a ! b ;"));

        assertAll(
                () -> assertThat(clean.value()).containsExactly("a", "b"),
                () -> assertThat(clean.diagnostics()).isEmpty(),
                () -> assertThat(recovered.value()).containsExactly("a", "b"),
                () -> assertThat(messages(recovered)).containsExactly("expected identifier, found `!`"));
    }

    @Test
    @DisplayName("contextual element recovery uses its identifier kind as a safe boundary")
    void stopsGuardedListAtIdentifierFollow() {
        final Syntax<?> get = Combinators.contextual(kind(IDENT), "get", kind(GET));
        final Grammar<String> grammar = Grammar.of(ExpressionFixture.vocabulary(),
                get.separatedBy(Combinators.token(kind(COMMA))).then(Combinators.text(kind(IDENT))));

        final ParseResult<String> result = grammar.parse(ExpressionFixture.tokens("get, get set"));

        assertAll(
                () -> assertThat(result.value()).isEqualTo("set"),
                () -> assertThat(result.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("trailing-separated lists accept a final separator and recover extra separators")
    void allowsTrailingSeparator() {
        final Grammar<List<String>> grammar = Grammar.of(ExpressionFixture.vocabulary(),
                Combinators.text(kind(IDENT))
                        .separatedByAllowTrailing(Combinators.token(kind(COMMA))));

        final ParseResult<List<String>> trailing = grammar.parse(ExpressionFixture.tokens("a, b,"));
        final ParseResult<List<String>> ordinary = grammar.parse(ExpressionFixture.tokens("a, b"));
        final ParseResult<List<String>> empty = grammar.parse(ExpressionFixture.tokens(""));
        final ParseResult<List<String>> doubled = grammar.parse(ExpressionFixture.tokens("a,, b"));
        final ParseResult<List<String>> leading = grammar.parse(ExpressionFixture.tokens(",a"));

        assertAll(
                () -> assertThat(trailing.value()).containsExactly("a", "b"),
                () -> assertThat(trailing.diagnostics()).isEmpty(),
                () -> assertThat(ordinary.value()).containsExactly("a", "b"),
                () -> assertThat(ordinary.diagnostics()).isEmpty(),
                () -> assertThat(empty.value()).isEmpty(),
                () -> assertThat(empty.diagnostics()).isEmpty(),
                () -> assertThat(doubled.value()).containsExactly("a", "b"),
                () -> assertThat(messages(doubled)).containsExactly("expected identifier, found `,`"),
                () -> assertThat(leading.value()).containsExactly("a"),
                () -> assertThat(messages(leading)).containsExactly("expected identifier, found `,`"));
    }

    @Test
    @DisplayName("partial-input trailing lists stop after a trailing separator without consuming caller input")
    void allowsTrailingSeparatorWithUnknownFollow() {
        final Grammar<List<String>> grammar = Grammar.of(ExpressionFixture.vocabulary(),
                Combinators.text(kind(IDENT))
                        .separatedByAllowTrailing(Combinators.token(kind(COMMA))));
        final ParseOptions options = ParseOptions.defaults().withPartialInput(true);

        final ParseResult<List<String>> result = grammar.parse(
                ExpressionFixture.tokens("a, b, ;"), options, Diagnostics.create());

        assertAll(
                () -> assertThat(result.value()).containsExactly("a", "b"),
                () -> assertThat(result.diagnostics()).isEmpty());
    }

    @Test
    @Timeout(60)
    @DisplayName("long recovery runs use linear polling work and avoid grammar-bug diagnostics")
    void recoversLongJunkRun() {
        final Grammar<List<String>> grammar = Grammar.of(ExpressionFixture.vocabulary(),
                Combinators.text(kind(IDENT)).many().between(
                        Combinators.token(kind(LP)), Combinators.token(kind(RP))));
        final String input = "(" + "!".repeat(100_000) + ")";
        final AtomicInteger polls = new AtomicInteger();
        final ParseOptions options = ParseOptions.forTests().withCancellation(() -> {
            polls.incrementAndGet();
            return false;
        });

        final ParseResult<List<String>> result = grammar.parse(
                ExpressionFixture.tokens(input), options, Diagnostics.create());

        assertAll(
                () -> assertThat(result.value()).isEmpty(),
                () -> assertThat(result.diagnostics())
                        .noneMatch(diagnostic -> diagnostic.severity() == Severity.BUG),
                () -> assertThat(messages(result)).contains("expected identifier, found `!`"),
                () -> assertThat(polls.get()).as("cancellation polls while recovering 100,000 junk tokens")
                        .isLessThan(2_000));
    }

    @Test
    @DisplayName("many consecutive skipped tokens do not trigger repeated-error grammar bugs")
    void avoidsRepeatedErrorBugWhileSkipping() {
        final Grammar<List<String>> grammar = Grammar.of(ExpressionFixture.vocabulary(),
                Combinators.text(kind(IDENT)).many().between(
                        Combinators.token(kind(LP)), Combinators.token(kind(RP))));

        final ParseResult<List<String>> result = grammar.parse(
                ExpressionFixture.tokens("(" + "!".repeat(60) + ")"),
                ParseOptions.forTests(), Diagnostics.create());

        assertThat(result.diagnostics()).noneMatch(diagnostic -> diagnostic.severity() == Severity.BUG);
    }

    /**
     * Builds a parenthesized identifier list.
     *
     * @param trailing whether one final separator is allowed
     * @return a fresh immutable grammar
     */
    @NotNull
    private static Grammar<List<String>> delimitedList(final boolean trailing) {
        final Syntax<String> identifier = Combinators.text(kind(IDENT));
        final Syntax<?> comma = Combinators.token(kind(COMMA));
        final OptionalSyntax<List<String>> list = trailing
                ? identifier.separatedByAllowTrailing(comma) : identifier.separatedBy(comma);
        return Grammar.of(ExpressionFixture.vocabulary(), list.between(
                Combinators.token(kind(LP)), Combinators.token(kind(RP))));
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
