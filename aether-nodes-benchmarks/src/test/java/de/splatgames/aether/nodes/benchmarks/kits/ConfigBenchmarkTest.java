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

package de.splatgames.aether.nodes.benchmarks.kits;

import de.splatgames.aether.nodes.kit.config.ConfigResolution;
import de.splatgames.aether.nodes.kit.config.schema.ValidationResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deterministic configuration-kit benchmark fixtures and smoke invocations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ConfigBenchmarkTest {

    @Test
    @DisplayName("resolves three layers with the default last-wins policy")
    void resolvesThreeLayersLastWins() {
        final ConfigBenchmark benchmark = new ConfigBenchmark();
        final ConfigBenchmark.LastWins state = new ConfigBenchmark.LastWins();
        state.lastWinsDefinitions = 301;
        state.setUp();

        final ConfigResolution resolution = benchmark.resolveLastWins(state);

        assertAll(
                () -> assertThat(resolution.diagnostics()).isEmpty(),
                () -> assertThat(resolution.config().size()).isEqualTo(101),
                () -> assertThat(resolution.config().integer("section_0", "key_0")).isEqualTo(2L),
                () -> assertThat(resolution.config().integer("section_99", "key_99")).isEqualTo(299L),
                () -> assertThat(resolution.config().integer("section_0", "key_100")).isEqualTo(300L));
    }

    @Test
    @DisplayName("unifies layers whose repeated definitions agree")
    void unifiesAgreeingLayers() {
        final ConfigBenchmark benchmark = new ConfigBenchmark();
        final ConfigBenchmark.Unify state = new ConfigBenchmark.Unify();
        state.unifyDefinitions = 300;
        state.setUp();

        final ConfigResolution resolution = benchmark.resolveUnify(state);

        assertAll(
                () -> assertThat(resolution.diagnostics()).isEmpty(),
                () -> assertThat(resolution.config().size()).isEqualTo(100),
                () -> assertThat(resolution.config().integer("section_99", "key_99")).isEqualTo(99L));
    }

    @Test
    @DisplayName("forces the longest clean deferred chain")
    void forcesTheLongestCleanChain() {
        final ConfigBenchmark benchmark = new ConfigBenchmark();
        final ConfigBenchmark.DeferredChain state = new ConfigBenchmark.DeferredChain();
        state.depth = 128;
        state.setUp();

        final ConfigResolution resolution = benchmark.forceDeferredChain(state);

        assertAll(
                () -> assertThat(resolution.diagnostics()).isEmpty(),
                () -> assertThat(resolution.config().size()).isEqualTo(129),
                () -> assertThat(resolution.config().integer("chain", "k0")).isEqualTo(42L),
                () -> assertThat(resolution.config().integer("chain", "k127")).isEqualTo(42L));
    }

    @Test
    @DisplayName("reports AN1024 one deferred link beyond the default depth limit")
    void reportsTheChainOneBeyondTheLimit() {
        final ConfigResolution resolution = ConfigBenchmark.chain(129).resolve();

        assertAll(
                () -> assertThat(resolution.hasErrors()).isTrue(),
                () -> assertThat(resolution.diagnostics()).hasSize(1),
                () -> assertThat(resolution.diagnostics().codeIds()).containsExactly("AN1024"));
    }

    @Test
    @DisplayName("validates every declared schema entry")
    void validatesEveryDeclaredEntry() {
        final ConfigBenchmark benchmark = new ConfigBenchmark();
        final ConfigBenchmark.Validation state = new ConfigBenchmark.Validation();
        state.tables = 2;
        state.setUp();

        final ValidationResult result = benchmark.validateExhaustive(state);

        assertAll(
                () -> assertThat(result.diagnostics()).isEmpty(),
                () -> assertThat(result.checkedEntries()).isEqualTo(200),
                () -> assertThat(result.remainder().size()).isZero());
    }

    @Test
    @DisplayName("suggests the pinned close name and rejects an unrelated lookup")
    void suggestsThePinnedNames() {
        final ConfigBenchmark benchmark = new ConfigBenchmark();
        final List<String> names = ConfigBenchmark.names();
        final ConfigBenchmark.Suggestion state = new ConfigBenchmark.Suggestion();
        state.setUp();
        state.lookup = "key_aclfjufa";

        final String close = benchmark.suggest(state);
        state.lookup = "zzzzzzzzzzzz";
        final String miss = benchmark.suggest(state);

        assertAll(
                () -> assertThat(names).hasSize(1_000).doesNotHaveDuplicates(),
                () -> assertThat(names.getFirst()).isEqualTo("key_vgsaaaaa"),
                () -> assertThat(names.getLast()).isEqualTo("key_acfljufa"),
                () -> assertThat(close).isEqualTo("key_acfljufa"),
                () -> assertThat(miss).isNull());
    }

    @Test
    @DisplayName("rejects negative fixture sizes with the parameter name and value")
    void rejectsNegativeSizes() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ConfigBenchmark.layered(-1, false))
                        .withMessage("definitions must be non-negative: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ConfigBenchmark.chain(-1))
                        .withMessage("depth must be non-negative: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ConfigBenchmark.schema(-1))
                        .withMessage("tables must be non-negative: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ConfigBenchmark.valid(-1))
                        .withMessage("tables must be non-negative: -1"));
    }
}
