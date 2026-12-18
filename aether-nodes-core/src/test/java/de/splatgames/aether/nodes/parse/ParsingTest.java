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

package de.splatgames.aether.nodes.parse;

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.GrammarBugPolicy;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static de.splatgames.aether.nodes.parse.TestParsers.buffer;
import static de.splatgames.aether.nodes.parse.TestParsers.kind;
import static de.splatgames.aether.nodes.parse.TestParsers.piece;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies value and tree parse drivers and the grammar-failure boundary.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ParsingTest {

    @Test
    @DisplayName("short and explicit value drivers return the entry value and stopped position")
    void drivesValueParses() {
        final TokenBuffer tokens = buffer(piece(ParseKind.IDENT, "x"));
        final ParseResult<String> shortResult = Parsing.parse(tokens, parser -> parser, parser -> {
            parser.bump();
            return "short";
        });
        final Diagnostics diagnostics = Diagnostics.create();
        final ParseResult<String> explicit = Parsing.parse(tokens, ParseOptions.defaults(), diagnostics,
                parser -> parser, parser -> {
                    parser.bump();
                    return "explicit";
                });

        assertAll(
                () -> assertThat(shortResult.value()).isEqualTo("short"),
                () -> assertThat(shortResult.endPosition()).isEqualTo(1),
                () -> assertThat(shortResult.events()).isNull(),
                () -> assertThat(explicit.value()).isEqualTo("explicit"),
                () -> assertThat(explicit.status()).isEqualTo(InputStatus.COMPLETE));
    }

    @Test
    @DisplayName("short and explicit tree drivers own one root and no result value")
    void drivesTreeParses() {
        final TokenBuffer tokens = buffer(piece(ParseKind.IDENT, "x"));
        final ParseResult<Void> shortResult = Parsing.parseTree(tokens, kind(ParseKind.ROOT),
                parser -> parser, Parser::bump);
        final ParseResult<Void> explicit = Parsing.parseTree(tokens, kind(ParseKind.EXPR), ParseOptions.tree(),
                Diagnostics.create(), parser -> parser, Parser::bump);

        assertAll(
                () -> assertThat(shortResult.value()).isNull(),
                () -> assertThat(shortResult.events().dump()).isEqualTo("""
                        ROOT@0..1
                          IDENT@0..1 "x"
                          EOF@1..1 ""
                        """),
                () -> assertThat(explicit.events().dump()).startsWith("EXPR@0..1\n"));
    }

    @Test
    @DisplayName("bug failures become aborted results under REPORT and propagate under THROW")
    void appliesGrammarBugPolicy() {
        final TokenBuffer tokens = buffer(piece(ParseKind.IDENT, "x"));
        final ParseOptions reporting = ParseOptions.defaults().withRepeatedErrorThreshold(2);
        final ParseResult<String> result = Parsing.parse(tokens, reporting, Diagnostics.create(),
                parser -> parser, parser -> {
                    parser.error("first");
                    parser.error("second");
                    parser.error("third");
                    return "unreachable";
                });
        final ParseOptions throwing = reporting.withGrammarBugPolicy(GrammarBugPolicy.THROW);

        assertAll(
                () -> assertThat(result.aborted()).isTrue(),
                () -> assertThat(result.value()).isNull(),
                () -> assertThat(result.status()).isEqualTo(InputStatus.INVALID),
                () -> assertThat(result.diagnostics()).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("AN0201", "AN0293"),
                () -> assertThat(result.suppressedDiagnostics()).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("AN0201"),
                () -> assertThatThrownBy(() -> Parsing.parse(tokens, throwing, Diagnostics.create(),
                        parser -> parser, parser -> {
                            parser.error("first");
                            parser.error("second");
                            parser.error("third");
                            return "unreachable";
                        })).isInstanceOfSatisfying(GrammarException.class,
                                failure -> assertThat(failure.code()).isEqualTo(ParseCodes.REPEATED_ERRORS)));
    }

    @Test
    @DisplayName("an event limit at finish becomes an aborted result even under THROW")
    void reportsInputLimitUnderThrowingPolicy() {
        final ParseOptions options = ParseOptions.forTests()
                .withTreeMode(TreeMode.EVENTS)
                .withMaxEvents(ParseOptions.MIN_MAX_EVENTS);
        final ParseResult<Void> result = Parsing.parseTree(buffer(), kind(ParseKind.ROOT), options,
                Diagnostics.create(), parser -> parser, parser -> {
                    for (int index = 0; index < 511; index++) {
                        parser.open().complete(kind(ParseKind.EXPR));
                    }
                });

        assertAll(
                () -> assertThat(result.aborted()).isTrue(),
                () -> assertThat(result.status()).isEqualTo(InputStatus.INVALID),
                () -> assertThat(result.diagnostics()).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("AN0206"),
                () -> assertThat(result.events().errors()).isEmpty(),
                () -> assertThat(result.events().dump()).isEqualTo("""
                        ROOT@0..0
                          ERROR_NODE@0..0
                          EOF@0..0 ""
                        """));
    }

    @Test
    @DisplayName("abortResult converts a failure from a directly driven parser")
    void convertsDirectParserFailure() {
        final Parser parser = TestParsers.parser(buffer(piece(ParseKind.IDENT, "x")),
                ParseOptions.defaults().withRepeatedErrorThreshold(2));
        parser.error("first");
        parser.error("second");
        final GrammarException failure = org.junit.jupiter.api.Assertions.assertThrows(
                GrammarException.class, () -> parser.error("third"));
        final ParseResult<String> result = Parsing.abortResult(parser, failure);

        assertAll(
                () -> assertThat(result.aborted()).isTrue(),
                () -> assertThat(result.events()).isNull(),
                () -> assertThat(result.endPosition()).isZero(),
                () -> assertThat(result.diagnostics()).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("AN0201", "AN0293"));
    }

    @Test
    @DisplayName("driver structural preconditions reject value mode and invalid roots")
    void validatesTreeDriver() {
        final TokenBuffer tokens = buffer();
        final SyntaxKind foreign = TestParsers.ForeignKind.KINDS.kind(TestParsers.ForeignKind.ROOT);

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Parsing.parseTree(tokens,
                        kind(ParseKind.ROOT), ParseOptions.defaults(), Diagnostics.create(), parser -> parser,
                        parser -> { }))
                        .withMessage("parseTree requires TreeMode.EVENTS, found NONE"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Parsing.parseTree(tokens,
                        kind(ParseKind.IDENT), parser -> parser, parser -> { }))
                        .withMessageContaining("root must be a node kind"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Parsing.parseTree(tokens,
                        foreign, parser -> parser, parser -> { }))
                        .withMessage("root belongs to a foreign registry"),
                () -> assertThatIllegalStateException().isThrownBy(() -> Parsing.parse(tokens,
                        ParseOptions.tree(), Diagnostics.create(), parser -> parser, parser -> "value"))
                        .withMessage("the grammar produced no root node"));
    }

    @Test
    @DisplayName("cancellation and user exceptions propagate unchanged")
    void propagatesNonGrammarFailures() {
        final RuntimeException expected = new RuntimeException("user failure");
        final ParseOptions cancelled = ParseOptions.defaults().withCancellation(() -> true);

        assertAll(
                () -> assertThatThrownBy(() -> Parsing.parse(buffer(), cancelled, Diagnostics.create(),
                        parser -> parser, parser -> "value")).isInstanceOf(CancelledException.class),
                () -> assertThatThrownBy(() -> Parsing.parse(buffer(), parser -> parser, parser -> {
                    throw expected;
                })).isSameAs(expected));
    }

    @Test
    @DisplayName("identical parses produce identical diagnostics and event dumps")
    void isDeterministic() {
        final ParseResult<Void> first = deterministicFailure();
        final ParseResult<Void> second = deterministicFailure();

        assertAll(
                () -> assertThat(first.diagnostics()).isEqualTo(second.diagnostics()),
                () -> assertThat(first.suppressedDiagnostics()).isEqualTo(second.suppressedDiagnostics()),
                () -> assertThat(first.events().dump()).isEqualTo(second.events().dump()),
                () -> assertThat(first.status()).isEqualTo(second.status()));
    }

    @Test
    @DisplayName("every driver rejects null reference arguments")
    void rejectsNullArguments() {
        final TokenBuffer tokens = buffer();

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Parsing.parse(null, parser -> parser, parser -> "value"))
                        .withMessage("tokens"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Parsing.parse(tokens, null, parser -> "value"))
                        .withMessage("grammar"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Parsing.parse(tokens, parser -> parser, null))
                        .withMessage("entry"),
                () -> assertThatNullPointerException().isThrownBy(() -> Parsing.parse(tokens, null,
                        Diagnostics.create(), parser -> parser, parser -> "value")).withMessage("options"),
                () -> assertThatNullPointerException().isThrownBy(() -> Parsing.parse(tokens,
                        ParseOptions.defaults(), null, parser -> parser, parser -> "value"))
                        .withMessage("diagnostics"),
                () -> assertThatNullPointerException().isThrownBy(() -> Parsing.parseTree(tokens, null,
                        parser -> parser, parser -> { })).withMessage("root"),
                () -> assertThatNullPointerException().isThrownBy(() -> Parsing.abortResult(null,
                        newFailure())).withMessage("parser"),
                () -> assertThatNullPointerException().isThrownBy(() -> Parsing.abortResult(
                        TestParsers.parser(tokens, ParseOptions.defaults()), null)).withMessage("failure"));
    }

    /**
     * Produces one stable expected-token failure in event mode.
     *
     * @return the parse result
     */
    @NotNull
    private static ParseResult<Void> deterministicFailure() {
        return Parsing.parseTree(buffer(piece(ParseKind.IDENT, "x")), kind(ParseKind.ROOT),
                parser -> parser, parser -> parser.expect(kind(ParseKind.NUMBER)));
    }

    /**
     * Creates a parser failure without retaining its failed parser.
     *
     * @return the out-of-fuel failure
     */
    @NotNull
    private static GrammarException newFailure() {
        final Parser parser = TestParsers.parser(buffer(), ParseOptions.forTests().withFuel(ParseOptions.MIN_FUEL));
        return org.junit.jupiter.api.Assertions.assertThrows(GrammarException.class, () -> {
            for (int index = 0; index < ParseOptions.MIN_FUEL; index++) {
                parser.current();
            }
        });
    }
}
