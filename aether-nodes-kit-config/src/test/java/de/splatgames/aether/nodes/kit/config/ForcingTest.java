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
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kit.config.merge.MergeOutcome;
import de.splatgames.aether.nodes.kit.config.merge.MergePolicy;
import de.splatgames.aether.nodes.kit.config.merge.MergeStrategy;
import de.splatgames.aether.nodes.kit.config.value.ConfigValue;
import de.splatgames.aether.nodes.kit.config.value.DeferredComputation;
import de.splatgames.aether.nodes.kit.config.value.DeferredValue;
import de.splatgames.aether.nodes.kit.config.value.ForceContext;
import de.splatgames.aether.nodes.kit.config.value.IntegerValue;
import de.splatgames.aether.nodes.kit.config.value.ListValue;
import de.splatgames.aether.nodes.kit.config.value.StringValue;
import de.splatgames.aether.nodes.kit.config.value.UnknownValue;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deferred winner forcing, identity memoization, context lifetime, and forced-result validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ForcingTest {

    /**
     * Shared layer for forcing scenarios.
     */
    private static final Layer USER = Layer.of("user", 10);

    @Test
    @DisplayName("winner forcing can be disabled while merge comparisons still force candidates")
    void honorsForceDeferredOption() {
        final int[] winnerComputations = {0};
        final DeferredValue winner = DeferredValue.of(context -> {
            winnerComputations[0]++;
            return IntegerValue.of(1);
        });
        final ResolveOptions provenanceOnly = ResolveOptions.builder().forceDeferred(false).build();
        final ConfigResolution unforced = LayeredConfig.builder()
                .set(USER, ConfigPath.of("x"), winner, null)
                .build()
                .resolve(provenanceOnly);

        final int[] comparisonComputations = {0};
        final ResolveOptions unifying = ResolveOptions.builder()
                .mergePolicy(MergePolicy.of(MergeStrategy.unify()))
                .forceDeferred(false)
                .build();
        final ConfigResolution compared = LayeredConfig.builder()
                .set(USER, ConfigPath.of("x"), DeferredValue.of(context -> {
                    comparisonComputations[0]++;
                    return IntegerValue.of(2);
                }), null)
                .set(USER, ConfigPath.of("x"), DeferredValue.of(context -> {
                    comparisonComputations[0]++;
                    return IntegerValue.of(2);
                }), null)
                .build()
                .resolve(unifying);

        assertAll(
                () -> assertThat(unforced.diagnostics()).isEmpty(),
                () -> assertThat(unforced.config().value(ConfigPath.of("x"))).isSameAs(winner),
                () -> assertThat(winnerComputations[0]).isZero(),
                () -> assertThat(compared.diagnostics()).isEmpty(),
                () -> assertThat(compared.config().integer("x")).isEqualTo(2L),
                () -> assertThat(comparisonComputations[0]).isEqualTo(2));
    }

    @Test
    @DisplayName("deferred values returned by a strategy follow the winner-forcing option")
    void forcesDeferredMergedValuesOnlyWhenEnabled() {
        final int[] computations = {0};
        final AtomicReference<Definition> observedWinner = new AtomicReference<>();
        final DeferredValue merged = DeferredValue.of(context -> {
            computations[0]++;
            observedWinner.set(context.definition());
            return IntegerValue.of(9);
        });
        final MergeStrategy strategy = context -> {
            final Definition winner = context.candidates().getFirst();
            return MergeOutcome.merged(
                    merged,
                    ConfigProvenance.Kind.UNIFIED,
                    winner,
                    List.of(winner),
                    List.of());
        };
        final LayeredConfig layered = LayeredConfig.builder()
                .set(USER, ConfigPath.of("x"), IntegerValue.of(1), null)
                .build();
        final ResolveOptions forcedOptions = ResolveOptions.builder()
                .mergePolicy(MergePolicy.of(strategy))
                .build();
        final ResolveOptions unforcedOptions = ResolveOptions.builder()
                .mergePolicy(MergePolicy.of(strategy))
                .forceDeferred(false)
                .build();

        final ConfigResolution forced = layered.resolve(forcedOptions);
        final ConfigResolution unforced = layered.resolve(unforcedOptions);

        assertAll(
                () -> assertThat(forced.diagnostics()).isEmpty(),
                () -> assertThat(forced.config().integer("x")).isEqualTo(9L),
                () -> assertThat(observedWinner.get()).isSameAs(layered.definitions().getFirst()),
                () -> assertThat(unforced.diagnostics()).isEmpty(),
                () -> assertThat(unforced.config().value(ConfigPath.of("x"))).isSameAs(merged),
                () -> assertThat(computations[0]).isEqualTo(1));
    }

    @Test
    @DisplayName("lookups force dependencies once and preserve first-definition entry order")
    void memoizesForwardLookupInFirstDefinitionOrder() {
        final ConfigPath urlPath = ConfigPath.of("url");
        final ConfigPath portPath = ConfigPath.of("port");
        final int[] urlComputations = {0};
        final int[] portComputations = {0};
        final DeferredValue url = DeferredValue.of(context -> {
            urlComputations[0]++;
            return context.lookup(portPath);
        });
        final DeferredValue port = DeferredValue.of(context -> {
            portComputations[0]++;
            return IntegerValue.of(8080);
        });
        final LayeredConfig layered = LayeredConfig.builder()
                .set(USER, urlPath, url, null)
                .set(USER, portPath, port, null)
                .build();

        final ConfigResolution unforced = layered.resolve(
                ResolveOptions.builder().forceDeferred(false).build());
        final ConfigResolution forced = layered.resolve();

        assertAll(
                () -> assertThat(unforced.config().value(urlPath)).isSameAs(url),
                () -> assertThat(unforced.config().value(portPath)).isSameAs(port),
                () -> assertThat(forced.config().integer("url")).isEqualTo(8080L),
                () -> assertThat(forced.config().integer("port")).isEqualTo(8080L),
                () -> assertThat(forced.config().entries()).extracting(ResolvedEntry::path)
                        .containsExactly(urlPath, portPath),
                () -> assertThat(urlComputations[0]).isEqualTo(1),
                () -> assertThat(portComputations[0]).isEqualTo(1));
    }

    @Test
    @DisplayName("a deferred result is forced in turn and contributes another depth frame")
    void forcesDeferredResults() {
        final int[] depths = {0, 0};
        final String[] descriptions = {null, null};
        final DeferredValue outer = DeferredValue.of(context -> {
            depths[0] = context.depth();
            descriptions[0] = context.toString();
            return DeferredValue.of(inner -> {
                depths[1] = inner.depth();
                descriptions[1] = inner.toString();
                return IntegerValue.of(3);
            });
        });

        final ConfigResolution resolution = LayeredConfig.builder()
                .set(USER, ConfigPath.of("x"), outer, null)
                .build()
                .resolve();

        assertAll(
                () -> assertThat(resolution.diagnostics()).isEmpty(),
                () -> assertThat(resolution.config().integer("x")).isEqualTo(3L),
                () -> assertThat(depths).containsExactly(1, 2),
                () -> assertThat(descriptions).containsExactly(
                        "ForceContext[path=x, depth=1]",
                        "ForceContext[path=x, depth=2]"));
    }

    @Test
    @DisplayName("a null computation result is rejected with the leaf path")
    void rejectsNullComputationResult() {
        final LayeredConfig layered = LayeredConfig.builder()
                .set(USER, ConfigPath.of("server", "port"), DeferredValue.of(context -> null), null)
                .build();

        assertThatNullPointerException()
                .isThrownBy(layered::resolve)
                .withMessage("deferred computation returned null at server.port");
    }

    @Test
    @DisplayName("a force context rejects a null lookup path")
    void rejectsNullLookupPath() {
        final LayeredConfig layered = LayeredConfig.builder()
                .set(USER, ConfigPath.of("x"), DeferredValue.of(context -> context.lookup(null)), null)
                .build();

        assertThatNullPointerException()
                .isThrownBy(layered::resolve)
                .withMessage("path");
    }

    @Test
    @DisplayName("a user runtime exception propagates unchanged and joins fork emissions")
    void propagatesUserException() {
        final IllegalStateException failure = new IllegalStateException("user computation stopped");
        final Diagnostics diagnostics = Diagnostics.create();
        final LayeredConfig layered = LayeredConfig.builder()
                .set(USER, ConfigPath.of("x"), DeferredValue.of(context -> {
                    context.diagnostics().error("user-computation");
                    throw failure;
                }), null)
                .build();

        try {
            assertThatThrownBy(() -> layered.resolve(ResolveOptions.defaults(), diagnostics, Cancellation.NONE))
                    .isSameAs(failure);
            assertThat(diagnostics.snapshot().all())
                    .extracting(diagnostic -> diagnostic.message().toPlainString())
                    .containsExactly("user-computation");
        } finally {
            diagnostics.finish();
        }
    }

    @Test
    @DisplayName("a caught deferred exception is rethrown once at the original leaf")
    void rethrowsCaughtDeferredExceptionWithoutRecomputation() {
        final IllegalArgumentException failure = new IllegalArgumentException("deferred computation stopped");
        final int[] computations = {0};
        final ConfigPath later = ConfigPath.of("later");
        final LayeredConfig layered = LayeredConfig.builder()
                .set(USER, ConfigPath.of("first"), DeferredValue.of(context -> {
                    try {
                        context.lookup(later);
                    } catch (final RuntimeException ignored) {
                        // The outer resolution must still rethrow the original failure for later.
                    }
                    return IntegerValue.of(-1);
                }), null)
                .set(USER, later, DeferredValue.of(context -> {
                    computations[0]++;
                    throw failure;
                }), null)
                .build();

        assertAll(
                () -> assertThatThrownBy(layered::resolve).isSameAs(failure),
                () -> assertThat(computations[0]).isEqualTo(1));
    }

    @Test
    @DisplayName("an unforced deferred lookup retains a caught failure without recomputation")
    void retainsLookupFailureWhenWinnerForcingIsDisabled() {
        final IllegalStateException failure = new IllegalStateException("deferred lookup stopped");
        final int[] computations = {0};
        final ConfigPath later = ConfigPath.of("later");
        final LayeredConfig layered = LayeredConfig.builder()
                .set(USER, later, DeferredValue.of(context -> {
                    computations[0]++;
                    throw failure;
                }), null)
                .set(USER, ConfigPath.of("first"), DeferredValue.of(context -> {
                    try {
                        context.lookup(later);
                    } catch (final RuntimeException ignored) {
                        // The completed leaf must retain the failure for its ordinary turn.
                    }
                    try {
                        context.lookup(later);
                    } catch (final RuntimeException ignored) {
                        // The retained failure must prevent a second computation.
                    }
                    return IntegerValue.of(-1);
                }), null)
                .set(USER, ConfigPath.of("first"), IntegerValue.of(-1), null)
                .build();
        final ResolveOptions options = ResolveOptions.builder()
                .forceDeferred(false)
                .mergePolicy(MergePolicy.of(MergeStrategy.unify()))
                .build();

        assertAll(
                () -> assertThatThrownBy(() -> layered.resolve(options)).isSameAs(failure),
                () -> assertThat(computations[0]).isEqualTo(1));
    }

    @Test
    @DisplayName("an unforced deferred lookup retains a caught cancellation")
    void retainsLookupCancellationWhenWinnerForcingIsDisabled() {
        final Diagnostics diagnostics = Diagnostics.create();
        final CancellationSource source = CancellationSource.create();
        final int[] computations = {0};
        final ConfigPath later = ConfigPath.of("later");
        final LayeredConfig layered = LayeredConfig.builder()
                .set(USER, later, DeferredValue.of(context -> {
                    computations[0]++;
                    source.cancel();
                    return context.lookup(ConfigPath.of("missing"));
                }), null)
                .set(USER, ConfigPath.of("first"), DeferredValue.of(context -> {
                    try {
                        context.lookup(later);
                    } catch (final RuntimeException ignored) {
                        // The completed leaf must retain the cancellation for ordinary resolution.
                    }
                    return IntegerValue.of(-1);
                }), null)
                .set(USER, ConfigPath.of("first"), IntegerValue.of(-1), null)
                .build();
        final ResolveOptions options = ResolveOptions.builder()
                .forceDeferred(false)
                .mergePolicy(MergePolicy.of(MergeStrategy.unify()))
                .build();

        try {
            final ConfigResolution resolution = layered.resolve(options, diagnostics, source.token());
            assertAll(
                    () -> assertThat(resolution.completion()).isEqualTo(ConfigResolution.Completion.CANCELLED),
                    () -> assertThat(resolution.config().integer("first")).isEqualTo(-1L),
                    () -> assertThat(resolution.config().value(later)).isNull(),
                    () -> assertThat(computations[0]).isEqualTo(1));
        } finally {
            source.close();
            diagnostics.finish();
        }
    }

    @Test
    @DisplayName("a caught cancellation leaves no merging leaf behind")
    void convertsCaughtDeferredCancellation() {
        final Diagnostics diagnostics = Diagnostics.create();
        final CancellationSource source = CancellationSource.create();
        final int[] computations = {0};
        final ConfigPath later = ConfigPath.of("later");
        final LayeredConfig layered = LayeredConfig.builder()
                .set(USER, ConfigPath.of("first"), DeferredValue.of(context -> {
                    try {
                        context.lookup(later);
                    } catch (final RuntimeException ignored) {
                        // The outer resolution observes the already-requested cancellation.
                    }
                    return IntegerValue.of(-1);
                }), null)
                .set(USER, later, DeferredValue.of(context -> {
                    computations[0]++;
                    source.cancel();
                    return context.lookup(ConfigPath.of("missing"));
                }), null)
                .append(USER, later, IntegerValue.of(2), null)
                .build();

        try {
            final ConfigResolution resolution = layered.resolve(ResolveOptions.defaults(), diagnostics, source.token());
            assertAll(
                    () -> assertThat(resolution.completion()).isEqualTo(ConfigResolution.Completion.CANCELLED),
                    () -> assertThat(resolution.config().integer("first")).isEqualTo(-1L),
                    () -> assertThat(computations[0]).isEqualTo(1));
        } finally {
            source.close();
            diagnostics.finish();
        }
    }

    @Test
    @DisplayName("a force context rejects every operation after its computation returns")
    void closesForceContextAfterReturn() {
        final AtomicReference<ForceContext> captured = new AtomicReference<>();
        LayeredConfig.builder()
                .set(USER, ConfigPath.of("x"), DeferredValue.of(context -> {
                    captured.set(context);
                    return IntegerValue.of(1);
                }), null)
                .build()
                .resolve();
        final ForceContext context = captured.get();

        assertAll(
                () -> assertThatThrownBy(context::path)
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("force context used after its computation returned"),
                () -> assertThatThrownBy(context::definition)
                        .isInstanceOf(IllegalStateException.class),
                () -> assertThatThrownBy(context::diagnostics)
                        .isInstanceOf(IllegalStateException.class),
                () -> assertThatThrownBy(() -> context.lookup(ConfigPath.of("x")))
                        .isInstanceOf(IllegalStateException.class),
                () -> assertThatThrownBy(context::depth)
                        .isInstanceOf(IllegalStateException.class),
                () -> assertThatThrownBy(context::toString)
                        .isInstanceOf(IllegalStateException.class));
    }

    @Test
    @DisplayName("lookup applies the configuration key normalizer")
    void normalizesLookupPaths() {
        final ConfigResolution resolution = LayeredConfig.builder(KeyNormalizer.asciiLowerCase())
                .set(USER, ConfigPath.of("result"), DeferredValue.of(
                        context -> context.lookup(ConfigPath.of("SERVER", "Port"))), null)
                .set(USER, ConfigPath.of("server", "port"), IntegerValue.of(8080), null)
                .build()
                .resolve();

        assertAll(
                () -> assertThat(resolution.diagnostics()).isEmpty(),
                () -> assertThat(resolution.config().integer("result")).isEqualTo(8080L));
    }

    @Test
    @DisplayName("one computation object in two definitions runs once for each definition")
    void memoizesByDefinitionIdentity() {
        final int[] computations = {0};
        final DeferredComputation shared = context -> {
            computations[0]++;
            return IntegerValue.of(4);
        };

        final ConfigResolution resolution = LayeredConfig.builder()
                .set(USER, ConfigPath.of("a"), DeferredValue.of(shared), null)
                .set(USER, ConfigPath.of("b"), DeferredValue.of(shared), null)
                .build()
                .resolve();

        assertAll(
                () -> assertThat(resolution.config().integer("a")).isEqualTo(4L),
                () -> assertThat(resolution.config().integer("b")).isEqualTo(4L),
                () -> assertThat(computations[0]).isEqualTo(2));
    }

    @Test
    @DisplayName("an over-nested forced result reports AN1026 and becomes poisoned")
    void rejectsOverNestedForcedResult() {
        final ListValue nested = ListValue.of(ListValue.of(ListValue.of(IntegerValue.of(1))));
        final ResolveOptions options = ResolveOptions.builder()
                .limits(ConfigLimits.defaults().withMaxValueNesting(2))
                .build();

        final ConfigResolution resolution = LayeredConfig.builder()
                .set(USER, ConfigPath.of("x"), DeferredValue.of(context -> nested), null)
                .build()
                .resolve(options);

        assertAll(
                () -> assertThat(resolution.diagnostics().codeIds()).containsExactly("AN1026"),
                () -> assertThat(resolution.config().value(ConfigPath.of("x")))
                        .isInstanceOf(UnknownValue.class)
                        .extracting(ConfigValue::typeName)
                        .isEqualTo("unknown"));
    }

    @Test
    @DisplayName("shape diagnostics describe deferred values without computing them")
    void diagnosticsNeverForceDeferredValues() {
        final int[] computations = {0};
        final ConfigResolution resolution = LayeredConfig.builder()
                .set(USER, ConfigPath.of("a"), DeferredValue.of(context -> {
                    computations[0]++;
                    return StringValue.of("computed");
                }), null)
                .set(USER, ConfigPath.of("a", "b"), IntegerValue.of(1), null)
                .build()
                .resolve();

        assertAll(
                () -> assertThat(resolution.diagnostics().codeIds()).containsExactly("AN1021"),
                () -> assertThat(resolution.diagnostics().get(0).notes())
                        .extracting(note -> note.message().toPlainString())
                        .contains("set to a deferred value here"),
                () -> assertThat(computations[0]).isZero());
    }
}
