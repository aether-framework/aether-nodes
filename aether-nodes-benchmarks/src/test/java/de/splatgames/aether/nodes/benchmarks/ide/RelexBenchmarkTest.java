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

package de.splatgames.aether.nodes.benchmarks.ide;

import de.splatgames.aether.nodes.ide.relex.RelexResult;
import de.splatgames.aether.nodes.ide.relex.RelexVerifier;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Smoke-tests incremental and full relex benchmark operations against literal deterministic-input oracles.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RelexBenchmarkTest {

    /**
     * Minimum input length used by smoke tests.
     */
    private static final int INPUT_SIZE = 102_400;

    /**
     * Exact token counts for the four deterministic edited inputs.
     */
    @NotNull
    private static final Map<String, Integer> TOKEN_COUNTS = Map.of(
            "START", 27_907,
            "MIDDLE", 27_906,
            "END", 27_907,
            "UNCLOSED_QUOTE", 16_039);

    @Test
    @DisplayName("every edit benchmark produces its literal size and equals full tokenization")
    void benchmarkMethodsAgree() {
        final List<Executable> checks = Arrays.stream(
                        new String[]{"START", "MIDDLE", "END", "UNCLOSED_QUOTE"})
                .<Executable>map(edit -> () -> assertEdit(edit))
                .toList();

        assertAll(checks);
    }

    /**
     * Runs and verifies one benchmark edit variant.
     *
     * @param edit the benchmark edit parameter
     */
    private static void assertEdit(@NotNull final String edit) {
        final RelexBenchmark benchmark = new RelexBenchmark();
        benchmark.size = INPUT_SIZE;
        benchmark.edit = edit;
        benchmark.setUp();

        final RelexResult incremental = benchmark.incremental();
        final TokenBuffer full = benchmark.full();
        final int editedLength = "UNCLOSED_QUOTE".equals(edit) ? 102_408 : 102_410;
        assertAll(
                () -> assertThat(incremental.incremental()).isTrue(),
                () -> assertThat(incremental.resynchronized())
                        .as("resynchronization for %s", edit)
                        .isEqualTo("START".equals(edit) || "MIDDLE".equals(edit)),
                () -> assertThat(incremental.tokens().endOffset()).isEqualTo(editedLength),
                () -> assertThat(incremental.tokens().size()).isEqualTo(TOKEN_COUNTS.get(edit)),
                () -> assertThat(full.size()).isEqualTo(TOKEN_COUNTS.get(edit)),
                () -> assertThat(RelexVerifier.firstDifference(incremental.tokens(), full)).isNull());
    }
}
