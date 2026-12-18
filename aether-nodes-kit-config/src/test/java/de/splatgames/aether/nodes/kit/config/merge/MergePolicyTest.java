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

package de.splatgames.aether.nodes.kit.config.merge;

import de.splatgames.aether.nodes.kit.config.ConfigPath;
import de.splatgames.aether.nodes.kit.config.KeyNormalizer;
import de.splatgames.aether.nodes.kit.config.Layer;
import de.splatgames.aether.nodes.kit.config.LayeredConfig;
import de.splatgames.aether.nodes.kit.config.ResolveOptions;
import de.splatgames.aether.nodes.kit.config.value.IntegerValue;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable merge-policy construction and longest-prefix selection.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MergePolicyTest {

    @Test
    @DisplayName("defaults use the shared last-wins strategy")
    void exposesDefaults() {
        final MergePolicy policy = MergePolicy.defaults();

        assertAll(
                () -> assertThat(policy).isSameAs(MergePolicy.defaults()),
                () -> assertThat(policy.defaultStrategy()).isSameAs(MergeStrategy.lastWins()),
                () -> assertThat(policy.overrides()).isEmpty(),
                () -> assertThat(policy.toString()).isEqualTo("MergePolicy[default lastWins, 0 overrides]"));
    }

    @Test
    @DisplayName("the longest exact prefix wins including an exact leaf match")
    void selectsLongestPrefix() {
        final MergePolicy policy = MergePolicy.of(MergeStrategy.lastWins())
                .with(ConfigPath.of("server"), MergeStrategy.accumulate())
                .with(ConfigPath.of("server", "tls"), MergeStrategy.unify());

        assertAll(
                () -> assertThat(policy.strategyFor(ConfigPath.of("server")))
                        .isSameAs(MergeStrategy.accumulate()),
                () -> assertThat(policy.strategyFor(ConfigPath.of("server", "tls")))
                        .isSameAs(MergeStrategy.unify()),
                () -> assertThat(policy.strategyFor(ConfigPath.of("server", "tls", "enabled")))
                        .isSameAs(MergeStrategy.unify()),
                () -> assertThat(policy.strategyFor(ConfigPath.of("Server", "tls")))
                        .isSameAs(MergeStrategy.lastWins()));
    }

    @Test
    @DisplayName("replacing a prefix keeps its first position and uses the later strategy")
    void replacesWithoutReordering() {
        final ConfigPath first = ConfigPath.of("first");
        final ConfigPath second = ConfigPath.of("second");
        final MergePolicy policy = MergePolicy.defaults()
                .with(first, MergeStrategy.accumulate())
                .with(second, MergeStrategy.unify())
                .with(first, MergeStrategy.priorities());

        assertAll(
                () -> assertThat(policy.overrides().sequencedKeySet()).containsExactly(first, second),
                () -> assertThat(policy.strategyFor(first)).isSameAs(MergeStrategy.priorities()),
                () -> assertThat(MergePolicy.defaults().overrides()).isEmpty());
    }

    @Test
    @DisplayName("resolution normalizes policy prefixes and lets the later normalized duplicate win")
    void normalizesPrefixesDuringResolution() {
        final MergePolicy policy = MergePolicy.defaults()
                .with(ConfigPath.of("Server"), MergeStrategy.accumulate())
                .with(ConfigPath.of("server"), MergeStrategy.unify());
        final ResolveOptions options = ResolveOptions.builder().mergePolicy(policy).build();
        final var result = LayeredConfig.builder(KeyNormalizer.asciiLowerCase())
                .set(Layer.DEFAULT, ConfigPath.of("SERVER", "port"), IntegerValue.of(1), null)
                .set(Layer.DEFAULT, ConfigPath.of("server", "PORT"), IntegerValue.of(1), null)
                .build()
                .resolve(options)
                .configOrThrow();

        assertThat(result.value(ConfigPath.of("server", "port"))).isEqualTo(IntegerValue.of(1));
    }

    @Test
    @DisplayName("the last assignment wins after repeated and normalized duplicate prefixes")
    void keepsNormalizedAssignmentRecency() {
        final MergePolicy policy = MergePolicy.defaults()
                .with(ConfigPath.of("Server"), MergeStrategy.unify())
                .with(ConfigPath.of("server"), MergeStrategy.accumulate())
                .with(ConfigPath.of("Server"), MergeStrategy.lastWins());
        final ResolveOptions options = ResolveOptions.builder().mergePolicy(policy).build();
        final var result = LayeredConfig.builder(KeyNormalizer.asciiLowerCase())
                .set(Layer.DEFAULT, ConfigPath.of("server", "port"), IntegerValue.of(1), null)
                .set(Layer.DEFAULT, ConfigPath.of("SERVER", "PORT"), IntegerValue.of(2), null)
                .build()
                .resolve(options)
                .configOrThrow();

        assertThat(result.integer("server", "port")).isEqualTo(2L);
    }

    @Test
    @DisplayName("public operations reject null arguments")
    @SuppressWarnings("DataFlowIssue")
    void rejectsNulls() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> MergePolicy.of(null)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> MergePolicy.defaults().with(null, MergeStrategy.unify())),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> MergePolicy.defaults().with(ConfigPath.of("x"), null)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> MergePolicy.defaults().strategyFor(null)));
    }
}
