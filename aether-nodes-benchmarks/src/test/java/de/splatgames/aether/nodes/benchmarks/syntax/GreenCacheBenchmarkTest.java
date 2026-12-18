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

package de.splatgames.aether.nodes.benchmarks.syntax;

import de.splatgames.aether.nodes.benchmarks.inputs.BenchmarkInputs;
import de.splatgames.aether.nodes.benchmarks.inputs.ConfigSyntax;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies fresh and warm cache measurements and their auxiliary counter.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GreenCacheBenchmarkTest {

    @Test
    @DisplayName("realistic corpus retains 731 entries in fresh and warm caches")
    void measuresRealisticCorpus() {
        final GreenCacheBenchmark benchmark = benchmark("REALISTIC");
        final GreenCacheBenchmark.Sharing sharing = new GreenCacheBenchmark.Sharing();

        final SyntaxTree fresh = benchmark.buildFresh(sharing);
        final long freshEntries = sharing.entries;
        final SyntaxTree warm = benchmark.buildWarm(sharing);
        final long warmEntries = sharing.entries;
        final SyntaxTree freshAfterWarm = benchmark.buildFresh(sharing);
        final SyntaxTree warmAfterFresh = benchmark.buildWarm(sharing);

        assertAll(
                () -> assertThat(fresh.text()).isEqualTo(BenchmarkInputs.config(4096)),
                () -> assertThat(warm.text()).isEqualTo(BenchmarkInputs.config(4096)),
                () -> assertThat(freshEntries).isEqualTo(731L),
                () -> assertThat(warmEntries).isEqualTo(731L),
                () -> assertThat(sharing.entries).isEqualTo(731L),
                () -> assertThat(fresh.root().element(0).green()).isNotSameAs(warm.root().element(0).green()),
                () -> assertThat(freshAfterWarm.root().element(0).green())
                        .isNotSameAs(warm.root().element(0).green()),
                () -> assertThat(warmAfterFresh.root().element(0).green()).isSameAs(warm.root().element(0).green()));
    }

    @Test
    @DisplayName("repetitive corpus retains 199 entries in fresh and warm caches")
    void measuresRepetitiveCorpus() {
        final GreenCacheBenchmark benchmark = benchmark("REPETITIVE");
        final GreenCacheBenchmark.Sharing sharing = new GreenCacheBenchmark.Sharing();

        final SyntaxTree fresh = benchmark.buildFresh(sharing);
        final long freshEntries = sharing.entries;
        final SyntaxTree warm = benchmark.buildWarm(sharing);

        assertAll(
                () -> assertThat(fresh.text()).isEqualTo(ConfigSyntax.repeated(4096)),
                () -> assertThat(warm.text()).isEqualTo(ConfigSyntax.repeated(4096)),
                () -> assertThat(freshEntries).isEqualTo(199L),
                () -> assertThat(sharing.entries).isEqualTo(199L));
    }

    @Test
    @DisplayName("auxiliary counters clear and benchmark methods reject null counters")
    void managesAuxiliaryCounters() {
        final GreenCacheBenchmark benchmark = benchmark("REALISTIC");
        final GreenCacheBenchmark.Sharing sharing = new GreenCacheBenchmark.Sharing();
        sharing.entries = 17L;
        sharing.clear();

        assertAll(
                () -> assertThat(sharing.entries).isZero(),
                () -> assertThatNullPointerException().isThrownBy(() -> benchmark.buildFresh(null))
                        .withMessageContaining("sharing"),
                () -> assertThatNullPointerException().isThrownBy(() -> benchmark.buildWarm(null))
                        .withMessageContaining("sharing"));
    }

    @Test
    @DisplayName("unknown corpus names are rejected during setup")
    void rejectsUnknownCorpus() {
        final GreenCacheBenchmark benchmark = new GreenCacheBenchmark();
        benchmark.sourceChars = 32;
        benchmark.corpus = "UNKNOWN";

        assertThatIllegalArgumentException().isThrownBy(benchmark::setUp).withMessageContaining("UNKNOWN");
    }

    /**
     * Creates and sets up one small cache benchmark for the named corpus.
     *
     * @param corpus the supported corpus name
     * @return prepared benchmark state
     */
    @NotNull
    private static GreenCacheBenchmark benchmark(@NotNull final String corpus) {
        final GreenCacheBenchmark benchmark = new GreenCacheBenchmark();
        benchmark.sourceChars = 4096;
        benchmark.corpus = corpus;
        benchmark.setUp();
        return benchmark;
    }
}
