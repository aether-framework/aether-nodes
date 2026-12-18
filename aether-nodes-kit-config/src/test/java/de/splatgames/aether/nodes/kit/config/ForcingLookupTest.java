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

import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kit.config.merge.MergeOutcome;
import de.splatgames.aether.nodes.kit.config.merge.MergePolicy;
import de.splatgames.aether.nodes.kit.config.merge.MergeStrategy;
import de.splatgames.aether.nodes.kit.config.value.ConfigValue;
import de.splatgames.aether.nodes.kit.config.value.DeferredValue;
import de.splatgames.aether.nodes.kit.config.value.IntegerValue;
import de.splatgames.aether.nodes.kit.config.value.StringValue;
import de.splatgames.aether.nodes.kit.config.value.TableValue;
import de.splatgames.aether.nodes.kit.config.value.UnknownValue;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertTimeout;

/**
 * Verifies normalized leaf lookup, rebuilt tables, table memoization, and lookup cancellation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ForcingLookupTest {

    /**
     * Shared layer for lookup definitions.
     */
    private static final Layer USER = Layer.of("user", 10);

    @Test
    @DisplayName("absent cleared and over-depth lookups return null while a conflicting leaf is poisoned")
    void handlesAbsentAndUnavailablePaths() {
        final AtomicReference<ConfigValue> absent = new AtomicReference<>();
        final AtomicReference<ConfigValue> cleared = new AtomicReference<>();
        final AtomicReference<ConfigValue> overDepth = new AtomicReference<>();
        final AtomicReference<ConfigValue> conflict = new AtomicReference<>();
        final ResolveOptions options = ResolveOptions.builder()
                .limits(ConfigLimits.defaults().withMaxPathDepth(2))
                .build();
        final ConfigResolution resolution = LayeredConfig.builder()
                .set(USER, ConfigPath.of("result"), DeferredValue.of(context -> {
                    absent.set(context.lookup(ConfigPath.of("missing")));
                    cleared.set(context.lookup(ConfigPath.of("cleared")));
                    overDepth.set(context.lookup(ConfigPath.of("one", "two", "three")));
                    conflict.set(context.lookup(ConfigPath.of("shape")));
                    return IntegerValue.of(0);
                }), null)
                .set(USER, ConfigPath.of("cleared"), IntegerValue.of(1), null)
                .clear(USER, ConfigPath.of("cleared"), null)
                .set(USER, ConfigPath.of("shape"), IntegerValue.of(1), null)
                .set(USER, ConfigPath.of("shape", "child"), IntegerValue.of(2), null)
                .build()
                .resolve(options);

        assertAll(
                () -> assertThat(resolution.diagnostics().codeIds()).containsExactly("AN1021"),
                () -> assertThat(absent.get()).isNull(),
                () -> assertThat(cleared.get()).isNull(),
                () -> assertThat(overDepth.get()).isNull(),
                () -> assertThat(conflict.get()).isInstanceOf(UnknownValue.class),
                () -> assertThat(((UnknownValue) conflict.get()).isPoisoned()).isTrue());
    }

    @Test
    @DisplayName("an absent strategy outcome is omitted from leaf and table lookups")
    void omitsAbsentStrategyOutcomesFromLookups() {
        final ConfigPath absent = ConfigPath.of("server", "a");
        final AtomicReference<ConfigValue> leaf = new AtomicReference<>();
        final AtomicReference<ConfigValue> table = new AtomicReference<>();
        final MergeStrategy strategy = context -> context.path().equals(absent)
                ? MergeOutcome.absent()
                : MergeStrategy.lastWins().merge(context);
        final ConfigResolution resolution = LayeredConfig.builder()
                .set(USER, ConfigPath.of("leafResult"), DeferredValue.of(context -> {
                    leaf.set(context.lookup(absent));
                    return IntegerValue.of(1);
                }), null)
                .set(USER, ConfigPath.of("tableResult"), DeferredValue.of(context -> {
                    table.set(context.lookup(ConfigPath.of("server")));
                    return IntegerValue.of(2);
                }), null)
                .set(USER, absent, IntegerValue.of(3), null)
                .build()
                .resolve(ResolveOptions.builder().mergePolicy(MergePolicy.of(strategy)).build());

        assertAll(
                () -> assertThat(resolution.diagnostics()).isEmpty(),
                () -> assertThat(leaf.get()).isNull(),
                () -> assertThat(table.get()).isNull(),
                () -> assertThat(resolution.config().integer("leafResult")).isEqualTo(1L),
                () -> assertThat(resolution.config().integer("tableResult")).isEqualTo(2L),
                () -> assertThat(resolution.config().value(absent)).isNull(),
                () -> assertThat(resolution.config().table(ConfigPath.of("server"))).isNull());
    }

    @Test
    @DisplayName("a rebuilt table does not normalize normalized child paths again")
    void preservesChildrenWithANonIdempotentKeyNormalizer() {
        final KeyNormalizer normalizer = segment -> segment.length() > 1 && segment.startsWith("-")
                ? segment.substring(1)
                : segment;
        final ConfigPath server = ConfigPath.of("server");
        final ConfigResolution resolution = LayeredConfig.builder(normalizer)
                .set(USER, ConfigPath.of("result"), DeferredValue.of(context -> context.lookup(server)), null)
                .set(USER, ConfigPath.of("server", "--x"), IntegerValue.of(1), null)
                .set(USER, ConfigPath.of("server", "y"), IntegerValue.of(2), null)
                .build()
                .resolve();
        final TableValue direct = resolution.config().table(server);

        assertAll(
                () -> assertThat(resolution.diagnostics()).isEmpty(),
                () -> assertThat(resolution.config().value(ConfigPath.of("result"))).isEqualTo(direct),
                () -> assertThat(direct.entries()).extracting(TableValue.Entry::key).containsExactly("-x", "y"),
                () -> assertThat(direct.entries()).extracting(TableValue.Entry::value)
                        .containsExactly(IntegerValue.of(1), IntegerValue.of(2)));
    }

    @Test
    @DisplayName("table lookup preserves empty markers and first surviving child order")
    void rebuildsTablesFromSurvivingLeavesAndMarkers() {
        final ConfigPath empty = ConfigPath.of("empty");
        final ConfigPath server = ConfigPath.of("server");
        final ConfigResolution resolution = LayeredConfig.builder()
                .set(USER, ConfigPath.of("emptyResult"), DeferredValue.of(
                        context -> Objects.requireNonNull(context.lookup(empty))), null)
                .set(USER, ConfigPath.of("serverResult"), DeferredValue.of(
                        context -> Objects.requireNonNull(context.lookup(server))), null)
                .set(USER, empty, new TableValue(List.of()), null)
                .set(USER, ConfigPath.of("server", "b"), IntegerValue.of(2), null)
                .set(USER, ConfigPath.of("server", "cleared"), IntegerValue.of(9), null)
                .clear(USER, ConfigPath.of("server", "cleared"), null)
                .set(USER, ConfigPath.of("server", "a"), IntegerValue.of(1), null)
                .build()
                .resolve();
        final TableValue emptyTable = (TableValue) resolution.config().value(ConfigPath.of("emptyResult"));
        final TableValue serverTable = (TableValue) resolution.config().value(ConfigPath.of("serverResult"));

        assertAll(
                () -> assertThat(resolution.diagnostics()).isEmpty(),
                () -> assertThat(emptyTable.entries()).isEmpty(),
                () -> assertThat(serverTable.entries()).extracting(TableValue.Entry::key)
                        .containsExactly("b", "a"),
                () -> assertThat(serverTable.entries()).extracting(TableValue.Entry::value)
                        .containsExactly(IntegerValue.of(2), IntegerValue.of(1)));
    }

    @Test
    @DisplayName("a rebuilt table is memoized and forces each deferred child once")
    void memoizesRebuiltTables() {
        final ConfigPath server = ConfigPath.of("server");
        final int[] childComputations = {0};
        final AtomicReference<ConfigValue> first = new AtomicReference<>();
        final AtomicReference<ConfigValue> second = new AtomicReference<>();
        final ConfigResolution resolution = LayeredConfig.builder()
                .set(USER, ConfigPath.of("result"), DeferredValue.of(context -> {
                    first.set(context.lookup(server));
                    second.set(context.lookup(server));
                    return Objects.requireNonNull(first.get());
                }), null)
                .set(USER, ConfigPath.of("server", "host"), DeferredValue.of(context -> {
                    childComputations[0]++;
                    return StringValue.of("localhost");
                }), null)
                .set(USER, ConfigPath.of("server", "port"), IntegerValue.of(8080), null)
                .build()
                .resolve();

        assertAll(
                () -> assertThat(resolution.diagnostics()).isEmpty(),
                () -> assertThat(first.get()).isSameAs(second.get()),
                () -> assertThat(first.get()).isEqualTo(new TableValue(List.of(
                        entry("host", StringValue.of("localhost")),
                        entry("port", IntegerValue.of(8080))))),
                () -> assertThat(childComputations[0]).isEqualTo(1));
    }

    @Test
    @DisplayName("distinct table lookups collect only their selected subtrees")
    void tableLookupsScaleWithSelectedSubtrees() {
        final LayeredConfig.Builder builder = LayeredConfig.builder();
        for (int index = 0; index < 8_000; index++) {
            final ConfigPath table = ConfigPath.of("table" + index);
            builder.set(USER, ConfigPath.of("value" + index), DeferredValue.of(
                    context -> Objects.requireNonNull(context.lookup(table))), null);
            builder.set(USER, table.child("child"), IntegerValue.of(index), null);
        }
        final LayeredConfig layered = builder.build();

        assertTimeout(Duration.ofSeconds(System.getenv("CI") == null ? 3 : 60), () -> {
            final ConfigResolution resolution = layered.resolve();
            assertAll(
                    () -> assertThat(resolution.diagnostics()).isEmpty(),
                    () -> assertThat(resolution.config().size()).isEqualTo(16_000));
        });
    }

    @Test
    @DisplayName("remembered absent lookups do not make later leaf completion quadratic")
    void absentLookupInvalidationScalesWithPathDepth() {
        final LayeredConfig.Builder builder = LayeredConfig.builder();
        for (int index = 0; index < 16_000; index++) {
            final ConfigPath absent = ConfigPath.of("missing" + index);
            builder.set(USER, ConfigPath.of("value" + index), DeferredValue.of(context -> {
                context.lookup(absent);
                return IntegerValue.of(0);
            }), null);
        }
        final LayeredConfig layered = builder.build();

        assertTimeout(Duration.ofSeconds(System.getenv("CI") == null ? 1 : 60), () -> {
            final ConfigResolution resolution = layered.resolve();
            assertAll(
                    () -> assertThat(resolution.diagnostics()).isEmpty(),
                    () -> assertThat(resolution.config().size()).isEqualTo(16_000));
        });
    }

    @Test
    @DisplayName("lookups do not descend into a table returned by a deferred leaf")
    void doesNotDescendIntoComputedTables() {
        final TableValue computed = new TableValue(List.of(entry("x", IntegerValue.of(1))));
        final AtomicReference<ConfigValue> nested = new AtomicReference<>();
        final ConfigResolution resolution = LayeredConfig.builder()
                .set(USER, ConfigPath.of("a"), DeferredValue.of(context -> computed), null)
                .set(USER, ConfigPath.of("result"), DeferredValue.of(context -> {
                    nested.set(context.lookup(ConfigPath.of("a", "x")));
                    return UnknownValue.of("nested computed-table lookup is absent");
                }), null)
                .build()
                .resolve();

        assertAll(
                () -> assertThat(resolution.config().value(ConfigPath.of("a"))).isSameAs(computed),
                () -> assertThat(nested.get()).isNull(),
                () -> assertThat(resolution.config().value(ConfigPath.of("result")))
                        .isEqualTo(UnknownValue.of("nested computed-table lookup is absent")));
    }

    @Test
    @DisplayName("lookup polls cancellation and returns only leaves completed beforehand")
    void lookupPollsCancellation() {
        final Diagnostics diagnostics = Diagnostics.create();
        final CancellationSource source = CancellationSource.create();
        try {
            final LayeredConfig layered = LayeredConfig.builder()
                    .set(USER, ConfigPath.of("before"), IntegerValue.of(1), null)
                    .set(USER, ConfigPath.of("cancel"), DeferredValue.of(context -> {
                        source.cancel();
                        return context.lookup(ConfigPath.of("before"));
                    }), null)
                    .set(USER, ConfigPath.of("after"), IntegerValue.of(2), null)
                    .build();

            final ConfigResolution resolution = layered.resolve(
                    ResolveOptions.defaults(), diagnostics, source.token());

            assertAll(
                    () -> assertThat(resolution.completion()).isEqualTo(ConfigResolution.Completion.CANCELLED),
                    () -> assertThat(resolution.config().entries()).extracting(ResolvedEntry::path)
                            .containsExactly(ConfigPath.of("before")),
                    () -> assertThat(resolution.config().integer("before")).isEqualTo(1L),
                    () -> assertThat(resolution.config().value(ConfigPath.of("cancel"))).isNull(),
                    () -> assertThat(resolution.config().value(ConfigPath.of("after"))).isNull());
        } finally {
            source.close();
            diagnostics.finish();
        }
    }

    /**
     * Creates a table entry without source sites.
     *
     * @param key the entry key
     * @param value the entry value
     * @return a new entry
     */
    private static TableValue.@NotNull Entry entry(@NotNull final String key,
            @NotNull final ConfigValue value
    ) {
        return new TableValue.Entry(key, value, null, null);
    }
}
