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

import de.splatgames.aether.nodes.kit.config.value.ConfigValue;
import de.splatgames.aether.nodes.kit.config.value.IntegerValue;
import de.splatgames.aether.nodes.kit.config.value.ListValue;
import de.splatgames.aether.nodes.kit.config.value.TableValue;
import de.splatgames.aether.nodes.kit.config.value.UnknownValue;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies iterative table flattening, metadata inheritance, and nesting limits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FlatteningTest {

    /**
     * Shared layer for flattening scenarios.
     */
    @NotNull
    private static final Layer USER = Layer.of("user", 10);

    @Test
    @DisplayName("table entries become sequenced leaves with inherited and entry-specific metadata")
    void flattensTablesAndCarriesMetadata() {
        final Span parentSite = Span.of(0, 0, 20);
        final Span parentKey = Span.of(0, 0, 4);
        final Span parentValue = Span.of(0, 5, 20);
        final Span childKey = Span.of(0, 6, 10);
        final Span childValue = Span.of(0, 11, 12);
        final TableValue table = TableValue.builder()
                .put("first", IntegerValue.of(1))
                .put("second", IntegerValue.of(2), childKey, childValue)
                .build();
        final Definition definition = Definition.builder(ConfigPath.of("Root"), table)
                .layer(USER)
                .priority(Priority.of(7))
                .site(parentSite)
                .keySite(parentKey)
                .valueSite(parentValue)
                .description("file value")
                .build();
        final LayeredConfig layered = LayeredConfig.builder(KeyNormalizer.asciiLowerCase())
                .define(definition)
                .build();

        final ResolvedConfig result = layered.resolve().configOrThrow();
        final Definition first = result.find(ConfigPath.of("root", "first")).provenance().winner();
        final Definition second = result.find(ConfigPath.of("root", "second")).provenance().winner();

        assertAll(
                () -> assertThat(result.entries()).extracting(ResolvedEntry::path).containsExactly(
                        ConfigPath.of("root", "first"), ConfigPath.of("root", "second")),
                () -> assertThat(first.spelledPath()).isEqualTo(ConfigPath.of("Root", "first")),
                () -> assertThat(first.sequence()).isZero(),
                () -> assertThat(first.layer()).isEqualTo(USER),
                () -> assertThat(first.priority()).isEqualTo(Priority.of(7)),
                () -> assertThat(first.site()).isEqualTo(parentSite),
                () -> assertThat(first.keySite()).isEqualTo(parentKey),
                () -> assertThat(first.valueSite()).isEqualTo(parentValue),
                () -> assertThat(first.description()).isEqualTo("file value"),
                () -> assertThat(second.keySite()).isEqualTo(childKey),
                () -> assertThat(second.valueSite()).isEqualTo(childValue));
    }

    @Test
    @DisplayName("normalization collisions inside one table retain entry order as the tie breaker")
    void resolvesDuplicateNormalizedTableKeys() {
        final TableValue table = TableValue.builder()
                .put("Port", IntegerValue.of(1))
                .put("port", IntegerValue.of(2))
                .build();
        final ConfigResolution resolution = LayeredConfig.builder(KeyNormalizer.asciiLowerCase())
                .set(USER, ConfigPath.of("server"), table, null)
                .build()
                .resolve();

        assertAll(
                () -> assertThat(resolution.configOrThrow().integer("server", "port")).isEqualTo(2L),
                () -> assertThat(resolution.diagnostics()).isEmpty(),
                () -> assertThat(resolution.config().find(ConfigPath.of("server", "port"))
                        .provenance().overridden()).hasSize(1));
    }

    @Test
    @DisplayName("an empty set table survives as a marker without becoming a leaf")
    void preservesEmptyTableMarker() {
        final ResolvedConfig result = LayeredConfig.builder()
                .set(USER, ConfigPath.of("a"), TableValue.builder().build(), null)
                .build()
                .resolve()
                .configOrThrow();

        assertAll(
                () -> assertThat(result.find(ConfigPath.of("a"))).isNull(),
                () -> assertThat(result.table(ConfigPath.of("a"))).isEqualTo(TableValue.builder().build()));
    }

    @Test
    @DisplayName("appending a table reports the literal incompatible-value reason and skips it")
    void rejectsAppendedTable() {
        final ConfigResolution resolution = LayeredConfig.builder()
                .append(USER, ConfigPath.of("a"), TableValue.builder().put("b", IntegerValue.of(1)).build(), null)
                .build()
                .resolve();

        assertAll(
                () -> assertThat(resolution.config().size()).isZero(),
                () -> assertThat(resolution.diagnostics().codeIds()).containsExactly("AN1022"),
                () -> assertThat(resolution.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("cannot append to `a`: the appended value is a table"));
    }

    @Test
    @DisplayName("path depth accepts the boundary and reports one error beyond it")
    void enforcesPathDepth() {
        final ConfigLimits limits = ConfigLimits.defaults().withMaxPathDepth(2);
        final LayeredConfig layered = LayeredConfig.builder()
                .set(USER, ConfigPath.of("a", "b"), IntegerValue.of(1), null)
                .set(USER, ConfigPath.of("a", "b", "c"), IntegerValue.of(2), null)
                .set(USER, ConfigPath.of("x"), TableValue.builder()
                        .put("y", TableValue.builder()
                                .put("z", IntegerValue.of(3))
                                .put("w", IntegerValue.of(4))
                                .build())
                        .build(), null)
                .build();
        final ConfigResolution resolution = layered.resolve(ResolveOptions.builder().limits(limits).build());

        assertAll(
                () -> assertThat(resolution.config().integer("a", "b")).isEqualTo(1L),
                () -> assertThat(resolution.config().value(ConfigPath.of("a", "b", "c"))).isNull(),
                () -> assertThat(resolution.diagnostics()).hasSize(2)
                        .allMatch(diagnostic -> diagnostic.code().id().equals("AN1026")),
                () -> assertThat(resolution.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("`a.b.c` is nested deeper than 2 levels"));
    }

    @Test
    @DisplayName("value nesting accepts the configured boundary")
    void acceptsValueNestingAtLimit() {
        final ConfigValue value = ListValue.of(ListValue.of(IntegerValue.of(1)));
        final ConfigLimits limits = ConfigLimits.defaults().withMaxValueNesting(2);

        final ConfigResolution resolution = LayeredConfig.builder()
                .set(USER, ConfigPath.of("value"), value, null)
                .build()
                .resolve(ResolveOptions.builder().limits(limits).build());

        assertAll(
                () -> assertThat(resolution.diagnostics()).isEmpty(),
                () -> assertThat(resolution.config().value(ConfigPath.of("value"))).isEqualTo(value));
    }

    @Test
    @DisplayName("value nesting one beyond the configured limit reports a poisoned value")
    void rejectsValueNestingOneBeyondLimit() {
        final ConfigValue value = ListValue.of(ListValue.of(ListValue.of(IntegerValue.of(1))));
        final ConfigLimits limits = ConfigLimits.defaults().withMaxValueNesting(2);

        final ConfigResolution resolution = LayeredConfig.builder()
                .set(USER, ConfigPath.of("value"), value, null)
                .build()
                .resolve(ResolveOptions.builder().limits(limits).build());

        assertAll(
                () -> assertThat(resolution.diagnostics().codeIds()).containsExactly("AN1026"),
                () -> assertThat(resolution.config().value(ConfigPath.of("value"))).isInstanceOf(UnknownValue.class));
    }

    @Test
    @Tag("deep-nesting")
    @DisplayName("a one-hundred-thousand-deep list is bounded iteratively on a 256 KiB stack")
    void boundsDeepValueNestingOnSmallStack() throws InterruptedException {
        ConfigValue value = IntegerValue.of(1);
        for (int depth = 0; depth < 100_000; depth++) {
            value = ListValue.of(value);
        }
        final ConfigValue deep = value;
        final AtomicReference<ConfigResolution> result = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                result.set(LayeredConfig.builder()
                        .set(USER, ConfigPath.of("deep"), deep, null)
                        .build()
                        .resolve());
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        }, "config-deep-value", 256 * 1024);
        thread.setDaemon(true);
        thread.start();
        thread.join(60_000L);

        assertAll(
                () -> assertThat(thread.isAlive()).as("deep-value resolution completed").isFalse(),
                () -> assertThat(failure.get()).isNull(),
                () -> assertThat(result.get().diagnostics().codeIds()).containsExactly("AN1026"),
                () -> assertThat(result.get().config().value(ConfigPath.of("deep")))
                        .isInstanceOf(UnknownValue.class));
    }
}
