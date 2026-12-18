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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies cancellation before, between and within lexer scans.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenizerCancellationTest {

    @Test
    @DisplayName("pre-cancelled empty input aborts before finish or buffer creation")
    void checksCancellationBeforeEmptyRun() {
        final Cancellation cancellation = () -> true;
        final LexOptions options = LexOptions.defaults().withCancellation(cancellation);

        assertThatThrownBy(() -> Tokenizer.tokenize(
                TestLexers.unit(""), LexKind.KINDS.vocabulary(), TestLexers.SIMPLE, options))
                .isInstanceOf(CancelledException.class);
    }

    @Test
    @DisplayName("long token sequences poll cancellation within one token interval")
    void checksCancellationBetweenTokens() {
        final AtomicInteger checks = new AtomicInteger();
        final Cancellation cancellation = () -> checks.incrementAndGet() >= 2;
        final LexOptions options = LexOptions.defaults().withCancellation(cancellation);

        assertThatThrownBy(() -> Tokenizer.tokenize(
                TestLexers.unit("x".repeat(10_000)), LexKind.KINDS.vocabulary(),
                cx -> {
                    cx.advance();
                    return TestLexers.kind(LexKind.IDENT);
                }, options)).isInstanceOf(CancelledException.class);
        assertThat(checks.get()).isBetween(2, 3);
    }

    @Test
    @DisplayName("relexing a large copied prefix polls cancellation before reaching its suffix")
    void checksCancellationWhileCopyingRelexPrefix() {
        final TokenBuffer original = Tokenizer.tokenize(
                TestLexers.unit("x".repeat(LexOptions.CANCELLATION_INTERVAL + 100)),
                LexKind.KINDS.vocabulary(), cx -> {
                    cx.advance();
                    return TestLexers.kind(LexKind.IDENT);
                });
        final AtomicInteger checks = new AtomicInteger();
        final LexOptions options = LexOptions.defaults().withCancellation(() -> checks.incrementAndGet() >= 2);

        assertThatThrownBy(() -> Tokenizer.relexFrom(
                original, original.size() - 1, TestLexers.baseModes(), TestLexers.SIMPLE, options))
                .isInstanceOf(CancelledException.class);
        assertThat(checks).hasValue(2);
    }

    @Test
    @DisplayName("short relexing performs one pre-suffix cancellation poll")
    void checksCancellationOnceBeforeShortRelexSuffix() {
        final TokenBuffer original = Tokenizer.tokenize(
                TestLexers.unit("x+y"), LexKind.KINDS.vocabulary(), TestLexers.SIMPLE);
        final AtomicInteger checks = new AtomicInteger();
        final LexOptions options = LexOptions.defaults().withCancellation(() -> checks.incrementAndGet() >= 2);

        final TokenBuffer relexed = Tokenizer.relexFrom(
                original, 1, TestLexers.baseModes(), TestLexers.SIMPLE, options);

        assertThat(relexed.dump()).isEqualTo(original.dump());
        assertThat(checks).hasValue(1);
    }

    @Test
    @DisplayName("one huge eat-while token polls cancellation inside the scan")
    void checksCancellationInsideToken() {
        final AtomicInteger checks = new AtomicInteger();
        final Cancellation cancellation = () -> checks.incrementAndGet() >= 2;
        final LexOptions options = LexOptions.defaults().withCancellation(cancellation);
        final Lexer lexer = cx -> {
            cx.eatWhile(CharClass.ASCII_LETTER);
            return TestLexers.kind(LexKind.IDENT);
        };

        assertThatThrownBy(() -> Tokenizer.tokenize(
                TestLexers.unit("x".repeat(1_000_000)), LexKind.KINDS.vocabulary(), lexer, options))
                .isInstanceOf(CancelledException.class);
        assertThat(checks).hasValue(2);
    }

    @Test
    @DisplayName("eat-through also observes cancellation before scanning a large region")
    void checksCancellationInsideTerminatorScan() {
        final AtomicInteger checks = new AtomicInteger();
        final Cancellation cancellation = () -> checks.incrementAndGet() >= 2;
        final LexOptions options = LexOptions.defaults().withCancellation(cancellation);
        final Lexer lexer = cx -> {
            cx.eatThrough("*/");
            return TestLexers.kind(LexKind.IDENT);
        };

        assertThatThrownBy(() -> Tokenizer.tokenize(
                TestLexers.unit("x".repeat(200_000)), LexKind.KINDS.vocabulary(), lexer, options))
                .isInstanceOf(CancelledException.class);
        assertThat(checks).hasValue(2);
    }
}
