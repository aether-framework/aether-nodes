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

package de.splatgames.aether.nodes.driver.build.internal;

import de.splatgames.aether.nodes.driver.build.UnitResult;
import de.splatgames.aether.nodes.driver.cache.Digest;
import de.splatgames.aether.nodes.driver.cli.OptionSet;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies build-setting defaults, defensive copies, bounds, and single-use builder lifecycle.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BuildSettingsTest {

    @Test
    @DisplayName("supplies documented defaults and snapshots sorted environment values")
    void suppliesDefaultsAndCopies() {
        final Map<String, String> environment = new LinkedHashMap<>();
        environment.put("Z", "last");
        environment.put("A", "first");
        final BuildSettings.Builder<Void> builder = builder().environment(environment);
        final BuildSettings<Void> settings = builder.build();
        environment.clear();

        assertAll(
                () -> assertThat(settings.workingDirectory()).isAbsolute(),
                () -> assertThat(settings.environment()).containsExactly(
                        Map.entry("A", "first"), Map.entry("Z", "last")),
                () -> assertThat(settings.jobs()).isEqualTo(1),
                () -> assertThat(settings.stackSize()).isEqualTo(33_554_432L),
                () -> assertThat(settings.cancelGrace()).isEqualTo(Duration.ofSeconds(2L)),
                () -> assertThat(settings.codec()).isNull(),
                () -> assertThat(settings.scanner()).isNull(),
                () -> assertThat(settings.verifyCache()).isFalse(),
                () -> assertThat(settings.explainCache()).isFalse(),
                () -> assertThatIllegalStateException()
                        .isThrownBy(builder::build)
                        .withMessage("builder was already used"));
    }

    @Test
    @DisplayName("rejects worker, stack, grace, and textual settings outside their contracts")
    void rejectsInvalidSettings() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> builder().jobs(0))
                        .withMessageContaining("jobs"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> builder().jobs(4097))
                        .withMessageContaining("jobs"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> builder().stackSize(1_048_575L))
                        .withMessageContaining("stackSize"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> builder().cancelGrace(Duration.ZERO))
                        .withMessageContaining("positive"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> builder().cacheDisplayPath(""))
                        .withMessageContaining("path"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> builder().environment(Map.of("", "value")))
                        .withMessageContaining("environment name"));
    }

    /**
     * Creates a fresh minimally configured builder.
     *
     * @return open builder
     */
    @NotNull
    private static BuildSettings.Builder<Void> builder() {
        return BuildSettings.builder(
                _ -> UnitResult.none(),
                OptionSet.standard().defaults(),
                Path.of("."),
                KeySalt.of("framework", "language", "1", Digest.of(new byte[]{1})));
    }
}
