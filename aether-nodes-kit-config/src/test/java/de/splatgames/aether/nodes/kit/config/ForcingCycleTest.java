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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.kit.config.merge.MergePolicy;
import de.splatgames.aether.nodes.kit.config.merge.MergeStrategy;
import de.splatgames.aether.nodes.kit.config.value.ConfigValue;
import de.splatgames.aether.nodes.kit.config.value.DeferredValue;
import de.splatgames.aether.nodes.kit.config.value.IntegerValue;
import de.splatgames.aether.nodes.kit.config.value.TableValue;
import de.splatgames.aether.nodes.kit.config.value.UnknownValue;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies direct, lookup, table, and merge re-entry cycles and their bounded diagnostics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ForcingCycleTest {

    /**
     * Shared layer for cycle definitions.
     */
    private static final Layer USER = Layer.of("user", 10);

    @Test
    @DisplayName("a two-leaf cycle reports one ordered chain and shares its poison proof")
    void reportsTwoLeafCycleOnce() {
        final ConfigPath a = ConfigPath.of("a");
        final ConfigPath b = ConfigPath.of("b");
        final Span aSite = Span.of(0, 2, 3);
        final Span bSite = Span.of(0, 6, 7);
        final int[] computations = {0, 0};
        final ConfigResolution resolution = LayeredConfig.builder()
                .set(USER, a, DeferredValue.of(context -> {
                    computations[0]++;
                    return Objects.requireNonNull(context.lookup(b));
                }), aSite)
                .set(USER, b, DeferredValue.of(context -> {
                    computations[1]++;
                    return Objects.requireNonNull(context.lookup(a));
                }), bSite)
                .build()
                .resolve();
        final Diagnostic diagnostic = resolution.diagnostics().get(0);
        final UnknownValue aValue = unknown(resolution, a);
        final UnknownValue bValue = unknown(resolution, b);

        assertAll(
                () -> assertThat(resolution.diagnostics().codeIds()).containsExactly("AN1023"),
                () -> assertThat(diagnostic.message().toPlainString()).isEqualTo("cycle while evaluating `a`"),
                () -> assertThat(diagnostic.anchorSpan()).isEqualTo(aSite),
                () -> assertThat(diagnostic.labels().getFirst().message().toPlainString())
                        .isEqualTo("evaluation of this value depends on itself"),
                () -> assertThat(diagnostic.notes()).extracting(note -> note.message().toPlainString())
                        .containsExactly("`a` uses `b`", "`b` uses `a`"),
                () -> assertThat(aValue.isPoisoned()).isTrue(),
                () -> assertThat(bValue.isPoisoned()).isTrue(),
                () -> assertThat(aValue.poison()).isSameAs(bValue.poison()),
                () -> assertThat(computations).containsExactly(1, 1));
    }

    @Test
    @DisplayName("a self lookup reports one self edge")
    void reportsSelfCycle() {
        final ConfigPath a = ConfigPath.of("a");
        final ConfigResolution resolution = LayeredConfig.builder()
                .set(USER, a, DeferredValue.of(
                        context -> Objects.requireNonNull(context.lookup(a))), null)
                .build()
                .resolve();

        assertAll(
                () -> assertThat(resolution.diagnostics().codeIds()).containsExactly("AN1023"),
                () -> assertThat(resolution.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("cycle while evaluating `a`"),
                () -> assertThat(resolution.diagnostics().get(0).notes())
                        .extracting(note -> note.message().toPlainString())
                        .containsExactly(
                                "evaluation of this value depends on itself",
                                "`a` uses `a`"),
                () -> assertThat(unknown(resolution, a).isPoisoned()).isTrue());
    }

    @Test
    @DisplayName("looking up a table containing the calling leaf reports a cycle while siblings resolve")
    void reportsCycleThroughTable() {
        final ConfigPath server = ConfigPath.of("server");
        final ConfigPath url = ConfigPath.of("server", "url");
        final ConfigResolution resolution = LayeredConfig.builder()
                .set(USER, url, DeferredValue.of(
                        context -> Objects.requireNonNull(context.lookup(server))), null)
                .set(USER, ConfigPath.of("server", "host"), IntegerValue.of(7), null)
                .build()
                .resolve();

        assertAll(
                () -> assertThat(resolution.diagnostics().codeIds()).containsExactly("AN1023"),
                () -> assertThat(resolution.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("cycle while evaluating `server.url`"),
                () -> assertThat(resolution.diagnostics().get(0).notes())
                        .extracting(note -> note.message().toPlainString())
                        .containsExactly(
                                "evaluation of this value depends on itself",
                                "`server.url` uses `server.url`"),
                () -> assertThat(unknown(resolution, url).isPoisoned()).isTrue(),
                () -> assertThat(resolution.config().integer("server", "host")).isEqualTo(7L));
    }

    @Test
    @DisplayName("lookup re-entry while unify is running poisons only the recursive candidate")
    void reportsCycleEnteredThroughMerge() {
        final ConfigPath a = ConfigPath.of("a");
        final int[] computations = {0};
        final ResolveOptions options = ResolveOptions.builder()
                .mergePolicy(MergePolicy.of(MergeStrategy.unify()))
                .build();
        final ConfigResolution resolution = LayeredConfig.builder()
                .set(USER, a, DeferredValue.of(context -> {
                    computations[0]++;
                    return Objects.requireNonNull(context.lookup(a));
                }), null)
                .set(USER, a, IntegerValue.of(1), null)
                .build()
                .resolve(options);

        assertAll(
                () -> assertThat(resolution.diagnostics().codeIds()).containsExactly("AN1023"),
                () -> assertThat(resolution.config().integer("a")).isEqualTo(1L),
                () -> assertThat(resolution.config().find(a).provenance().kind())
                        .isEqualTo(ConfigProvenance.Kind.UNIFIED),
                () -> assertThat(computations[0]).isEqualTo(1));
    }

    @Test
    @DisplayName("a table cached during a merge cycle is rebuilt after the leaf completes")
    void rebuildsTransientCycleTableAfterLeafCompletes() {
        final ConfigPath group = ConfigPath.of("group");
        final ConfigPath valuePath = ConfigPath.of("group", "value");
        final ConfigPath observer = ConfigPath.of("observer");
        final TableValue[] duringMerge = {null};
        final ResolveOptions options = ResolveOptions.builder()
                .mergePolicy(MergePolicy.of(MergeStrategy.unify()))
                .build();
        final ConfigResolution resolution = LayeredConfig.builder()
                .set(USER, valuePath, DeferredValue.of(context -> {
                    duringMerge[0] = (TableValue) Objects.requireNonNull(context.lookup(group));
                    return IntegerValue.of(9);
                }), null)
                .set(USER, valuePath, IntegerValue.of(1), null)
                .set(USER, observer, DeferredValue.of(
                        context -> Objects.requireNonNull(context.lookup(group))), null)
                .build()
                .resolve(options);
        final TableValue first = Objects.requireNonNull(duringMerge[0]);
        final TableValue rebuilt = (TableValue) resolution.config().value(observer);

        assertAll(
                () -> assertThat(resolution.diagnostics().codeIds()).containsExactly("AN1023"),
                () -> assertThat(first.entries().getFirst().value()).isInstanceOf(UnknownValue.class),
                () -> assertThat(rebuilt.entries()).extracting(TableValue.Entry::key).containsExactly("value"),
                () -> assertThat(rebuilt.entries().getFirst().value()).isEqualTo(IntegerValue.of(1)),
                () -> assertThat(resolution.config().integer("group", "value")).isEqualTo(1L));
    }

    @Test
    @DisplayName("a later visitor reuses an earlier cycle poison without another diagnostic")
    void reusesCyclePoisonForLaterVisitor() {
        final ConfigPath a = ConfigPath.of("a");
        final ConfigPath b = ConfigPath.of("b");
        final ConfigPath c = ConfigPath.of("c");
        final int[] computations = {0, 0, 0};
        final ConfigResolution resolution = LayeredConfig.builder()
                .set(USER, a, DeferredValue.of(context -> {
                    computations[0]++;
                    return Objects.requireNonNull(context.lookup(b));
                }), null)
                .set(USER, b, DeferredValue.of(context -> {
                    computations[1]++;
                    return Objects.requireNonNull(context.lookup(a));
                }), null)
                .set(USER, c, DeferredValue.of(context -> {
                    computations[2]++;
                    return Objects.requireNonNull(context.lookup(b));
                }), null)
                .build()
                .resolve();

        assertAll(
                () -> assertThat(resolution.diagnostics().codeIds()).containsExactly("AN1023"),
                () -> assertThat(unknown(resolution, a).poison()).isSameAs(unknown(resolution, b).poison()),
                () -> assertThat(unknown(resolution, b).poison()).isSameAs(unknown(resolution, c).poison()),
                () -> assertThat(computations).containsExactly(1, 1, 1));
    }

    @Test
    @DisplayName("cycle diagnostics list at most sixteen steps and state the omitted count")
    void boundsCycleChain() {
        final LayeredConfig.Builder builder = LayeredConfig.builder();
        for (int index = 0; index < 20; index++) {
            final ConfigPath path = ConfigPath.of("k" + index);
            final ConfigPath next = ConfigPath.of("k" + ((index + 1) % 20));
            builder.set(USER, path, DeferredValue.of(
                    context -> Objects.requireNonNull(context.lookup(next))), null);
        }

        final ConfigResolution resolution = builder.build().resolve();
        final Diagnostic diagnostic = resolution.diagnostics().get(0);

        assertAll(
                () -> assertThat(resolution.diagnostics().codeIds()).containsExactly("AN1023"),
                () -> assertThat(diagnostic.notes()).hasSize(18),
                () -> assertThat(diagnostic.notes().get(1).message().toPlainString())
                        .isEqualTo("`k0` uses `k1`"),
                () -> assertThat(diagnostic.notes().get(16).message().toPlainString())
                        .isEqualTo("`k15` uses `k16`"),
                () -> assertThat(diagnostic.notes().getLast().message().toPlainString())
                        .isEqualTo("4 further steps of the cycle are not listed"));
    }

    /**
     * Returns the expected poisoned value at a path.
     *
     * @param resolution the completed resolution
     * @param path the expected poisoned leaf
     * @return the unknown value
     */
    @NotNull
    private static UnknownValue unknown(@NotNull final ConfigResolution resolution,
            @NotNull final ConfigPath path
    ) {
        final ConfigValue value = resolution.config().value(path);
        assertThat(value).isInstanceOf(UnknownValue.class);
        return (UnknownValue) value;
    }
}
