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
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.lex.Token;
import de.splatgames.aether.nodes.parse.GrammarException;
import de.splatgames.aether.nodes.parse.ParseCodes;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.Parsing;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static de.splatgames.aether.nodes.combinator.TestGrammar.TK;
import static de.splatgames.aether.nodes.combinator.TestGrammar.kind;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies speculative choice checkpoints, suppressed-error detection and fuel behavior.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AttemptAnyOfTest {

    @Test
    @DisplayName("the first error-free candidate commits without running later alternatives")
    void commitsFirstSuccessfulCandidate() {
        final AtomicInteger laterCalls = new AtomicInteger();
        final Syntax<String> first = Combinators.text(kind(TK.IDENT)).map(value -> "first:" + value);
        final Syntax<String> second = Combinators.custom(KindSet.of(kind(TK.IDENT)), parser -> {
            laterCalls.incrementAndGet();
            parser.bump();
            return "second";
        });
        final Grammar<String> grammar = Grammar.of(TestGrammar.vocabulary(),
                Combinators.attemptAnyOf(first, second));

        final ParseResult<String> result = grammar.parse(TestGrammar.tokens("name"));

        assertAll(
                () -> assertThat(result.value()).isEqualTo("first:name"),
                () -> assertThat(result.diagnostics()).isEmpty(),
                () -> assertThat(laterCalls).hasValue(0));
    }

    @Test
    @DisplayName("a failing first candidate is rewound with its events and diagnostics")
    void rewindsFailedCandidate() {
        final Syntax<String> call = Combinators.text(kind(TK.IDENT))
                .followedBy(Combinators.token(kind(TK.LP)))
                .followedBy(Combinators.token(kind(TK.RP)))
                .map(name -> "call:" + name);
        final Syntax<String> member = Combinators.text(kind(TK.IDENT))
                .followedBy(Combinators.token(kind(TK.DOT)))
                .then(Combinators.text(kind(TK.IDENT)), (left, right) -> "member:" + left + '.' + right);
        final Grammar<String> grammar = Grammar.of(TestGrammar.vocabulary(),
                Combinators.attemptAnyOf(call, member));

        final ParseResult<String> result = grammar.parseTree(TestGrammar.tokens("value.name"), kind(TK.ROOT));

        assertAll(
                () -> assertThat(result.value()).isEqualTo("member:value.name"),
                () -> assertThat(result.diagnostics()).isEmpty(),
                () -> assertThat(result.suppressedDiagnostics()).isEmpty(),
                () -> assertThat(result.events().dump()).isEqualTo("""
                        ROOT@0..10
                          IDENT@0..5 "value"
                          DOT@5..6 "."
                          IDENT@6..10 "name"
                          EOF@10..10 ""
                        """));
    }

    @Test
    @DisplayName("when every candidate fails only the last candidate errors remain")
    void keepsLastCandidateErrors() {
        final Syntax<String> call = Combinators.text(kind(TK.IDENT))
                .followedBy(Combinators.token(kind(TK.LP)));
        final Syntax<String> member = Combinators.text(kind(TK.IDENT))
                .followedBy(Combinators.token(kind(TK.DOT)));
        final Grammar<String> grammar = Grammar.of(TestGrammar.vocabulary(),
                Combinators.attemptAnyOf(call, member));

        final ParseResult<String> result = grammar.parseTree(TestGrammar.tokens("name)"), kind(TK.ROOT));

        assertAll(
                () -> assertThat(result.value()).isNull(),
                () -> assertThat(result.diagnostics().getFirst().message().toPlainString())
                        .isEqualTo("expected `.`, found `)`"),
                () -> assertThat(result.events().dump()).doesNotContain("expected `(`")
                        .contains("!AN0200@4..4"));
    }

    @Test
    @DisplayName("one candidate runs directly without a speculative checkpoint")
    void runsSingleCandidate() {
        final Grammar<String> grammar = Grammar.of(TestGrammar.vocabulary(),
                Combinators.attemptAnyOf(Combinators.text(kind(TK.IDENT))));

        assertThat(grammar.parse(TestGrammar.tokens("name")).value()).isEqualTo("name");
    }

    @Test
    @DisplayName("a cascade-suppressed branch error still rejects the speculative candidate")
    void countsSuppressedBranchErrors() {
        final Syntax<String> failing = Combinators.custom(KindSet.of(kind(TK.IDENT)), parser -> {
            parser.error("branch failed");
            parser.bump();
            return "wrong";
        });
        final Syntax<String> succeeding = Combinators.text(kind(TK.IDENT)).map(value -> "right:" + value);
        final Grammar<String> grammar = Grammar.of(TestGrammar.vocabulary(),
                Combinators.attemptAnyOf(failing, succeeding));

        final ParseResult<String> result = Parsing.parse(TestGrammar.tokens("name"), parser -> parser, parser -> {
            parser.error("earlier");
            return grammar.parseWith(parser);
        });

        assertAll(
                () -> assertThat(result.value()).isEqualTo("right:name"),
                () -> assertThat(result.diagnostics()).extracting(
                                diagnostic -> diagnostic.message().toPlainString())
                        .containsExactly("earlier"),
                () -> assertThat(result.suppressedDiagnostics()).isEmpty());
    }

    @Test
    @DisplayName("a labelled failed alternative closes its scope before checkpoint rewind")
    void rewindsAfterLabelScopeCloses() {
        final Syntax<String> labelled = Combinators.text(kind(TK.IDENT))
                .followedBy(Combinators.token(kind(TK.LP))).label("call");
        final Syntax<String> plain = Combinators.text(kind(TK.IDENT));
        final Grammar<String> grammar = Grammar.of(TestGrammar.vocabulary(),
                Combinators.attemptAnyOf(labelled, plain));

        final ParseResult<String> result = grammar.parse(TestGrammar.tokens("name"));

        assertAll(
                () -> assertThat(result.value()).isEqualTo("name"),
                () -> assertThat(result.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("a warning reported by a speculative candidate rejects that candidate")
    void rejectsCandidateReportingWarning() {
        final Syntax<String> warning = Combinators.custom(KindSet.of(kind(TK.IDENT)), parser -> {
            parser.report(Diagnostic.builder(Severity.WARNING, Message.text("candidate warning")).build());
            parser.bump();
            return "wrong";
        });
        final Syntax<String> succeeding = Combinators.text(kind(TK.IDENT)).map(value -> "right:" + value);
        final Grammar<String> grammar = Grammar.of(TestGrammar.vocabulary(),
                Combinators.attemptAnyOf(warning, succeeding));

        final ParseResult<String> result = grammar.parse(TestGrammar.tokens("name"));

        assertAll(
                () -> assertThat(result.value()).isEqualTo("right:name"),
                () -> assertThat(result.diagnostics()).isEmpty(),
                () -> assertThat(result.suppressedDiagnostics()).isEmpty());
    }

    @Test
    @Timeout(60)
    @DisplayName("nested failed speculative candidates exhaust parser fuel instead of growing exponentially")
    void boundsNestedBacktrackingWithParserFuel() {
        final SyntaxRef<Token> recursive = Combinators.ref("nested");
        final Syntax<Token> closed = Combinators.token(kind(TK.LP)).followedBy(recursive.optional())
                .followedBy(Combinators.token(kind(TK.RP)));
        recursive.set(Combinators.attemptAnyOf(closed.followedBy(Combinators.token(kind(TK.COMMA))), closed));
        final Grammar<Token> grammar = Grammar.of(TestGrammar.vocabulary(), recursive);
        final String input = "(".repeat(22) + ")".repeat(22);

        assertThat(org.assertj.core.api.Assertions.catchThrowable(() -> grammar.parse(TestGrammar.tokens(input),
                ParseOptions.forTests(), Diagnostics.create())))
                .isInstanceOf(GrammarException.class)
                .extracting(failure -> ((GrammarException) failure).code())
                .isEqualTo(ParseCodes.OUT_OF_FUEL);
    }

    @Test
    @Timeout(60)
    @DisplayName("a long successful speculative candidate resets fuel with linear polling work")
    void acceptsLongSuccessfulSpeculativeCandidateWithoutExhaustingFuel() {
        final Syntax<List<String>> closed = Combinators.token(kind(TK.LP))
                .then(Combinators.text(kind(TK.IDENT)).many())
                .followedBy(Combinators.token(kind(TK.RP)));
        final Syntax<List<String>> commaTerminated = Combinators.token(kind(TK.LP))
                .then(Combinators.text(kind(TK.IDENT)).many())
                .followedBy(Combinators.token(kind(TK.COMMA)));
        final Grammar<List<String>> grammar = Grammar.of(TestGrammar.vocabulary(),
                Combinators.attemptAnyOf(closed, commaTerminated));
        final String input = "(" + "a ".repeat(5_000) + ')';
        final AtomicInteger polls = new AtomicInteger();
        final ParseOptions options = ParseOptions.forTests().withCancellation(() -> {
            polls.incrementAndGet();
            return false;
        });

        final ParseResult<List<String>> result = grammar.parse(
                TestGrammar.tokens(input), options, Diagnostics.create());

        assertAll(
                () -> assertThat(result.value()).hasSize(5_000),
                () -> assertThat(result.diagnostics()).isEmpty(),
                () -> assertThat(polls.get()).as("cancellation polls for 5,000 speculative tokens")
                        .isLessThan(100));
    }

    @Test
    @Timeout(60)
    @DisplayName("committed speculative repetition resets fuel with linear polling work")
    void boundsSpeculationWithFuel() {
        final Syntax<String> first = Combinators.text(kind(TK.IDENT));
        final Syntax<String> second = Combinators.token(kind(TK.IDENT)).map(token -> "token");
        final Grammar<List<String>> grammar = Grammar.of(TestGrammar.vocabulary(),
                Combinators.attemptAnyOf(first, second).many());
        final String input = "a ".repeat(100_000);
        final AtomicInteger polls = new AtomicInteger();
        final ParseOptions options = ParseOptions.forTests().withCancellation(() -> {
            polls.incrementAndGet();
            return false;
        });

        final ParseResult<List<String>> result = grammar.parse(
                TestGrammar.tokens(input), options, Diagnostics.create());

        assertAll(
                () -> assertThat(result.value()).hasSize(100_000),
                () -> assertThat(result.diagnostics()).isEmpty(),
                () -> assertThat(polls.get()).as("cancellation polls for 100,000 speculative tokens")
                        .isLessThan(2_000));
    }
}
