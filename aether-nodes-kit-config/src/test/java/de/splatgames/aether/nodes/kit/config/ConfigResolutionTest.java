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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.DiagnosticException;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kit.config.merge.MergeOutcome;
import de.splatgames.aether.nodes.kit.config.merge.MergePolicy;
import de.splatgames.aether.nodes.kit.config.merge.MergeStrategy;
import de.splatgames.aether.nodes.kit.config.value.IntegerValue;
import de.splatgames.aether.nodes.kit.config.value.UnknownValue;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies completion access, fail-fast conversion, and bounded result text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConfigResolutionTest {

    @Test
    @DisplayName("a complete error-free resolution returns its configuration")
    void returnsSuccessfulConfiguration() {
        final ConfigResolution resolution = new ConfigResolution(
                ResolvedConfig.empty(), DiagnosticList.empty(), ConfigResolution.Completion.COMPLETE);

        assertAll(
                () -> assertThat(resolution.configOrThrow()).isSameAs(ResolvedConfig.empty()),
                () -> assertThat(resolution.hasErrors()).isFalse(),
                () -> assertThat(resolution.completion()).isEqualTo(ConfigResolution.Completion.COMPLETE),
                () -> assertThat(resolution.toString())
                        .isEqualTo("ConfigResolution[COMPLETE, 0 entries, 0 errors]"));
    }

    @Test
    @DisplayName("cancellation throws the shared cancellation instance before diagnostic conversion")
    void rethrowsCancellation() {
        final Diagnostics diagnostics = Diagnostics.create();
        diagnostics.error(KitConfigCodes.CONFLICTING_VALUES, null, Arg.code("path", "x"));
        final ConfigResolution resolution = new ConfigResolution(
                ResolvedConfig.empty(), diagnostics.finish(), ConfigResolution.Completion.CANCELLED);

        assertThatThrownBy(resolution::configOrThrow).isSameAs(CancelledException.shared());
    }

    @Test
    @DisplayName("an error in a non-cancelled result becomes a diagnostic exception")
    void throwsDiagnosticException() {
        final Diagnostics diagnostics = Diagnostics.create();
        diagnostics.error(KitConfigCodes.CONFLICTING_VALUES, null, Arg.code("path", "x"));
        final ConfigResolution resolution = new ConfigResolution(
                ResolvedConfig.empty(), diagnostics.finish(), ConfigResolution.Completion.LIMIT_EXCEEDED);

        assertAll(
                () -> assertThat(resolution.hasErrors()).isTrue(),
                () -> assertThatThrownBy(resolution::configOrThrow).isInstanceOf(DiagnosticException.class));
    }

    @Test
    @DisplayName("entry cancellation yields an empty cancelled result without diagnostics")
    void convertsEntryCancellation() {
        final Diagnostics diagnostics = Diagnostics.create();
        final ConfigResolution resolution = LayeredConfig.builder()
                .set(Layer.DEFAULT, ConfigPath.of("a"), IntegerValue.of(1), null)
                .build()
                .resolve(ResolveOptions.defaults(), diagnostics, () -> true);

        assertAll(
                () -> assertThat(resolution.completion()).isEqualTo(ConfigResolution.Completion.CANCELLED),
                () -> assertThat(resolution.config().size()).isZero(),
                () -> assertThat(resolution.diagnostics()).isEmpty(),
                () -> assertThatThrownBy(resolution::configOrThrow).isSameAs(CancelledException.shared()));
        diagnostics.finish();
    }

    @Test
    @DisplayName("a cancellation exception from a strategy becomes a cancelled result")
    void convertsStrategyCancellation() {
        final MergeStrategy strategy = context -> {
            throw CancelledException.shared();
        };
        final ResolveOptions options = ResolveOptions.builder()
                .mergePolicy(MergePolicy.of(strategy))
                .build();
        final ConfigResolution resolution = LayeredConfig.builder()
                .set(Layer.DEFAULT, ConfigPath.of("a"), IntegerValue.of(1), null)
                .build()
                .resolve(options);

        assertAll(
                () -> assertThat(resolution.completion()).isEqualTo(ConfigResolution.Completion.CANCELLED),
                () -> assertThat(resolution.config().size()).isZero());
    }

    @Test
    @DisplayName("leaf polling retains exactly 512 completed entries after cancellation is requested at 300")
    void retainsCompletedEntriesAtLeafPoll() {
        final LayeredConfig.Builder builder = LayeredConfig.builder();
        for (int index = 0; index < 1_000; index++) {
            builder.set(Layer.DEFAULT, ConfigPath.of("k" + index), IntegerValue.of(index), null);
        }
        final AtomicBoolean cancelled = new AtomicBoolean();
        final AtomicInteger calls = new AtomicInteger();
        final MergeStrategy strategy = context -> {
            if (calls.incrementAndGet() == 300) {
                cancelled.set(true);
            }
            return MergeOutcome.winner(context.candidates().getLast());
        };
        final ResolveOptions options = ResolveOptions.builder()
                .mergePolicy(MergePolicy.of(strategy))
                .build();
        final Diagnostics diagnostics = Diagnostics.create();
        final Cancellation cancellation = cancelled::get;

        final ConfigResolution resolution = builder.build().resolve(options, diagnostics, cancellation);

        assertAll(
                () -> assertThat(resolution.completion()).isEqualTo(ConfigResolution.Completion.CANCELLED),
                () -> assertThat(resolution.config().size()).isEqualTo(512),
                () -> assertThat(calls).hasValue(512));
        diagnostics.finish();
    }

    @Test
    @DisplayName("external collectors receive joined diagnostics and vouch for their conflict proofs")
    void joinsDiagnosticsIntoCallerCollector() {
        final MergeStrategy strategy = context -> MergeOutcome.conflict(
                context.reportConflict(context.candidates()), context.candidates());
        final ResolveOptions options = ResolveOptions.builder()
                .mergePolicy(MergePolicy.of(strategy))
                .build();
        final Diagnostics diagnostics = Diagnostics.create();
        final ConfigResolution resolution = LayeredConfig.builder()
                .set(Layer.DEFAULT, ConfigPath.of("a"), IntegerValue.of(1), null)
                .build()
                .resolve(options, diagnostics, Cancellation.NONE);
        final UnknownValue poisoned = (UnknownValue) resolution.config().value(ConfigPath.of("a"));

        assertAll(
                () -> assertThat(resolution.diagnostics()).containsExactlyElementsOf(diagnostics.snapshot()),
                () -> assertThat(diagnostics.vouchesFor(poisoned.poison())).isTrue());
        diagnostics.finish();
    }
}
