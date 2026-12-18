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

import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.diagnostic.DiagnosticException;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.lex.Token;
import de.splatgames.aether.nodes.parse.GrammarException;
import de.splatgames.aether.nodes.parse.ParseCodes;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.Parsing;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static de.splatgames.aether.nodes.combinator.TestGrammar.TK;
import static de.splatgames.aether.nodes.combinator.TestGrammar.kind;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies value parsing, event parsing, absent values, user code and API boundary validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GrammarParseTest {

    @Test
    @DisplayName("token, text, contextual, sequence and map shapes produce typed values")
    void parsesLeafAndCompositeValues() {
        final Grammar<String> text = Grammar.of(TestGrammar.vocabulary(),
                Combinators.text(kind(TK.IDENT)).map(String::toUpperCase));
        final Grammar<Token> token = Grammar.of(TestGrammar.vocabulary(), Combinators.token(kind(TK.NUMBER)));
        final Grammar<Token> contextual = Grammar.of(TestGrammar.vocabulary(),
                Combinators.contextual(kind(TK.IDENT), "get", kind(TK.GET)));
        final Grammar<String> sequence = Grammar.of(TestGrammar.vocabulary(),
                Combinators.text(kind(TK.IDENT)).followedBy(Combinators.token(kind(TK.DOT)))
                        .then(Combinators.text(kind(TK.IDENT)), (left, right) -> left + '.' + right));

        final ParseResult<Token> tokenResult = token.parse(TestGrammar.tokens("42"));
        final ParseResult<Token> contextualResult = contextual.parse(TestGrammar.tokens("get"));

        assertAll(
                () -> assertThat(text.parse(TestGrammar.tokens("name")).value()).isEqualTo("NAME"),
                () -> assertThat(tokenResult.value()).isEqualTo(new Token(kind(TK.NUMBER), 0, 0, 2)),
                () -> assertThat(contextualResult.value()).isEqualTo(new Token(kind(TK.GET), 0, 0, 3)),
                () -> assertThat(sequence.parse(TestGrammar.tokens("a.b")).value()).isEqualTo("a.b"));
    }

    @Test
    @DisplayName("contextual guards beat a plain identifier and loops stop on another spelling")
    void dispatchesContextualGuards() {
        final Syntax<String> contextual = Combinators.contextual(
                kind(TK.IDENT), "get", kind(TK.GET)).map(token -> "keyword");
        final Syntax<String> plain = Combinators.text(kind(TK.IDENT)).map(name -> "identifier:" + name);
        final Grammar<String> choice = Grammar.of(TestGrammar.vocabulary(), Combinators.anyOf(contextual, plain));
        final Grammar<List<String>> repeated = Grammar.of(TestGrammar.vocabulary(), contextual.many());
        final ParseResult<List<String>> partial = repeated.parse(
                TestGrammar.tokens("get get set"), ParseOptions.defaults().withPartialInput(true),
                Diagnostics.create());

        assertAll(
                () -> assertThat(choice.parse(TestGrammar.tokens("get")).value()).isEqualTo("keyword"),
                () -> assertThat(choice.parse(TestGrammar.tokens("got")).value()).isEqualTo("identifier:got"),
                () -> assertThat(partial.value()).containsExactly("keyword", "keyword"),
                () -> assertThat(partial.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("many and separatedBy return unmodifiable input-order lists including null elements")
    void parsesRepetitionValues() {
        final Syntax<String> nullableCustom = Combinators.custom(KindSet.of(kind(TK.IDENT)), parser -> {
            parser.bump();
            return null;
        });
        final Grammar<List<String>> nulls = Grammar.of(TestGrammar.vocabulary(), nullableCustom.many());
        final Grammar<List<String>> names = Grammar.of(TestGrammar.vocabulary(),
                Combinators.text(kind(TK.IDENT)).separatedBy(Combinators.token(kind(TK.COMMA))));

        final List<String> nullValues = nulls.parse(TestGrammar.tokens("a b")).value();
        final List<String> nameValues = names.parse(TestGrammar.tokens("a,b,c")).value();

        assertAll(
                () -> assertThat(nullValues).containsExactly(null, null),
                () -> assertThat(nameValues).containsExactly("a", "b", "c"),
                () -> assertThatThrownBy(() -> nameValues.add("d"))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThat(names.parse(TestGrammar.tokens("")).value()).isEmpty());
    }

    @Test
    @DisplayName("optional values and fallbacks participate in successful combinations")
    void combinesOptions() {
        final Syntax<String> identifier = Combinators.text(kind(TK.IDENT));
        final Syntax<String> number = Combinators.text(kind(TK.NUMBER));
        final Grammar<String> nullable = Grammar.of(TestGrammar.vocabulary(),
                identifier.optional().then(number, (left, right) -> (left == null ? "none" : left) + ':' + right));
        final Grammar<String> fallback = Grammar.of(TestGrammar.vocabulary(),
                identifier.orElse("default").then(number, (left, right) -> left + ':' + right));

        assertAll(
                () -> assertThat(nullable.parse(TestGrammar.tokens("1")).value()).isEqualTo("none:1"),
                () -> assertThat(fallback.parse(TestGrammar.tokens("1")).value()).isEqualTo("default:1"));
    }

    @Test
    @DisplayName("missing parts propagate absence and never invoke mapping functions")
    void keepsAbsentValuesAwayFromUserFunctions() {
        final AtomicInteger calls = new AtomicInteger();
        final Grammar<Integer> grammar = Grammar.of(TestGrammar.vocabulary(),
                Combinators.text(kind(TK.NUMBER)).map(value -> {
                    calls.incrementAndGet();
                    return Integer.parseInt(value);
                }));

        final ParseResult<Integer> result = grammar.parse(TestGrammar.tokens("name"));

        assertAll(
                () -> assertThat(result.value()).isNull(),
                () -> assertThat(calls).hasValue(0),
                () -> assertThat(result.diagnostics()).isNotEmpty(),
                () -> assertThatThrownBy(result::valueOrThrow).isInstanceOf(DiagnosticException.class));
    }

    @Test
    @DisplayName("present null succeeds but valueOrThrow cannot return it without an error")
    void preservesPresentNull() {
        final Grammar<String> grammar = Grammar.of(TestGrammar.vocabulary(), Combinators.succeed(null));
        final ParseResult<String> result = grammar.parse(TestGrammar.tokens(""));

        assertAll(
                () -> assertThat(result.value()).isNull(),
                () -> assertThat(result.diagnostics()).isEmpty(),
                () -> assertThatIllegalStateException().isThrownBy(result::valueOrThrow));
    }

    @Test
    @DisplayName("trailing input reports AN0203 unless partial input is enabled")
    void handlesTrailingInput() {
        final Grammar<String> grammar = Grammar.of(TestGrammar.vocabulary(),
                Combinators.text(kind(TK.IDENT)));

        final ParseResult<String> complete = grammar.parse(TestGrammar.tokens("a b"));
        final ParseResult<String> partial = grammar.parse(TestGrammar.tokens("a b"),
                ParseOptions.defaults().withPartialInput(true), Diagnostics.create());

        assertAll(
                () -> assertThat(complete.value()).isEqualTo("a"),
                () -> assertThat(complete.diagnostics()).extracting(diagnostic -> diagnostic.code())
                        .containsExactly(ParseCodes.UNEXPECTED_TRAILING_INPUT),
                () -> assertThat(partial.value()).isEqualTo("a"),
                () -> assertThat(partial.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("empty input distinguishes a required token from an empty repetition")
    void parsesEmptyInput() {
        final Grammar<String> required = Grammar.of(TestGrammar.vocabulary(),
                Combinators.text(kind(TK.IDENT)));
        final Grammar<List<String>> repeated = Grammar.of(TestGrammar.vocabulary(),
                Combinators.text(kind(TK.IDENT)).many());

        final ParseResult<String> missing = required.parse(TestGrammar.tokens(""));
        final ParseResult<List<String>> empty = repeated.parse(TestGrammar.tokens(""));

        assertAll(
                () -> assertThat(missing.value()).isNull(),
                () -> assertThat(missing.status().name()).isEqualTo("INCOMPLETE"),
                () -> assertThat(missing.diagnostics().getFirst().message().toPlainString())
                        .isEqualTo("expected identifier, found end of input"),
                () -> assertThat(empty.value()).isEmpty(),
                () -> assertThat(empty.status().name()).isEqualTo("EMPTY"));
    }

    @Test
    @DisplayName("parseTree returns the typed value and grammar-owned events together")
    void parsesTreeAndValue() {
        final Syntax<String> identifier = Combinators.text(kind(TK.IDENT));
        final OptionalSyntax<List<String>> list = identifier.separatedBy(
                Combinators.token(kind(TK.COMMA))).node(kind(TK.LIST));
        final Syntax<List<String>> root = Combinators.token(kind(TK.LP)).then(list)
                .followedBy(Combinators.token(kind(TK.RP)));
        final Grammar<List<String>> grammar = Grammar.of(TestGrammar.vocabulary(), root);

        final ParseResult<List<String>> result = grammar.parseTree(
                TestGrammar.tokens("(a, b)"), kind(TK.ROOT));

        assertAll(
                () -> assertThat(result.value()).containsExactly("a", "b"),
                () -> assertThat(result.events()).isNotNull(),
                () -> assertThat(result.events().dump()).isEqualTo("""
                        ROOT@0..6
                          LP@0..1 "("
                          LIST@1..5
                            IDENT@1..2 "a"
                            COMMA@2..3 ","
                            IDENT@4..5 "b"
                          RP@5..6 ")"
                          EOF@6..6 ""
                        """));
    }

    @Test
    @DisplayName("a missing marked reference is abandoned inside the always-present tree root")
    void abandonsMissingMarkedConstruct() {
        final SyntaxRef<String> reference = Combinators.ref("type");
        reference.set(Combinators.text(kind(TK.IDENT)));
        final Grammar<String> grammar = Grammar.of(TestGrammar.vocabulary(), reference.node(kind(TK.TYPE)));

        final ParseResult<String> result = grammar.parseTree(TestGrammar.tokens(""), kind(TK.ROOT));

        assertAll(
                () -> assertThat(result.value()).isNull(),
                () -> assertThat(result.events().dump()).contains("ROOT@0..0", "!AN0200@0..0", "EOF@0..0")
                        .doesNotContain("TYPE@"));
    }

    @Test
    @DisplayName("an aborted tree uses the vocabulary error node as its fallback root")
    void usesErrorNodeForAbortedTree() {
        final Grammar<Integer> grammar = Grammar.of(TestGrammar.vocabulary(),
                Combinators.custom(KindSet.of(kind(TK.IDENT)), parser -> 1));

        final ParseResult<Integer> result = grammar.parseTree(TestGrammar.tokens("name"), kind(TK.ROOT));

        assertAll(
                () -> assertThat(result.aborted()).isTrue(),
                () -> assertThat(result.events().dump()).startsWith("ERROR_NODE@")
                        .doesNotContain("ROOT@"),
                () -> assertThat(result.diagnostics()).extracting(diagnostic -> diagnostic.code())
                        .contains(ParseCodes.NO_PROGRESS));
    }

    @Test
    @DisplayName("deep malformed recursion and sequences produce ordinary syntax errors rather than grammar bugs")
    void recoversDeepMalformedShapesWithoutGrammarBug() {
        final SyntaxRef<String> expression = Combinators.ref("expr");
        final Syntax<String> number = Combinators.text(kind(TK.NUMBER));
        final Syntax<String> group = Combinators.token(kind(TK.LP)).then(expression)
                .followedBy(Combinators.token(kind(TK.RP)));
        expression.set(Combinators.anyOf(number, group));
        final Grammar<String> grammar = Grammar.of(TestGrammar.vocabulary(), expression);
        final String input = "(".repeat(60);
        Syntax<Token> flatSyntax = Combinators.token(kind(TK.IDENT));
        for (int index = 0; index < 59; index++) {
            flatSyntax = flatSyntax.followedBy(Combinators.token(kind(TK.IDENT)));
        }
        final Grammar<Token> flatGrammar = Grammar.of(TestGrammar.vocabulary(), flatSyntax);

        final ParseResult<String> result = grammar.parse(TestGrammar.tokens(input));
        final ParseResult<Token> flatResult = flatGrammar.parse(TestGrammar.tokens(""));

        assertAll(
                () -> assertThat(result.aborted()).isFalse(),
                () -> assertThat(result.diagnostics()).noneMatch(diagnostic -> diagnostic.severity() == Severity.BUG),
                () -> assertThat(flatResult.aborted()).isFalse(),
                () -> assertThat(flatResult.diagnostics())
                        .noneMatch(diagnostic -> diagnostic.severity() == Severity.BUG),
                () -> assertThatCode(() -> grammar.parse(TestGrammar.tokens(input), ParseOptions.forTests(),
                        Diagnostics.create())).doesNotThrowAnyException(),
                () -> assertThatCode(() -> flatGrammar.parse(TestGrammar.tokens(""), ParseOptions.forTests(),
                        Diagnostics.create())).doesNotThrowAnyException());
    }

    @Test
    @DisplayName("parseWith executes at the current position without finishing the hand-written parser")
    void mixesWithHandWrittenParsing() {
        final Grammar<String> grammar = Grammar.of(TestGrammar.vocabulary(),
                Combinators.text(kind(TK.IDENT)));

        final ParseResult<String> result = Parsing.parse(TestGrammar.tokens("name"), parser -> parser,
                parser -> grammar.parseWith(parser));

        assertThat(result.value()).isEqualTo("name");
    }

    @Test
    @DisplayName("grammar APIs reject null boundary arguments with parameter names")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullBoundaryArguments() {
        final Syntax<String> syntax = Combinators.text(kind(TK.IDENT));
        final Grammar<String> grammar = Grammar.of(TestGrammar.vocabulary(), syntax);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> Grammar.of(null, syntax))
                        .withMessage("vocabulary"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> Grammar.of(TestGrammar.vocabulary(), null))
                        .withMessage("root"),
                () -> assertThatNullPointerException().isThrownBy(() -> grammar.parse(null))
                        .withMessage("tokens"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> grammar.parse(null, ParseOptions.defaults(), Diagnostics.create()))
                        .withMessage("tokens"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> grammar.parse(TestGrammar.tokens(""), null, Diagnostics.create()))
                        .withMessage("options"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> grammar.parse(TestGrammar.tokens(""), ParseOptions.defaults(), null))
                        .withMessage("diagnostics"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> grammar.parseTree(null, kind(TK.ROOT)))
                        .withMessage("tokens"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> grammar.parseTree(TestGrammar.tokens(""), null))
                        .withMessage("root"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> grammar.parseTree(null, kind(TK.ROOT), ParseOptions.tree(),
                                        Diagnostics.create()))
                        .withMessage("tokens"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> grammar.parseTree(TestGrammar.tokens(""), null, ParseOptions.tree(),
                                        Diagnostics.create()))
                        .withMessage("root"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> grammar.parseTree(TestGrammar.tokens(""), kind(TK.ROOT), null,
                                        Diagnostics.create()))
                        .withMessage("options"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> grammar.parseTree(TestGrammar.tokens(""), kind(TK.ROOT),
                                        ParseOptions.tree(), null))
                        .withMessage("diagnostics"),
                () -> assertThatNullPointerException().isThrownBy(() -> grammar.parseWith(null))
                        .withMessage("parser"));
    }

    @Test
    @DisplayName("parse APIs reject registry, tree-mode and root-category mismatches")
    void validatesParseBoundaries() {
        final Grammar<String> grammar = Grammar.of(TestGrammar.vocabulary(),
                Combinators.text(kind(TK.IDENT)));
        final Grammar<String> empty = Grammar.of(TestGrammar.vocabulary(), Combinators.succeed("value"));
        final Parser foreignParser = Parser.create(TestGrammar.foreignTokens(""),
                ParseOptions.defaults(), Diagnostics.create());
        final Parser finishedParser = Parser.create(TestGrammar.tokens(""),
                ParseOptions.defaults(), Diagnostics.create());
        finishedParser.finish();
        final SyntaxKindForeign foreign = new SyntaxKindForeign();

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> grammar.parse(TestGrammar.foreignTokens("")))
                        .withMessage("tokens use a different kind registry than the grammar"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> grammar.parse(TestGrammar.tokens("a"), ParseOptions.tree(), Diagnostics.create()))
                        .withMessage("parse runs in value mode; use parseTree for events"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> grammar.parseTree(TestGrammar.tokens("a"), kind(TK.ROOT),
                                        ParseOptions.defaults(), Diagnostics.create()))
                        .withMessageContaining("parseTree requires TreeMode.EVENTS"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> grammar.parseTree(TestGrammar.tokens("a"), kind(TK.IDENT)))
                        .withMessage("root must be a node kind: " + kind(TK.IDENT).qualifiedName()),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> grammar.parseTree(TestGrammar.tokens("a"), foreign.kind))
                        .withMessage("root belongs to a foreign registry"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> grammar.parseWith(foreignParser))
                        .withMessage("parser uses a different kind registry than the grammar"),
                () -> assertThatIllegalStateException().isThrownBy(() -> grammar.parseWith(finishedParser))
                        .withMessage("parser already finished"),
                () -> assertThatIllegalStateException().isThrownBy(() -> empty.parseWith(finishedParser))
                        .withMessage("parser already finished"));
    }

    @Test
    @DisplayName("custom parsers run only at FIRST kinds and must consume")
    void enforcesCustomStartAndProgress() {
        final AtomicInteger calls = new AtomicInteger();
        final Grammar<Integer> grammar = Grammar.of(TestGrammar.vocabulary(),
                Combinators.custom(KindSet.of(kind(TK.IDENT)), parser -> {
                    calls.incrementAndGet();
                    return 1;
                }));

        final ParseResult<Integer> missing = grammar.parse(TestGrammar.tokens("1"));
        final ParseResult<Integer> reported = grammar.parse(TestGrammar.tokens("a"));

        assertAll(
                () -> assertThat(missing.value()).isNull(),
                () -> assertThat(calls).hasValue(1),
                () -> assertThat(missing.diagnostics().getFirst().message().toPlainString())
                        .isEqualTo("expected identifier, found `1`"),
                () -> assertThat(reported.aborted()).isTrue(),
                () -> assertThat(reported.diagnostics()).extracting(diagnostic -> diagnostic.code())
                        .contains(ParseCodes.NO_PROGRESS),
                () -> assertThatThrownBy(() -> grammar.parse(TestGrammar.tokens("a"),
                                ParseOptions.forTests(), Diagnostics.create()))
                        .isInstanceOf(GrammarException.class)
                        .extracting(failure -> ((GrammarException) failure).code())
                        .isEqualTo(ParseCodes.NO_PROGRESS));
    }

    @Test
    @DisplayName("user exceptions propagate by identity under report and throw bug policies")
    void propagatesUserExceptions() {
        final IllegalStateException failure = new IllegalStateException("boom");
        final Grammar<String> grammar = Grammar.of(TestGrammar.vocabulary(),
                Combinators.text(kind(TK.IDENT)).map(value -> {
                    throw failure;
                }));

        assertAll(
                () -> assertThatThrownBy(() -> grammar.parse(TestGrammar.tokens("a"))).isSameAs(failure),
                () -> assertThatThrownBy(() -> grammar.parse(TestGrammar.tokens("a"),
                                ParseOptions.forTests(), Diagnostics.create()))
                        .isSameAs(failure));
    }

    @Test
    @DisplayName("pre-cancelled parsing propagates cancellation without producing a result")
    void propagatesCancellation() {
        try (CancellationSource cancellation = CancellationSource.create()) {
            cancellation.cancel();
            final Grammar<String> grammar = Grammar.of(TestGrammar.vocabulary(),
                    Combinators.text(kind(TK.IDENT)));

            assertThatThrownBy(() -> grammar.parse(TestGrammar.tokens("a"),
                    ParseOptions.defaults().withCancellation(cancellation.token()), Diagnostics.create()))
                    .isInstanceOf(de.splatgames.aether.nodes.control.CancelledException.class);
        }
    }

    /**
     * Carries the foreign root kind without repeating a long enum lookup in each assertion.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SyntaxKindForeign {

        /**
         * Foreign node kind.
         */
        @NotNull
        private final de.splatgames.aether.nodes.kind.SyntaxKind kind =
                TestGrammar.ForeignKind.KINDS.kind(TestGrammar.ForeignKind.NODE);

        /**
         * Creates the foreign-kind holder.
         */
        private SyntaxKindForeign() {
        }
    }
}
