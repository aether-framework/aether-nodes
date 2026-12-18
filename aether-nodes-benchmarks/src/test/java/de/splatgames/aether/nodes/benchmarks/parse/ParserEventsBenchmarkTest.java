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

package de.splatgames.aether.nodes.benchmarks.parse;

import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.parse.ParseEvents;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Smoke-tests event and value parser throughput benchmarks against literal shape oracles.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ParserEventsBenchmarkTest {

    @Test
    @DisplayName("event and value variants consume the same one-mebibyte token input")
    void benchmarkMethodsAgree() {
        final ParserEventsBenchmark benchmark = new ParserEventsBenchmark();
        benchmark.setUp();
        final TokenBuffer tokens = benchmark.tokens();
        final ParseEvents recorded = benchmark.parseEvents();
        final ParseEvents values = benchmark.parseValues();
        int significant = 0;
        for (int index = 0; index < tokens.size(); index++) {
            if (!tokens.kind(index).isTrivia()) {
                significant++;
            }
        }

        final int significantCount = significant;

        assertAll(
                () -> assertThat(tokens.endOffset()).isGreaterThanOrEqualTo(1 << 20),
                () -> assertThat(recorded.tokens()).isSameAs(tokens),
                () -> assertThat(values.tokens()).isSameAs(tokens),
                () -> assertThat(recorded.size()).isEqualTo(significantCount + 2),
                () -> assertThat(values.size()).isZero(),
                () -> assertThat(recorded.errors()).isEmpty(),
                () -> assertThat(values.errors()).isEmpty());
    }
}
