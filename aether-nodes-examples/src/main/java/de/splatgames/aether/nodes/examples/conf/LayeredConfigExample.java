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

package de.splatgames.aether.nodes.examples.conf;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kit.config.ConfigPath;
import de.splatgames.aether.nodes.kit.config.ConfigResolution;
import de.splatgames.aether.nodes.kit.config.Definition;
import de.splatgames.aether.nodes.kit.config.Layer;
import de.splatgames.aether.nodes.kit.config.LayeredConfig;
import de.splatgames.aether.nodes.kit.config.Priority;
import de.splatgames.aether.nodes.kit.config.ResolveOptions;
import de.splatgames.aether.nodes.kit.config.ResolvedEntry;
import de.splatgames.aether.nodes.kit.config.merge.MergePolicy;
import de.splatgames.aether.nodes.kit.config.merge.MergeStrategy;
import de.splatgames.aether.nodes.kit.config.value.ConfigValue;
import de.splatgames.aether.nodes.kit.config.value.DeferredValue;
import de.splatgames.aether.nodes.kit.config.value.IntegerValue;
import de.splatgames.aether.nodes.kit.config.value.StringValue;
import de.splatgames.aether.nodes.kit.config.value.UnknownValue;
import de.splatgames.aether.nodes.kit.lines.Continuation;
import de.splatgames.aether.nodes.kit.lines.LineFormat;
import de.splatgames.aether.nodes.kit.lines.LineReadResult;
import de.splatgames.aether.nodes.kit.lines.shape.ClassifiedLine;
import de.splatgames.aether.nodes.kit.lines.shape.CommentSyntax;
import de.splatgames.aether.nodes.kit.lines.shape.EntrySyntax;
import de.splatgames.aether.nodes.kit.lines.shape.LineShape;
import de.splatgames.aether.nodes.kit.lines.shape.SectionSyntax;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Demonstrates configuration layering directly from a line-oriented format without a lexer or parser.
 *
 * <p>The reader accepts bracketed sections, {@code key = value} entries, number-sign comments and backslash
 * continuations. It does not process directives or macros; a line such as {@code @include "other.conf"} is reported by
 * the line kit as {@code AN1009}. System definitions are read before user definitions. User values therefore override
 * ordinary system values, while {@code server.alias} accumulates values from both layers.
 *
 * <p>An empty value clears the path in lower layers. This differs deliberately from {@link ConfCheck}, where an empty
 * value is an empty string. A low-priority deferred {@code server.url} derives from the winning host and port only when
 * no explicit URL wins. Provenance descriptions use the source units' shared source map.
 *
 * <h2>Thread safety</h2>
 * Static formats, policies and layers are immutable. Every call owns its configuration builder and is safe for
 * concurrent use with independent diagnostic collectors.
 *
 * <h2>Performance</h2>
 * Reading is linear in physical source size. Resolution observes the kit's configured definition and forcing limits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ConfCheck
 */
public final class LayeredConfigExample {

    // @formatter:off
    // @start region="layeredLayers"
    /**
     * Lowest-precedence source layer.
     */
    @NotNull
    public static final Layer SYSTEM = Layer.of("system", 0);

    /**
     * User source layer overriding ordinary system definitions.
     */
    @NotNull
    public static final Layer USER = Layer.of("user", 10);
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="layeredFormat"
    /**
     * Plain line-oriented syntax used by the layered route.
     */
    @NotNull
    static final LineFormat FORMAT = LineFormat.builder()
            .continuation(Continuation.backslash())
            .comments(CommentSyntax.lineComments("#"))
            .sections(SectionSyntax.brackets())
            .entries(EntrySyntax.delimiters("="))
            .build();
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="layeredPolicy"
    /**
     * Merge policy that accumulates aliases while retaining last-wins behavior elsewhere.
     */
    @NotNull
    static final MergePolicy POLICY = MergePolicy.defaults().with(
            ConfigPath.of("server", "alias"), MergeStrategy.accumulate());
    // @end
    // @formatter:on

    /**
     * Prevents construction of the example container.
     */
    private LayeredConfigExample() {
    }

