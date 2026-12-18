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

package de.splatgames.aether.nodes.kit.config;

import de.splatgames.aether.nodes.kit.config.merge.MergePolicy;
import de.splatgames.aether.nodes.kit.config.merge.MergeStrategy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable resolution options and reusable builder state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ResolveOptionsTest {

    @Test
    @DisplayName("defaults are shared and select the default policy and limits")
    void exposesDefaults() {
        final ResolveOptions options = ResolveOptions.defaults();

        assertAll(
                () -> assertThat(options).isSameAs(ResolveOptions.defaults()),
                () -> assertThat(options.mergePolicy()).isSameAs(MergePolicy.defaults()),
                () -> assertThat(options.limits()).isSameAs(ConfigLimits.defaults()),
                () -> assertThat(options.forceDeferred()).isTrue());
    }

    @Test
    @DisplayName("a new builder starts with defaults")
    void builderStartsWithDefaults() {
        final ResolveOptions options = ResolveOptions.builder().build();

        assertAll(
                () -> assertThat(options).isNotSameAs(ResolveOptions.defaults()),
                () -> assertThat(options.mergePolicy()).isSameAs(MergePolicy.defaults()),
                () -> assertThat(options.limits()).isSameAs(ConfigLimits.defaults()),
                () -> assertThat(options.forceDeferred()).isTrue());
    }

    @Test
    @DisplayName("a builder is reusable and earlier options stay unchanged")
    void reusesBuilder() {
        final ResolveOptions.Builder builder = ResolveOptions.builder();
        final ResolveOptions first = builder.build();
        final MergePolicy policy = MergePolicy.of(MergeStrategy.unify());
        final ConfigLimits limits = ConfigLimits.defaults().withMaxDefinitions(7);
        final ResolveOptions second = builder.mergePolicy(policy).limits(limits).forceDeferred(false).build();

        assertAll(
                () -> assertThat(first.mergePolicy()).isSameAs(MergePolicy.defaults()),
                () -> assertThat(first.limits()).isSameAs(ConfigLimits.defaults()),
                () -> assertThat(first.forceDeferred()).isTrue(),
                () -> assertThat(second.mergePolicy()).isSameAs(policy),
                () -> assertThat(second.limits()).isSameAs(limits),
                () -> assertThat(second.forceDeferred()).isFalse());
    }

    @Test
    @DisplayName("the summary includes the forcing option")
    void rendersSummary() {
        assertThat(ResolveOptions.defaults().toString()).isEqualTo(
                "ResolveOptions[policy=MergePolicy[default lastWins, 0 overrides], "
                        + "limits=ConfigLimits[maxDefinitions=1000000, maxPathDepth=64, maxValueNesting=256, "
                        + "maxForceDepth=128, maxListElements=1000000], forceDeferred=true]");
    }

    @Test
    @DisplayName("builder setters reject null")
    @SuppressWarnings("DataFlowIssue")
    void rejectsNulls() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(
                        () -> ResolveOptions.builder().mergePolicy(null)).withMessage("policy"),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> ResolveOptions.builder().limits(null)).withMessage("limits"));
    }
}
