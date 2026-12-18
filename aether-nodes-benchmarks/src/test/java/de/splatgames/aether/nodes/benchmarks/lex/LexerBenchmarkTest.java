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

package de.splatgames.aether.nodes.benchmarks.lex;

import de.splatgames.aether.nodes.lex.TokenBuffer;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Smoke-tests every hand-written lexer benchmark against literal source and metadata oracles.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LexerBenchmarkTest {

    @Test
    @DisplayName("all direct and adapted lexer variants reproduce literal one-mebibyte oracles")
    void benchmarkMethodsAgree() {
        final LexerBenchmark benchmark = new LexerBenchmark();
        benchmark.setUp();
        final List<TokenBuffer> code = List.of(
                benchmark.codeHandWritten(),
                benchmark.codeEnumAdapted(),
                benchmark.codeRuleLexer(),
                benchmark.codeHandWrittenRecorded(),
                benchmark.codeEnumAdaptedRecorded());
        final List<TokenBuffer> ini = List.of(
                benchmark.iniHandWritten(),
                benchmark.iniEnumAdapted(),
                benchmark.iniRuleLexer(),
                benchmark.iniHandWrittenRecorded(),
                benchmark.iniEnumAdaptedRecorded());

        assertAll(
                () -> assertThat(code).extracting(TokenBuffer::endOffset).containsOnly(1_048_576),
                () -> assertThat(ini).extracting(TokenBuffer::endOffset).containsOnly(1_048_576),
                () -> assertThat(code).extracting(TokenBuffer::size).containsOnly(454_384),
                () -> assertThat(ini).extracting(TokenBuffer::size).containsOnly(349_527),
                () -> assertThat(code.subList(0, 3)).allSatisfy(buffer -> {
                    assertThat(buffer.hasStates()).isFalse();
                    assertThat(buffer.hasLookahead()).isFalse();
                }),
                () -> assertThat(ini.subList(0, 3)).allSatisfy(buffer -> {
                    assertThat(buffer.hasStates()).isFalse();
                    assertThat(buffer.hasLookahead()).isFalse();
                }),
                () -> assertThat(code.subList(3, 5)).allSatisfy(buffer -> {
                    assertThat(buffer.hasStates()).isTrue();
                    assertThat(buffer.hasLookahead()).isTrue();
                }),
                () -> assertThat(ini.subList(3, 5)).allSatisfy(buffer -> {
                    assertThat(buffer.hasStates()).isTrue();
                    assertThat(buffer.hasLookahead()).isTrue();
                }),
                () -> assertTokenMetadataMatches(code.get(0), code.get(2)),
                () -> assertTokenMetadataMatches(ini.get(0), ini.get(2)));
    }

    /**
     * Asserts that two plain token buffers carry identical token kinds, starts and flags.
     *
     * @param expected the hand-written lexer result
     * @param actual the rule-lexer result
     */
    private static void assertTokenMetadataMatches(@NotNull final TokenBuffer expected,
                                                   @NotNull final TokenBuffer actual) {
        assertThat(actual.size()).isEqualTo(expected.size());
        for (int index = 0; index < expected.size(); index++) {
            final int tokenIndex = index;
            assertAll(
                    () -> assertThat(actual.kind(tokenIndex)).isSameAs(expected.kind(tokenIndex)),
                    () -> assertThat(actual.start(tokenIndex)).isEqualTo(expected.start(tokenIndex)),
                    () -> assertThat(actual.flags(tokenIndex)).isEqualTo(expected.flags(tokenIndex)));
        }
    }
}