    /**
     * Reads one source unit into a caller-owned layer builder.
     *
     * <p>An entry before a named section reports {@code CF0001}. Unrecognized lines are ignored here because
     * {@link LineFormat#readAll(SourceUnit, Diagnostics, Cancellation)} has already reported {@code AN1009}. An
     * empty entry value emits a clear definition; a non-empty value is decoded by the same literal rules as
     * {@link ConfCheck}.
     * A cancellation observed by the line reader returns {@code false} after the accepted prefix has been added.
     *
     * @param unit the source unit to read
     * @param layer the layer assigned to every retained definition
     * @param config the caller-owned configuration builder
     * @param diagnostics the open collector receiving line and language diagnostics
     * @param cancellation the cooperative cancellation signal
     * @return whether the complete unit was read
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if {@code diagnostics} is finished or joined
     */
    public static boolean read(@NotNull final SourceUnit unit,
            @NotNull final Layer layer,
            @NotNull final LayeredConfig.Builder config,
            @NotNull final Diagnostics diagnostics,
            @NotNull final Cancellation cancellation
    ) {
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(layer, "layer");
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(cancellation, "cancellation");
        ConfCheck.requireOpenDiagnostics(diagnostics);
        final LineReadResult lines = FORMAT.readAll(unit, diagnostics, cancellation);
        String section = null;
        for (final ClassifiedLine line : lines.lines()) {
            switch (line.shape()) {
                case LineShape.Section header -> {
                    final String name = line.text(header.name());
                    section = name.isEmpty() ? null : name;
                }
                case LineShape.Entry entry -> {
                    final TextRange value = entry.value();
                    if (value == null) {
                        // EntrySyntax.delimiters rejects bare keys and reports AN1009 before this switch.
                        continue;
                    }
                    final String key = line.text(entry.key());
                    if (section == null) {
                        diagnostics.error(
                                ConfCodes.ENTRY_OUTSIDE_SECTION,
                                line.span(entry.key()),
                                Arg.code("key", key));
                        continue;
                    }
                    // @formatter:off
                    // @start region="layeredDefine"
                    final ConfigPath path = ConfigPath.of(section, key);
                    final String text = line.text(value);
                    if (text.isEmpty()) {
                        config.clear(layer, path, line.span(entry.key()));
                    } else {
                        config.define(Definition.builder(path, ConfCheck.literal(text))
                                .layer(layer)
                                .site(line.span(entry.key()))
                                .keySite(line.span(entry.key()))
                                .valueSite(line.span(value))
                                .build());
                    }
                    // @end
                    // @formatter:on
                }
                case LineShape.Blank _, LineShape.Comment _, LineShape.Unrecognized _ -> {
                    // Blank, comment and already diagnosed unrecognized lines add no definition.
                }
            }
        }
        return lines.isComplete();
    }

    /**
     * Reads system and user files and resolves their definitions with alias accumulation.
     *
     * <p>The units should belong to one source map when callers later describe provenance. A partial read caused by
     * cancellation throws rather than resolving an accepted prefix as a complete file. Cancellation observed during
     * resolution is represented by {@link ConfigResolution.Completion#CANCELLED}; callers must inspect
     * {@link ConfigResolution#completion()} before using such a partial result. Losing deferred definitions are not
     * computed, so an explicit {@code server.url} avoids the derived lookup.
     *
     * @param system the lower-precedence system source
     * @param user the higher-precedence user source
     * @param diagnostics the open collector receiving line and resolution diagnostics
     * @param cancellation the cooperative cancellation signal
     * @return the complete, limited or resolution-cancelled result
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if {@code diagnostics} is finished or joined
     * @throws CancelledException if either source read is incomplete
     */
    @NotNull
    public static ConfigResolution resolve(@NotNull final SourceUnit system,
            @NotNull final SourceUnit user,
            @NotNull final Diagnostics diagnostics,
            @NotNull final Cancellation cancellation
    ) {
        Objects.requireNonNull(system, "system");
        Objects.requireNonNull(user, "user");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(cancellation, "cancellation");
        ConfCheck.requireOpenDiagnostics(diagnostics);
        // @formatter:off
        // @start region="layeredDerivedUrl"
        final LayeredConfig.Builder config = LayeredConfig.builder();
        config.define(Definition.builder(
                        ConfigPath.of("server", "url"),
                        DeferredValue.of(context -> {
                            final ConfigValue host = context.lookup(ConfigPath.of("server", "host"));
                            final ConfigValue port = context.lookup(ConfigPath.of("server", "port"));
                            if (host instanceof StringValue(final String name)
                                    && port instanceof IntegerValue(final long number)) {
                                return StringValue.of("http://" + name + ":" + number);
                            }
                            return UnknownValue.of("server.host or server.port is not available");
                        }))
                .layer(SYSTEM)
                .priority(Priority.LOWEST)
                .description("derived from server.host and server.port")
                .build());
        // @end
        // @formatter:on
        // @formatter:off
        // @start region="layeredResolveLayers"
        final boolean systemComplete = read(system, SYSTEM, config, diagnostics, cancellation);
        final boolean userComplete = read(user, USER, config, diagnostics, cancellation);
        if (!systemComplete || !userComplete) {
            throw CancelledException.shared();
        }
        return config.build().resolve(
                ResolveOptions.builder().mergePolicy(POLICY).build(), diagnostics, cancellation);
        // @end
        // @formatter:on
    }

    // @formatter:off
    // @start region="layeredExplain"
    /**
     * Describes the winning and overridden definitions for one resolved path.
     *
     * <p>Descriptions follow provenance order and map every retained span through {@code sources}. An absent or cleared
     * path yields an empty list.
     *
     * @param resolution the resolution result to inspect
     * @param sources the source map owning all described spans
     * @param path the exact configuration path
     * @return an unmodifiable provenance description list, or an empty list when absent
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static @Unmodifiable List<String> explain(@NotNull final ConfigResolution resolution,
            @NotNull final SourceMap sources,
            @NotNull final ConfigPath path
    ) {
        Objects.requireNonNull(resolution, "resolution");
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(path, "path");
        final ResolvedEntry entry = resolution.config().find(path);
        return entry == null ? List.of() : entry.provenance().describe(sources);
    }
    // @end
    // @formatter:on
}
