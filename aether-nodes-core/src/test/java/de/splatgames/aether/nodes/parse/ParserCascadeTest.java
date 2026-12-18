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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies parser-error cascade suppression and grammar-reported diagnostic isolation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ParserCascadeTest {

    @Test
    @DisplayName("recovery consumes do not clear a cascade while a successful match does")
    void tracksCascadeAcrossConsumptionKinds() {
        final ParseResult<Void> result = TestParsers.treeResult(TestParsers.buffer(
                TestParsers.piece(ParseKind.IDENT, "a"),
                TestParsers.piece(ParseKind.IDENT, "b"),
                TestParsers.piece(ParseKind.IDENT, "c")), ParseOptions.tree(), parser -> {
                    parser.error("first");
                    parser.bumpError("second");
                    parser.error("third");
                    parser.expect(TestParsers.kind(ParseKind.IDENT));
                    parser.error("fourth");
                    parser.bump();
                });

        assertAll(
                () -> assertThat(result.diagnostics()).extracting(
                                diagnostic -> diagnostic.message().toPlainString())
                        .containsExactly("first", "fourth"),
                () -> assertThat(result.suppressedDiagnostics()).extracting(
                                diagnostic -> diagnostic.message().toPlainString())
                        .containsExactly("second", "third"),
                () -> assertThat(result.events().errors()).hasSize(4),
                () -> assertThat(result.events().errors()).extracting(SyntaxError::suppressed)
                        .containsExactly(false, true, true, false),
                () -> assertThat(result.events().dump()).contains(
                        "!AN0201@0..1 \"first\"", "!AN0201@0..1 \"second\"",
                        "!AN0201@1..2 \"third\"", "!AN0201@2..3 \"fourth\""));
    }

    @Test
    @DisplayName("report bypasses cascade suppression without activating it")
    void keepsGrammarReportsOutsideCascade() {
        final ParseResult<Void> result = TestParsers.result(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "a")), ParseOptions.defaults(), parser -> {
                    parser.report(Diagnostic.error(parser.currentSpan(), "semantic problem"));
                    parser.error("syntax problem");
                    parser.bump();
                    return null;
                });

        assertAll(
                () -> assertThat(result.diagnostics()).extracting(
                                diagnostic -> diagnostic.message().toPlainString())
                        .containsExactly("semantic problem", "syntax problem"),
                () -> assertThat(result.suppressedDiagnostics()).isEmpty(),
                () -> assertThat(result.errorReported()).isNotNull());
    }

    @Test
    @DisplayName("error and report overloads reject every non-null reference parameter")
    void rejectsNullArguments() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(), ParseOptions.defaults());

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> parser.error((String) null))
                        .withMessage("message"),
                () -> assertThatNullPointerException().isThrownBy(() -> parser.error(null,
                        ParseCodes.UNEXPECTED_TOKEN.template().bind(
                                de.splatgames.aether.nodes.diagnostic.message.Arg.text("message", "x"))))
                        .withMessage("code"),
                () -> assertThatNullPointerException().isThrownBy(() -> parser.error(ParseCodes.UNEXPECTED_TOKEN, null))
                        .withMessage("message"),
                () -> assertThatNullPointerException().isThrownBy(() -> parser.report(null))
                        .withMessage("diagnostic"));
    }
}
