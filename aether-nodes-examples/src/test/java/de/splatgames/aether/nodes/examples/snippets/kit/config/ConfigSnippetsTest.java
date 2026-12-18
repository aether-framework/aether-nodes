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

package de.splatgames.aether.nodes.examples.snippets.kit.config;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kit.config.ConfigPath;
import de.splatgames.aether.nodes.kit.config.ConfigResolution;
import de.splatgames.aether.nodes.kit.config.Definition;
import de.splatgames.aether.nodes.kit.config.Layer;
import de.splatgames.aether.nodes.kit.config.LayeredConfig;
import de.splatgames.aether.nodes.kit.config.Operation;
import de.splatgames.aether.nodes.kit.config.ResolveOptions;
import de.splatgames.aether.nodes.kit.config.merge.MergePolicy;
import de.splatgames.aether.nodes.kit.config.merge.MergeStrategy;
import de.splatgames.aether.nodes.kit.config.value.ConfigValue;
import de.splatgames.aether.nodes.kit.config.value.DeferredValue;
import de.splatgames.aether.nodes.kit.config.value.ForceContext;
import de.splatgames.aether.nodes.kit.config.value.IntegerValue;
import de.splatgames.aether.nodes.kit.config.value.ListValue;
import de.splatgames.aether.nodes.kit.config.value.NullValue;
import de.splatgames.aether.nodes.kit.config.value.StringValue;
import de.splatgames.aether.nodes.kit.config.value.TableValue;
import de.splatgames.aether.nodes.kit.config.value.UnknownValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies every result comment beside the compiled configuration snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConfigSnippetsTest {

    @Test
    @DisplayName("path snippet comments match returned paths")
    void pathCommentsMatch() {
        final List<ConfigPath> paths = ConfigSnippets.configPath();

        assertAll(
                () -> assertEquals("server.port", paths.getFirst().toString()),
                () -> assertEquals("logging.\"file.name\"", paths.get(1).toString()),
                () -> assertEquals("server", paths.getFirst().parent().toString()));
    }

    @Test
    @DisplayName("suggestion snippet finds port twice and nothing for an unrelated name")
    void suggestCommentsMatch() {
        assertEquals("port port null", ConfigSnippets.configSuggest());
    }

    @Test
    @DisplayName("definition snippet comments match the returned definition")
    void definitionCommentsMatch() {
        final Definition definition = ConfigSnippets.configDefinition();

        assertAll(
                () -> assertEquals(Operation.SET, definition.operation()),
                () -> assertEquals(-1, definition.sequence()));
    }

    @Test
    @DisplayName("table snippet comments match order-independent structure and lookup")
    void tableCommentsMatch() {
        final List<TableValue> tables = ConfigSnippets.configTable();

        assertAll(
                () -> assertEquals(tables.getFirst(), tables.get(1)),
                () -> assertEquals(IntegerValue.of(8080), tables.getFirst().get("port")));
    }

    @Test
    @DisplayName("deferred snippet computes the URL or the documented unknown value")
    void deferredComputationMatches() {
        final ConfigValue available = ConfigSnippets.configDeferred().computation().compute(new FakeContext(true));
        final ConfigValue missing = ConfigSnippets.configDeferred().computation().compute(new FakeContext(false));

        assertAll(
                () -> assertEquals(StringValue.of("http://localhost:8080"), available),
                () -> assertInstanceOf(UnknownValue.class, missing),
                () -> assertEquals(
                        "server.host or server.port is not available",
                        ((UnknownValue) missing).reason()));
    }

    @Test
    @DisplayName("forcing snippets compute the URL or retain its deferred winner")
    void forcingOptionsMatch() {
        final var forced = ConfigSnippets.configForcing();
        final var provenanceOnly = ConfigSnippets.configProvenanceOnly();

        assertAll(
                () -> assertEquals("http://localhost:8080", forced.string("server", "url")),
                () -> assertInstanceOf(
                        DeferredValue.class,
                        provenanceOnly.value(ConfigPath.of("server", "url"))));
    }

    @Test
    @DisplayName("sameness snippet ignores the differing source sites")
    void samenessCommentsMatch() {
        final List<ListValue> values = ConfigSnippets.configSameAs();

        assertAll(
                () -> assertFalse(values.getFirst().equals(values.get(1))),
                () -> assertTrue(values.getFirst().sameAs(values.get(1))));
    }

    @Test
    @DisplayName("layering snippet resolves the documented system and user values")
    void layeringCommentsMatch() {
        final var resolved = ConfigSnippets.configLayering();

        assertAll(
                () -> assertEquals("localhost", resolved.string("server", "host")),
                () -> assertEquals(9090L, resolved.integer("server", "port")));
    }

    @Test
    @DisplayName("merge-policy snippet selects the documented built-in strategies")
    void mergePolicyCommentsMatch() {
        final MergePolicy policy = ConfigSnippets.configMergePolicy();

        assertAll(
                () -> assertSame(
                        MergeStrategy.accumulate(), policy.strategyFor(ConfigPath.of("plugins", "enabled"))),
                () -> assertSame(
                        MergeStrategy.lastWins(), policy.strategyFor(ConfigPath.of("server", "port"))));
    }

    @Test
    @DisplayName("provenance snippet renders both documented source locations")
    void provenanceCommentsMatch() {
        assertEquals(List.of(
                "set at user.conf:1:1 (layer user, priority NORMAL(0))",
                "overrides at system.conf:1:1 (layer system, priority NORMAL(0))"),
                ConfigSnippets.configProvenance());
    }

    @Test
    @DisplayName("cancellable snippet covers complete and cancelled completion branches")
    void cancellableCommentsMatch() {
        assertAll(
                () -> assertEquals("42", ConfigSnippets.configResolveCancellable(Cancellation.NONE)),
                () -> assertEquals("cancelled", ConfigSnippets.configResolveCancellable(() -> true)));
    }

    @Test
    @DisplayName("custom-strategy snippet selects the largest integer and conflicts on non-integers")
    void customStrategyBranchesMatch() {
        final ResolveOptions options = ResolveOptions.builder()
                .mergePolicy(MergePolicy.of(ConfigSnippets.configCustomStrategy()))
                .build();
        final Layer user = Layer.of("user", 10);
        final ConfigResolution integers = LayeredConfig.builder()
                .set(user, ConfigPath.of("x"), IntegerValue.of(1), null)
                .set(user, ConfigPath.of("x"), IntegerValue.of(3), null)
                .set(user, ConfigPath.of("x"), IntegerValue.of(2), null)
                .build()
                .resolve(options);
        final ConfigResolution invalid = LayeredConfig.builder()
                .set(user, ConfigPath.of("x"), StringValue.of("not an integer"), null)
                .build()
                .resolve(options);

        assertAll(
                () -> assertEquals(3L, integers.configOrThrow().integer("x")),
                () -> assertEquals(List.of("AN1020"), invalid.diagnostics().codeIds()),
                () -> assertInstanceOf(UnknownValue.class, invalid.config().value(ConfigPath.of("x"))));
    }

    /**
     * Provides host and port leaves to the deferred snippet without a resolution engine.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FakeContext implements ForceContext {

        /**
         * Whether lookups return the two expected leaves.
         */
        private final boolean available;

        /**
         * Definition exposed as the active deferred definition.
         */
        @NotNull
        private final Definition definition;

        /**
         * Collector exposed to the snippet.
         */
        @NotNull
        private final Diagnostics diagnostics;

        /**
         * Creates an available or unavailable lookup context.
         *
         * @param available whether expected lookups return values
         */
        private FakeContext(final boolean available) {
            this.available = available;
            this.definition = Definition.builder(ConfigPath.of("url"), NullValue.INSTANCE).build();
            this.diagnostics = Diagnostics.create();
        }

        /**
         * Returns the fixed active path.
         *
         * @return {@code url}
         */
        @Override
        @NotNull
        public ConfigPath path() {
            return ConfigPath.of("url");
        }

        /**
         * Returns the fixed active definition.
         *
         * @return the fake definition
         */
        @Override
        @NotNull
        public Definition definition() {
            return this.definition;
        }

        /**
         * Returns the fake diagnostic collector.
         *
         * @return the collector
         */
        @Override
        @NotNull
        public Diagnostics diagnostics() {
            return this.diagnostics;
        }

        /**
         * Returns localhost and port 8080 when this context is available.
         *
         * @param path the normalized lookup path
         * @return the expected host or port value, or {@code null}
         * @throws NullPointerException if {@code path} is {@code null}
         */
        @Override
        @Nullable
        public ConfigValue lookup(@NotNull final ConfigPath path) {
            java.util.Objects.requireNonNull(path, "path");
            if (!this.available) {
                return null;
            }
            if (path.equals(ConfigPath.of("server", "host"))) {
                return StringValue.of("localhost");
            }
            if (path.equals(ConfigPath.of("server", "port"))) {
                return IntegerValue.of(8080);
            }
            return null;
        }

        /**
         * Returns the outermost computation depth.
         *
         * @return {@code 1}
         */
        @Override
        public int depth() {
            return 1;
        }
    }
}
