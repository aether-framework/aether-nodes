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

package de.splatgames.aether.nodes.kit.config.schema;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.kit.config.ConfigPath;
import de.splatgames.aether.nodes.kit.config.Layer;
import de.splatgames.aether.nodes.kit.config.LayeredConfig;
import de.splatgames.aether.nodes.kit.config.ResolvedConfig;
import de.splatgames.aether.nodes.kit.config.value.ConfigValue;
import de.splatgames.aether.nodes.kit.config.value.StringValue;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bounded cancellation polling and fork cleanup on abrupt validation completion.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SchemaCancellationTest {

    /**
     * User layer for generated entries.
     */
    @NotNull
    private static final Layer USER = Layer.of("user", 10);

    @Test
    @DisplayName("already requested cancellation aborts before any validation diagnostic")
    void observesInitialCancellation() {
        final Diagnostics diagnostics = Diagnostics.create();
        final ConfigSchema schema = ConfigSchema.builder().additionalKeys(ValueTypes.integer()).build();

        assertThatThrownBy(() -> schema.validate(
                config(1), ValidationOptions.exhaustive(), diagnostics, () -> true))
                .isInstanceOf(CancelledException.class);
        final DiagnosticList finished = diagnostics.finish();
        assertThat(finished).isEmpty();
    }

    @Test
    @DisplayName("cancellation after 300 callbacks joins diagnostics already emitted")
    void joinsDiagnosticsBeforePropagatingCancellation() {
        final AtomicInteger checks = new AtomicInteger();
        final ValueType rejecting = new ValueType() {
            @Override
            @NotNull
            public String describe() {
                return "integer";
            }

            @Override
            public boolean check(@NotNull final ConfigValue value, @NotNull final CheckContext context) {
                checks.incrementAndGet();
                final ErrorReported ignored = context.typeMismatch("integer", value);
                return false;
            }
        };
        final ConfigSchema schema = ConfigSchema.builder().additionalKeys(rejecting).build();
        final Diagnostics diagnostics = Diagnostics.create();
        final Cancellation cancellation = () -> checks.get() >= 300;

        assertThatThrownBy(() -> schema.validate(
                config(1_000), ValidationOptions.exhaustive(), diagnostics, cancellation))
                .isInstanceOf(CancelledException.class);
        final DiagnosticList finished = diagnostics.finish();

        assertAll(
                () -> assertThat(checks.get()).isBetween(300, 428),
                () -> assertThat(finished).isNotEmpty(),
                () -> assertThat(finished.codeIds()).containsOnly("AN1042"));
    }

    /**
     * Resolves sequential string entries.
     *
     * @param count entry count
     * @return resolved configuration
     */
    @NotNull
    private static ResolvedConfig config(final int count) {
        final LayeredConfig.Builder builder = LayeredConfig.builder();
        for (int index = 0; index < count; index++) {
            builder.set(USER, ConfigPath.of("k" + index), StringValue.of("wrong"), null);
        }
        return builder.build().resolve().configOrThrow();
    }
}
