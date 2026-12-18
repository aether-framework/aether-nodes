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

package de.splatgames.aether.nodes.parse.grammar;

import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.Parser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static de.splatgames.aether.nodes.parse.grammar.PrattKind.IDENT;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.INDEX;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.L_BRACKET;
import static de.splatgames.aether.nodes.parse.grammar.PrattKind.R_BRACKET;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies grammar-rule invocation and exception propagation through delimited Pratt operators.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RuleTest {

    @Test
    @DisplayName("an empty rule runs once per delimited postfix and receives the active parser")
    void invokesRulePerOccurrence() {
        final AtomicInteger calls = new AtomicInteger();
        final AtomicReference<Parser> firstParser = new AtomicReference<>();
        final Rule rule = parser -> {
            calls.incrementAndGet();
            firstParser.compareAndSet(null, parser);
            assertThat(parser).isSameAs(firstParser.get());
        };
        final OperatorTable table = OperatorTable.builder()
                .postfixDelimited(1, PrattParsers.kind(INDEX), PrattParsers.kind(L_BRACKET),
                        PrattParsers.kind(R_BRACKET), rule)
                .build();

        assertThat(calls).hasValue(0);
        final AtomicReference<Parser> parseParser = new AtomicReference<>();
        final ParseResult<Void> result = PrattParsers.treeResult(PrattParsers.buffer(
                        PrattParsers.piece(IDENT, "a"),
                        PrattParsers.piece(L_BRACKET, "["), PrattParsers.piece(R_BRACKET, "]"),
                        PrattParsers.piece(L_BRACKET, "["), PrattParsers.piece(R_BRACKET, "]")),
                ParseOptions.tree(), parser -> {
                    parseParser.set(parser);
                    Pratt.expression(parser, table, PrattParsers::recordingAtom);
                });

        assertAll(
                () -> assertThat(calls).hasValue(2),
                () -> assertThat(firstParser).hasValue(parseParser.get()),
                () -> assertThat(result.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("an exception thrown by a rule propagates unchanged")
    void propagatesRuleException() {
        final IllegalStateException failure = new IllegalStateException("inner failed");
        final OperatorTable table = OperatorTable.builder()
                .postfixDelimited(1, PrattParsers.kind(INDEX), PrattParsers.kind(L_BRACKET),
                        PrattParsers.kind(R_BRACKET), parser -> {
                            throw failure;
                        })
                .build();

        assertThatThrownBy(() -> PrattParsers.treeResult(PrattParsers.buffer(
                        PrattParsers.piece(IDENT, "a"), PrattParsers.piece(L_BRACKET, "["),
                        PrattParsers.piece(R_BRACKET, "]")),
                ParseOptions.tree(), parser -> Pratt.expression(parser, table, PrattParsers::recordingAtom)))
                .isSameAs(failure);
    }
}
