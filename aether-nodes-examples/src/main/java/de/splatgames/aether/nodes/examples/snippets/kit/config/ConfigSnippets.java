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
import de.splatgames.aether.nodes.kit.config.ConfigProvenance;
import de.splatgames.aether.nodes.kit.config.ConfigResolution;
import de.splatgames.aether.nodes.kit.config.Definition;
import de.splatgames.aether.nodes.kit.config.Layer;
import de.splatgames.aether.nodes.kit.config.LayeredConfig;
import de.splatgames.aether.nodes.kit.config.Priority;
import de.splatgames.aether.nodes.kit.config.ResolveOptions;
import de.splatgames.aether.nodes.kit.config.ResolvedConfig;
import de.splatgames.aether.nodes.kit.config.merge.MergeOutcome;
import de.splatgames.aether.nodes.kit.config.merge.MergePolicy;
import de.splatgames.aether.nodes.kit.config.merge.MergeStrategy;
import de.splatgames.aether.nodes.kit.config.suggest.NameSuggester;
import de.splatgames.aether.nodes.kit.config.value.ConfigValue;
import de.splatgames.aether.nodes.kit.config.value.DeferredValue;
import de.splatgames.aether.nodes.kit.config.value.IntegerValue;
import de.splatgames.aether.nodes.kit.config.value.ListValue;
import de.splatgames.aether.nodes.kit.config.value.StringValue;
import de.splatgames.aether.nodes.kit.config.value.TableValue;
import de.splatgames.aether.nodes.kit.config.value.UnknownValue;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Provides compiled snippets for configuration paths, definitions, values, and deferred computations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ConfigSnippets {

    /**
     * Prevents instantiation of the snippet container.
     */
    private ConfigSnippets() {
    }

    /**
     * Builds plain and quoted-segment configuration paths.
     *
     * @return the two paths in the order shown
     */
    @Contract(value = "-> new", pure = true)
    @NotNull
    public static @Unmodifiable List<ConfigPath> configPath() {
        // @formatter:off
        // @start region="configPath"
        final ConfigPath port = ConfigPath.of("server", "port");
        final ConfigPath fileName = ConfigPath.of("logging", "file.name");
        // port.toString()     -> server.port
        // fileName.toString() -> logging."file.name"
        // port.parent()       -> server
        // @end
        // @formatter:on
        return List.of(port, fileName);
    }

    /**
     * Suggests declared configuration names for two likely mistakes and one unrelated name.
     *
     * @return the three suggestion results separated by spaces
     */
    @Contract(pure = true)
    @NotNull
    public static String configSuggest() {
        // @formatter:off
        // @start region="configSuggest"
        final List<String> declared = List.of("host", "port", "timeout");
        final String typo = NameSuggester.bestMatch("prot", declared);
        final String caseOnly = NameSuggester.bestMatch("PORT", declared);
        final String unrelated = NameSuggester.bestMatch("colour", declared);
        // typo      -> port
        // caseOnly  -> port
        // unrelated -> null
        // @end
        // @formatter:on
        return typo + " " + caseOnly + " " + unrelated;
    }

    /**
     * Builds one prioritized definition in a user layer.
     *
     * @return the definition shown in the documentation
     */
    @Contract(value = "-> new", pure = true)
    @NotNull
    public static Definition configDefinition() {
        // @formatter:off
        // @start region="configDefinition"
        final Layer user = Layer.of("user", 10);
        final Definition definition = Definition.builder(ConfigPath.of("server", "port"), IntegerValue.of(8080))
                .layer(user)
                .priority(Priority.of(5))
                .description("command line flag --port")
                .build();
        // definition.operation() -> SET
        // definition.sequence()  -> -1
        // @end
        // @formatter:on
        return definition;
    }

    /**
     * Builds equal tables with opposite insertion orders.
     *
     * @return the two tables in the order shown
     */
    @Contract(value = "-> new", pure = true)
    @NotNull
    public static @Unmodifiable List<TableValue> configTable() {
        // @formatter:off
        // @start region="configTable"
        final TableValue server = TableValue.builder()
                .put("host", StringValue.of("localhost"))
                .put("port", IntegerValue.of(8080))
                .build();
        final TableValue reordered = TableValue.builder()
                .put("port", IntegerValue.of(8080))
                .put("host", StringValue.of("localhost"))
                .build();
        // server.equals(reordered) -> true
        // server.get("port")       -> IntegerValue[value=8080]
        // @end
        // @formatter:on
        return List.of(server, reordered);
    }

    /**
     * Builds a deferred URL computation that queries host and port leaves.
     *
     * @return the deferred URL value shown in the documentation
     */
    @Contract(value = "-> new", pure = true)
    @NotNull
    public static DeferredValue configDeferred() {
        // @formatter:off
        // @start region="configDeferred"
        final DeferredValue url = DeferredValue.of(context -> {
            final ConfigValue host = context.lookup(ConfigPath.of("server", "host"));
            final ConfigValue port = context.lookup(ConfigPath.of("server", "port"));
            if (host instanceof StringValue(final String h) && port instanceof IntegerValue(final long p)) {
                return StringValue.of("http://" + h + ":" + p);
            }
            return UnknownValue.of("server.host or server.port is not available");
        });
        // @end
        // @formatter:on
        return url;
    }

    /**
     * Resolves a deferred URL by looking up its host and port dependencies.
     *
     * @return the resolved configuration containing the computed URL
     */
    @NotNull
    public static ResolvedConfig configForcing() {
        // @formatter:off
        // @start region="configForcing"
        final DeferredValue url = DeferredValue.of(context -> {
            final ConfigValue host = context.lookup(ConfigPath.of("server", "host"));
            final ConfigValue port = context.lookup(ConfigPath.of("server", "port"));
            if (host instanceof StringValue(final String h) && port instanceof IntegerValue(final long p)) {
                return StringValue.of("http://" + h + ":" + p);
            }
            return UnknownValue.of("server.host or server.port is not available");
        });
        final ResolvedConfig resolved = LayeredConfig.builder()
                .set(Layer.DEFAULT, ConfigPath.of("server", "url"), url, null)
                .set(Layer.DEFAULT, ConfigPath.of("server", "host"), StringValue.of("localhost"), null)
                .set(Layer.DEFAULT, ConfigPath.of("server", "port"), IntegerValue.of(8080), null)
                .build()
                .resolve()
                .configOrThrow();
        // resolved.string("server", "url") -> http://localhost:8080
        // @end
        // @formatter:on
        return resolved;
    }

    /**
     * Resolves the same URL definitions without forcing the deferred winner.
     *
     * @return the resolved configuration retaining the deferred URL
     */
    @NotNull
    public static ResolvedConfig configProvenanceOnly() {
        // @formatter:off
        // @start region="configProvenanceOnly"
        final DeferredValue url = DeferredValue.of(context -> {
            final ConfigValue host = context.lookup(ConfigPath.of("server", "host"));
            final ConfigValue port = context.lookup(ConfigPath.of("server", "port"));
            if (host instanceof StringValue(final String h) && port instanceof IntegerValue(final long p)) {
                return StringValue.of("http://" + h + ":" + p);
            }
            return UnknownValue.of("server.host or server.port is not available");
        });
        final ResolveOptions options = ResolveOptions.builder().forceDeferred(false).build();
        final ResolvedConfig resolved = LayeredConfig.builder()
                .set(Layer.DEFAULT, ConfigPath.of("server", "url"), url, null)
                .set(Layer.DEFAULT, ConfigPath.of("server", "host"), StringValue.of("localhost"), null)
                .set(Layer.DEFAULT, ConfigPath.of("server", "port"), IntegerValue.of(8080), null)
                .build()
                .resolve(options)
                .configOrThrow();
        // resolved.value(ConfigPath.of("server", "url")) -> DeferredValue[site=null]
        // @end
        // @formatter:on
        return resolved;
    }

    /**
     * Builds lists whose meaning is equal while their element sites differ.
     *
     * @return the two lists in the order shown
     */
    @Contract(value = "-> new", pure = true)
    @NotNull
    public static @Unmodifiable List<ListValue> configSameAs() {
        // @formatter:off
        // @start region="configSameAs"
        final ListValue first = new ListValue(List.of(
                new ListValue.Element(IntegerValue.of(1), Span.of(0, 10, 11))));
        final ListValue second = new ListValue(List.of(
                new ListValue.Element(IntegerValue.of(1), Span.of(1, 3, 4))));
        // first.equals(second) -> false
        // first.sameAs(second) -> true
        // @end
        // @formatter:on
        return List.of(first, second);
    }

    /**
     * Resolves system defaults and a user override.
     *
     * @return the resolved server configuration
     */
    @NotNull
    public static ResolvedConfig configLayering() {
        // @formatter:off
        // @start region="configLayering"
        final Layer system = Layer.of("system", 0);
        final Layer user = Layer.of("user", 10);
        final ResolvedConfig resolved = LayeredConfig.builder()
                .set(system, ConfigPath.of("server", "host"), StringValue.of("localhost"), null)
                .set(system, ConfigPath.of("server", "port"), IntegerValue.of(8080), null)
                .set(user, ConfigPath.of("server", "port"), IntegerValue.of(9090), null)
                .build()
                .resolve()
                .configOrThrow();
        // resolved.string("server", "host")  -> localhost
        // resolved.integer("server", "port") -> 9090
        // @end
        // @formatter:on
        return resolved;
    }

    /**
     * Selects accumulation and unification for two configuration subtrees.
     *
     * @return the merge policy shown in the documentation
     */
    @NotNull
    public static MergePolicy configMergePolicy() {
        // @formatter:off
        // @start region="configMergePolicy"
        final MergePolicy policy = MergePolicy.defaults()
                .with(ConfigPath.of("plugins"), MergeStrategy.accumulate())
                .with(ConfigPath.of("security"), MergeStrategy.unify());
        // policy.strategyFor(ConfigPath.of("plugins", "enabled")) -> accumulate
        // policy.strategyFor(ConfigPath.of("server", "port"))    -> lastWins
        // @end
        // @formatter:on
        return policy;
    }

    /**
     * Resolves two located definitions and describes the winning provenance.
     *
     * @return the two provenance lines shown in the documentation
     */
    @NotNull
    public static @Unmodifiable List<String> configProvenance() {
        // @formatter:off
        // @start region="configProvenance"
        final SourceMap sources = SourceMap.create();
        final var systemFile = sources.addRoot(SourceText.of("system.conf", "port=8080\n"));
        final var userFile = sources.addRoot(SourceText.of("user.conf", "port=9090\n"));
        final Layer system = Layer.of("system", 0);
        final Layer user = Layer.of("user", 10);
        final Definition systemPort = Definition.builder(ConfigPath.of("port"), IntegerValue.of(8080))
                .layer(system)
                .site(Span.of(systemFile.id(), 0, 9))
                .build();
        final Definition userPort = Definition.builder(ConfigPath.of("port"), IntegerValue.of(9090))
                .layer(user)
                .site(Span.of(userFile.id(), 0, 9))
                .build();
        final ConfigProvenance provenance = LayeredConfig.builder()
                .define(systemPort)
                .define(userPort)
                .build()
                .resolve()
                .configOrThrow()
                .find(ConfigPath.of("port"))
                .provenance();
        final List<String> explanation = provenance.describe(sources);
        // explanation.get(0) -> set at user.conf:1:1 (layer user, priority NORMAL(0))
        // explanation.get(1) -> overrides at system.conf:1:1 (layer system, priority NORMAL(0))
        // @end
        // @formatter:on
        return explanation;
    }

    /**
     * Resolves one value with caller-provided cooperative cancellation.
     *
     * @param cancellation cancellation signal
     * @return the complete value, cancellation status, or limit status
     * @throws NullPointerException if {@code cancellation} is {@code null}
     */
    @NotNull
    public static String configResolveCancellable(@NotNull final Cancellation cancellation) {
        java.util.Objects.requireNonNull(cancellation, "cancellation");
        // @formatter:off
        // @start region="configResolveCancellable"
        final LayeredConfig config = LayeredConfig.builder()
                .set(Layer.DEFAULT, ConfigPath.of("answer"), IntegerValue.of(42), null)
                .build();
        final Diagnostics diagnostics = Diagnostics.create();
        final ConfigResolution resolution = config.resolve(
                ResolveOptions.defaults(), diagnostics, cancellation);
        final String status = switch (resolution.completion()) {
            case COMPLETE -> Long.toString(resolution.configOrThrow().integer("answer"));
            case CANCELLED -> "cancelled";
            case LIMIT_EXCEEDED -> "limited";
        };
        final var collected = diagnostics.finish();
        // Cancellation.NONE -> 42
        // a cancelled token -> cancelled
        // @end
        // @formatter:on
        return status;
    }

    /**
     * Builds a strategy that selects the greatest integer candidate.
     *
     * @return the custom merge strategy shown in the documentation
     */
    @NotNull
    public static MergeStrategy configCustomStrategy() {
        // @formatter:off
        // @start region="configCustomStrategy"
        final MergeStrategy largestInteger = context -> {
            final Definition first = context.candidates().getFirst();
            if (!(context.valueOf(first) instanceof IntegerValue(final long firstValue))) {
                final List<Definition> conflicting = List.of(first);
                return MergeOutcome.conflict(context.reportConflict(conflicting), conflicting);
            }
            Definition winner = first;
            long largest = firstValue;
            for (final Definition candidate : context.candidates().subList(1, context.candidates().size())) {
                if (!(context.valueOf(candidate) instanceof IntegerValue(final long value))) {
                    final List<Definition> conflicting = List.of(candidate);
                    return MergeOutcome.conflict(context.reportConflict(conflicting), conflicting);
                }
                if (value >= largest) {
                    largest = value;
                    winner = candidate;
                }
            }
            return MergeOutcome.winner(winner);
        };
        // @end
        // @formatter:on
        return largestInteger;
    }
}
