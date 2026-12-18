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

package de.splatgames.aether.nodes.driver;

import de.splatgames.aether.nodes.driver.build.Job;
import de.splatgames.aether.nodes.driver.build.JobContext;
import de.splatgames.aether.nodes.driver.build.JobExecutor;
import de.splatgames.aether.nodes.driver.build.JobOutcome;
import de.splatgames.aether.nodes.driver.build.UnitResult;
import de.splatgames.aether.nodes.driver.cli.OptionSet;
import de.splatgames.aether.nodes.driver.input.InputScanner;
import de.splatgames.aether.nodes.json.JsonObject;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies compiler-driver builder contracts and immutable snapshots.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class CompilerDriverTest {

    @Test
    @DisplayName("simple builder requires a compiler and source extension")
    void validatesSimpleBuilderRequirements() {
        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(
                        () -> CompilerDriver.simple("calc", "1").sourceExtension(".calc").build())
                        .withMessageContaining("compileEach"),
                () -> assertThatIllegalStateException().isThrownBy(
                        () -> CompilerDriver.simple("calc", "1")
                                .compileEach(_ -> UnitResult.none())
                                .build())
                        .withMessageContaining("sourceExtension"));
    }

    @Test
    @DisplayName("simple builder derives lambda identity and remains reusable")
    void derivesSimpleIdentityAndRemainsReusable() {
        final CompilerDriver.SimpleBuilder builder = CompilerDriver.simple("calc", "1")
                .sourceExtension(".calc")
                .compileEach(_ -> UnitResult.none());

        final CompilerDriver first = builder.build();
        final CompilerDriver second = builder.build();
        final CompilerIdentity expected = CompilerIdentity.of("calc", "1", CompilerDriverTest.class);

        assertAll(
                () -> assertThat(first.identity()).isEqualTo(expected),
                () -> assertThat(second.identity()).isEqualTo(expected),
                () -> assertThat(first.options()).isSameAs(second.options()),
                () -> assertThat(first.toString()).isEqualTo(
                        "CompilerDriver[language=calc, version=1]"));
    }

    @Test
    @DisplayName("full builder requires sources and compiler")
    void validatesFullBuilderRequirements() {
        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(
                        () -> CompilerDriver.builder(FacadeFixtures.IDENTITY)
                                .compiler(_ -> UnitResult.none(), null)
                                .build())
                        .withMessageContaining("sources"),
                () -> assertThatIllegalStateException().isThrownBy(
                        () -> CompilerDriver.builder(FacadeFixtures.IDENTITY)
                                .sources(InputScanner.extensions(".calc"))
                                .build())
                        .withMessageContaining("compiler"));
    }

    @Test
    @DisplayName("full builder snapshots are reusable and require an explicit target without output options")
    void reusesFullBuilderSnapshots() {
        final CompilerDriver.Builder builder = configuredBuilder();
        final CompilerDriver first = builder.build();
        final CompilerDriver second = builder.compileThreadStackSize(1_048_576L).build();

        assertAll(
                () -> assertThat(first).isNotSameAs(second),
                () -> assertThat(first.identity()).isSameAs(second.identity()),
                () -> assertThat(first.options()).isSameAs(second.options()),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> configuredBuilder().options(OptionSet.builder().build()).build())
                        .withMessageContaining("output target"));
    }

    @Test
    @DisplayName("validates stack size and environment option variable bounds")
    void validatesScalarBounds() {
        final CompilerDriver.Builder builder = configuredBuilder();

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> builder.compileThreadStackSize(1_048_575L)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> builder.compileThreadStackSize(17_179_869_185L)),
                () -> assertThat(builder.compileThreadStackSize(1_048_576L)).isSameAs(builder),
                () -> assertThat(builder.compileThreadStackSize(17_179_869_184L)).isSameAs(builder),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> builder.envOptionsVariable("")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> builder.envOptionsVariable("A=B")),
                () -> assertThat(builder.envOptionsVariable("CALC_OPTIONS")).isSameAs(builder),
                () -> assertThat(builder.envOptionsVariable(null)).isSameAs(builder),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.watchOptions(null))
                        .withMessage("options"));
    }

    @Test
    @DisplayName("rejects duplicate and unregistered external executors")
    void validatesExternalExecutors() {
        final CompilerDriver.Builder duplicates = configuredBuilder();
        final JobExecutor executor = new TestExecutor("tool");
        duplicates.executor(executor);

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> duplicates.executor(executor)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> configuredBuilder().externalJob("missing", JsonObject.empty()).build())
                        .withMessageContaining("missing"));
    }

    /**
     * Returns a builder with all required services configured.
     */
    @NotNull
    private static CompilerDriver.Builder configuredBuilder() {
        return CompilerDriver.builder(FacadeFixtures.IDENTITY)
                .sources(InputScanner.extensions(".calc"))
                .compiler(_ -> UnitResult.none(), null);
    }

    /**
     * Minimal external executor used only for registration validation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TestExecutor implements JobExecutor {

        /**
         * Stable executor name.
         */
        @NotNull
        private final String name;

        /**
         * Creates one named executor.
         *
         * @param name executor name
         */
        private TestExecutor(@NotNull final String name) {
            this.name = name;
        }

        /**
         * Returns the configured name.
         *
         * @return executor name
         */
        @NotNull
        @Override
        public String name() {
            return this.name;
        }

        /**
         * Completes without producing data.
         *
         * @param job ignored external job
         * @param context ignored job context
         * @return successful outcome
         */
        @NotNull
        @Override
        public JobOutcome execute(@NotNull final Job.External job, @NotNull final JobContext context) {
            return new JobOutcome.Succeeded();
        }
    }
}
