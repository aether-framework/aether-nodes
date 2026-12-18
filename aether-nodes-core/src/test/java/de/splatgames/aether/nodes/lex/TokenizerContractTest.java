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

import de.splatgames.aether.nodes.kind.SyntaxKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies lexer contract validation, policy handling and exception propagation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenizerContractTest {

    @ParameterizedTest(name = "{0} follows {1}")
    @MethodSource("contractCasesAndPolicies")
    @DisplayName("every driver-detected contract violation follows the selected policy")
    void handlesContractViolation(@NotNull final String name, @NotNull final GrammarBugPolicy policy,
                                  @NotNull final Lexer lexer, @NotNull final String detail) {
        final LexOptions options = LexOptions.defaults().withContractPolicy(policy);
        if (policy == GrammarBugPolicy.THROW) {
            assertThatThrownBy(() -> Tokenizer.tokenize(
                    TestLexers.unit("abc"), LexKind.KINDS.vocabulary(), lexer, options))
                    .isInstanceOf(LexerContractException.class)
                    .hasMessageContaining(detail);
            return;
        }

        final TokenBuffer tokens = Tokenizer.tokenize(
                TestLexers.unit("abc"), LexKind.KINDS.vocabulary(), lexer, options);

        assertAll(name,
                () -> assertThat(tokens.size()).isEqualTo(2),
                () -> assertThat(tokens.kind(0)).isSameAs(TestLexers.kind(LexKind.ERROR_TOKEN)),
                () -> assertThat(tokens.text(0)).isEqualTo("abc"),
                () -> assertThat(tokens.kind(1)).isSameAs(TestLexers.kind(LexKind.EOF)),
                () -> assertThat(tokens.diagnostics(0)).hasSize(1),
                () -> assertThat(tokens.diagnostics(0).getFirst().code())
                        .isSameAs(LexCodes.LEXER_CONTRACT_VIOLATED),
                () -> assertThat(tokens.diagnostics(0).getFirst().message().toPlainString())
                        .contains(detail));
    }

    @Test
    @DisplayName("throw policy preserves failure offset and initial modes")
    void preservesContractExceptionContext() {
        final ModeStack modes = TestLexers.baseModes();
        final LexOptions options = LexOptions.defaults().withInitialModes(modes)
                .withContractPolicy(GrammarBugPolicy.THROW);

        final Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(() -> Tokenizer.tokenize(
                TestLexers.unit("x"), LexKind.KINDS.vocabulary(), cx -> TestLexers.kind(LexKind.IDENT), options));

        assertAll(
                () -> assertThat(thrown).isInstanceOf(LexerContractException.class),
                () -> assertThat(((LexerContractException) thrown).offset()).isZero(),
                () -> assertThat(((LexerContractException) thrown).modes()).isSameAs(modes));
    }

    @Test
    @DisplayName("a lexer-thrown contract exception follows report and throw policies unchanged")
    void handlesLexerThrownContractException() {
        final ModeStack modes = TestLexers.baseModes();
        final LexerContractException expected = new LexerContractException("language invariant", 0, modes);
        final Lexer lexer = cx -> {
            throw expected;
        };
        final LexOptions throwing = LexOptions.defaults().withInitialModes(modes)
                .withContractPolicy(GrammarBugPolicy.THROW);
        final LexOptions reporting = throwing.withContractPolicy(GrammarBugPolicy.REPORT);

        assertAll(
                () -> assertThatThrownBy(() -> Tokenizer.tokenize(
                        TestLexers.unit("x"), LexKind.KINDS.vocabulary(), lexer, throwing)).isSameAs(expected),
                () -> assertThat(Tokenizer.tokenize(
                                TestLexers.unit("x"), LexKind.KINDS.vocabulary(), lexer, reporting)
                        .diagnostics(0).getFirst().message().toPlainString())
                        .contains("language invariant"));
    }

    @Test
    @DisplayName("ordinary lexer exceptions propagate unchanged under both policies")
    void propagatesUserException() {
        final IllegalStateException expected = new IllegalStateException("user failure");
        final Lexer lexer = cx -> {
            throw expected;
        };

        assertAll(
                () -> assertThatThrownBy(() -> Tokenizer.tokenize(
                        TestLexers.unit("x"), LexKind.KINDS.vocabulary(), lexer,
                        LexOptions.defaults().withContractPolicy(GrammarBugPolicy.REPORT))).isSameAs(expected),
                () -> assertThatThrownBy(() -> Tokenizer.tokenize(
                        TestLexers.unit("x"), LexKind.KINDS.vocabulary(), lexer,
                        LexOptions.defaults().withContractPolicy(GrammarBugPolicy.THROW))).isSameAs(expected));
    }

    @Test
    @DisplayName("reported contract abort does not invoke finish")
    void skipsFinishAfterAbort() {
        final AtomicBoolean finished = new AtomicBoolean();
        final Lexer lexer = new AbortAwareLexer(finished);

        final TokenBuffer tokens = Tokenizer.tokenize(
                TestLexers.unit("x"), LexKind.KINDS.vocabulary(), lexer);

        assertAll(
                () -> assertThat(finished).isFalse(),
                () -> assertThat(tokens.diagnostics()).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("AN0108"));
    }

    /**
     * Produces every invalid callback result under both contract policies.
     *
     * @return parameterized contract cases
     */
    @NotNull
    private static Stream<Arguments> contractCasesAndPolicies() {
        final List<ContractCase> cases = List.of(
                new ContractCase("zero progress", cx -> TestLexers.kind(LexKind.IDENT), "made no progress"),
                new ContractCase("null result", cx -> {
                    cx.advance();
                    return null;
                }, "returned null"),
                new ContractCase("EOF result", cx -> {
                    cx.advance();
                    return TestLexers.kind(LexKind.EOF);
                }, "returned EOF"),
                new ContractCase("node result", cx -> {
                    cx.advance();
                    return TestLexers.kind(LexKind.FILE);
                }, "non-token kind"),
                new ContractCase("virtual result", cx -> {
                    cx.advance();
                    return TestLexers.kind(LexKind.INDENT);
                }, "returned virtual kind"),
                new ContractCase("foreign result", cx -> {
                    cx.advance();
                    return TestLexers.ForeignKind.KINDS.kind(TestLexers.ForeignKind.TOKEN);
                }, "foreign-registry kind"),
                new ContractCase("derived flag", cx -> {
                    cx.flag(TokenFlags.AT_LINE_START);
                    return TestLexers.kind(LexKind.IDENT);
                }, "flag misuse"),
                new ContractCase("base pop", cx -> {
                    cx.pop();
                    return TestLexers.kind(LexKind.IDENT);
                }, "cannot pop the base mode"),
                new ContractCase("non-virtual emission", cx -> {
                    cx.emitVirtual(TestLexers.kind(LexKind.IDENT));
                    return TestLexers.kind(LexKind.IDENT);
                }, "is not virtual"));
        return cases.stream().flatMap(item -> Stream.of(GrammarBugPolicy.REPORT, GrammarBugPolicy.THROW)
                .map(policy -> Arguments.of(item.name(), policy, item.lexer(), item.detail())));
    }

    /**
     * Holds one invalid lexer and its expected contract detail.
     *
     * @param name the parameterized display name
     * @param lexer the deliberately invalid callback
     * @param detail the expected message fragment
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ContractCase(@NotNull String name, @NotNull Lexer lexer, @NotNull String detail) {
    }

    /**
     * Makes no progress and records whether finish was invoked.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class AbortAwareLexer implements Lexer {

        /**
         * Completion marker owned by the test.
         */
        @NotNull
        private final AtomicBoolean finished;

        /**
         * Creates the broken lexer.
         *
         * @param finished the completion marker
         */
        private AbortAwareLexer(@NotNull final AtomicBoolean finished) {
            this.finished = finished;
        }

        /**
         * Returns without consuming input.
         *
         * @param cx the active context
         * @return an invalid no-progress identifier kind
         */
        @NotNull
        @Override
        public SyntaxKind next(@NotNull final LexContext cx) {
            return TestLexers.kind(LexKind.IDENT);
        }

        /**
         * Records an unexpected finish call.
         *
         * @param cx the finish context
         */
        @Override
        public void finish(@NotNull final LexContext cx) {
            this.finished.set(true);
        }
    }
}
