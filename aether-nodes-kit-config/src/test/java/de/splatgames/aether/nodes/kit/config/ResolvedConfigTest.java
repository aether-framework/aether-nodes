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

import de.splatgames.aether.nodes.kit.config.internal.ResolvedConfigAccess;
import de.splatgames.aether.nodes.kit.config.value.BooleanValue;
import de.splatgames.aether.nodes.kit.config.value.FloatValue;
import de.splatgames.aether.nodes.kit.config.value.IntegerValue;
import de.splatgames.aether.nodes.kit.config.value.StringValue;
import de.splatgames.aether.nodes.kit.config.value.TableValue;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies normalized lookups, prefix indexes, typed accessors, and iterative table reconstruction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ResolvedConfigTest {

    /**
     * Shared layer.
     */
    @NotNull
    private static final Layer USER = Layer.of("user", 10);

    @Test
    @DisplayName("all exact and typed lookups normalize their spelled paths")
    void normalizesLookupsAndChecksValueTypes() {
        final ResolvedConfig result = LayeredConfig.builder(KeyNormalizer.asciiLowerCase())
                .set(USER, ConfigPath.of("Server", "Name"), StringValue.of("local"), null)
                .set(USER, ConfigPath.of("Server", "Port"), IntegerValue.of(8080), null)
                .set(USER, ConfigPath.of("Server", "Enabled"), BooleanValue.of(true), null)
                .set(USER, ConfigPath.of("Server", "Ratio"), FloatValue.of(0.5), null)
                .build()
                .resolve()
                .configOrThrow();

        assertAll(
                () -> assertThat(result.find(ConfigPath.of("SERVER", "PORT"))).isNotNull(),
                () -> assertThat(result.string("SERVER", "NAME")).isEqualTo("local"),
                () -> assertThat(result.integer("server", "port")).isEqualTo(8080L),
                () -> assertThat(result.bool("server", "enabled")).isTrue(),
                () -> assertThat(result.integer("server", "ratio")).isNull(),
                () -> assertThat(result.integer("missing")).isNull());
    }

    @Test
    @DisplayName("prefix lookup is segment-aware and restores first-definition order")
    void selectsEntriesUnderSegmentPrefix() {
        final ResolvedConfig result = LayeredConfig.builder()
                .set(USER, ConfigPath.of("a", "z"), IntegerValue.of(1), null)
                .set(USER, ConfigPath.of("a0", "x"), IntegerValue.of(2), null)
                .set(USER, ConfigPath.of("a", "b"), IntegerValue.of(3), null)
                .build()
                .resolve()
                .configOrThrow();

        assertThat(result.entriesUnder(ConfigPath.of("a"))).extracting(ResolvedEntry::path)
                .containsExactly(ConfigPath.of("a", "z"), ConfigPath.of("a", "b"));
    }

    @Test
    @DisplayName("table reconstruction keeps first appearance order and winner sites")
    void rebuildsTableWithMarkersAndWinnerSites() {
        final Span keySite = Span.of(0, 10, 11);
        final Span valueSite = Span.of(0, 12, 13);
        final TableValue source = TableValue.builder()
                .put("a", IntegerValue.of(2))
                .put("z", IntegerValue.of(3), keySite, valueSite)
                .put("empty", TableValue.builder().build())
                .build();
        final ResolvedConfig result = LayeredConfig.builder()
                .set(USER, ConfigPath.of("root", "z"), IntegerValue.of(1), null)
                .set(USER, ConfigPath.of("root"), source, null)
                .build()
                .resolve()
                .configOrThrow();
        final TableValue rebuilt = result.table(ConfigPath.of("root"));

        assertAll(
                () -> assertThat(rebuilt.entries()).extracting(TableValue.Entry::key)
                        .containsExactly("z", "a", "empty"),
                () -> assertThat(rebuilt.entries().getFirst().value()).isEqualTo(IntegerValue.of(3)),
                () -> assertThat(rebuilt.entries().getFirst().keySite()).isEqualTo(keySite),
                () -> assertThat(rebuilt.entries().getFirst().valueSite()).isEqualTo(valueSite),
                () -> assertThat(rebuilt.entries().getLast().value())
                        .isEqualTo(TableValue.builder().build()));
    }

    @Test
    @DisplayName("table order excludes cleared records before the first surviving leaf")
    void excludesClearsFromTableAppearanceOrder() {
        final ResolvedConfig result = LayeredConfig.builder()
                .clear(USER, ConfigPath.of("a", "y"), null)
                .set(USER, ConfigPath.of("a", "x"), IntegerValue.of(1), null)
                .set(USER, ConfigPath.of("a", "y"), IntegerValue.of(2), null)
                .build()
                .resolve()
                .configOrThrow();

        assertThat(result.table(ConfigPath.of("a")).entries()).extracting(TableValue.Entry::key)
                .containsExactly("x", "y");
    }

    @Test
    @DisplayName("table order starts at a leaf's first surviving candidate after a clear")
    void ordersChildrenByFirstSurvivingCandidate() {
        final ResolvedConfig result = LayeredConfig.builder()
                .set(USER, ConfigPath.of("a", "y"), IntegerValue.of(0), null)
                .set(USER, ConfigPath.of("a", "x"), IntegerValue.of(1), null)
                .clear(USER, ConfigPath.of("a", "y"), null)
                .set(USER, ConfigPath.of("a", "y"), IntegerValue.of(2), null)
                .build()
                .resolve()
                .configOrThrow();

        assertAll(
                () -> assertThat(result.entries()).extracting(ResolvedEntry::path)
                        .containsExactly(ConfigPath.of("a", "y"), ConfigPath.of("a", "x")),
                () -> assertThat(result.table(ConfigPath.of("a")).entries()).extracting(TableValue.Entry::key)
                        .containsExactly("x", "y"));
    }

    @Test
    @DisplayName("table returns null without descendants or a surviving marker")
    void returnsNullForScalarPrefix() {
        final ResolvedConfig result = LayeredConfig.builder()
                .set(USER, ConfigPath.of("a"), IntegerValue.of(1), null)
                .build()
                .resolve()
                .configOrThrow();

        assertAll(
                () -> assertThat(result.table(ConfigPath.of("a"))).isNull(),
                () -> assertThat(result.table(ConfigPath.of("missing"))).isNull());
    }

    @Test
    @DisplayName("the internal bridge exposes surviving table markers")
    void exposesSurvivingMarkersThroughInternalBridge() {
        final Definition marker = Definition.builder(
                ConfigPath.of("plugin"), TableValue.builder().build())
                .layer(USER)
                .build();
        final ResolvedConfig result = LayeredConfig.builder()
                .define(marker)
                .build()
                .resolve()
                .configOrThrow();

        assertThat(ResolvedConfigAccess.markers(result)).hasSize(1);
        assertThat(ResolvedConfigAccess.markers(result).getFirst().path()).isEqualTo(ConfigPath.of("plugin"));
    }

    @Test
    @DisplayName("retention keeps selected state and recomputes child order from retained appearances")
    void retainsPathsWithTheirResolutionStateAndAppearanceOrder() {
        final KeyNormalizer normalizer = KeyNormalizer.asciiLowerCase();
        final ResolvedConfig result = LayeredConfig.builder(normalizer)
                .set(USER, ConfigPath.of("root", "A", "early"), IntegerValue.of(1), null)
                .set(USER, ConfigPath.of("root", "B", "kept"), IntegerValue.of(2), null)
                .set(USER, ConfigPath.of("root", "A", "late"), IntegerValue.of(3), null)
                .set(USER, ConfigPath.of("empty"), TableValue.builder().build(), null)
                .set(USER, ConfigPath.of("removed"), IntegerValue.of(4), null)
                .clear(USER, ConfigPath.of("removed"), null)
                .build()
                .resolve()
                .configOrThrow();
        final ResolvedConfig retained = ResolvedConfigAccess.retain(
                result, path -> !path.equals(ConfigPath.of("root", "a", "early")));
        final ResolvedConfig identical = ResolvedConfigAccess.retain(result, path -> true);

        assertAll(
                () -> assertThat(retained.entries()).extracting(ResolvedEntry::path).containsExactly(
                        ConfigPath.of("root", "b", "kept"), ConfigPath.of("root", "a", "late")),
                () -> assertThat(retained.table(ConfigPath.of("root")).entries())
                        .extracting(TableValue.Entry::key).containsExactly("b", "a"),
                () -> assertThat(ResolvedConfigAccess.markers(retained)).extracting(Definition::path)
                        .containsExactly(ConfigPath.of("empty")),
                () -> assertThat(retained.clearedBy(ConfigPath.of("removed"))).isNotNull(),
                () -> assertThat(retained.normalizer()).isSameAs(normalizer),
                () -> assertThat(identical).isEqualTo(result));
    }

    @Test
    @Tag("deep-nesting")
    @DisplayName("table rebuild handles a path depth of 1024 on a 256 KiB stack")
    void rebuildsDeepTableOnSmallStack() throws InterruptedException {
        final List<String> segments = new ArrayList<>();
        for (int index = 0; index < 1_024; index++) {
            segments.add("s" + index);
        }
        final ConfigPath path = ConfigPath.of(segments);
        final ResolveOptions options = ResolveOptions.builder()
                .limits(ConfigLimits.defaults().withMaxPathDepth(1_024))
                .build();
        final ResolvedConfig result = LayeredConfig.builder()
                .set(USER, path, IntegerValue.of(1), null)
                .build()
                .resolve(options)
                .configOrThrow();
        final AtomicReference<TableValue> table = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                table.set(result.table(ConfigPath.of("s0")));
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        }, "config-deep-table", 256 * 1024);
        thread.setDaemon(true);
        thread.start();
        thread.join(60_000L);

        assertAll(
                () -> assertThat(thread.isAlive()).as("table reconstruction completed").isFalse(),
                () -> assertThat(failure.get()).isNull(),
                () -> assertThat(table.get()).isNotNull());
    }

    @Test
    @DisplayName("empty and equal results expose stable size text and structural hashing")
    void comparesResultsStructurally() {
        final LayeredConfig layered = LayeredConfig.builder()
                .set(USER, ConfigPath.of("a"), IntegerValue.of(1), null)
                .build();
        final ResolvedConfig first = layered.resolve().configOrThrow();
        final ResolvedConfig equal = layered.resolve().configOrThrow();

        assertAll(
                () -> assertThat(ResolvedConfig.empty()).isSameAs(ResolvedConfig.empty()),
                () -> assertThat(ResolvedConfig.empty().size()).isZero(),
                () -> assertThat(ResolvedConfig.empty().toString()).isEqualTo("ResolvedConfig[0 entries]"),
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(first.toString()).isEqualTo("ResolvedConfig[1 entry]"));
    }
}
