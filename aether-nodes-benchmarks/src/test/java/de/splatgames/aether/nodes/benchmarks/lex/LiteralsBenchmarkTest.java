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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that literal benchmark decoders agree on every prepared success case.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LiteralsBenchmarkTest {

    @Test
    @DisplayName("framework and JDK decoders produce identical accumulated values")
    void decodersAgree() {
        final LiteralsBenchmark benchmark = new LiteralsBenchmark();
        benchmark.setUp();
        final long integerAether = benchmark.parseLongAether();
        final long integerJdk = benchmark.parseLongJdk();
        final long grouped = benchmark.parseLongGrouped();
        final double doubleAether = benchmark.parseDoubleAether();
        final double doubleJdk = benchmark.parseDoubleJdk();

        assertAll(
                () -> assertThat(integerAether).isEqualTo(integerJdk),
                () -> assertThat(grouped).isEqualTo(integerJdk),
                () -> assertThat(doubleAether).isEqualTo(doubleJdk));
    }
}
