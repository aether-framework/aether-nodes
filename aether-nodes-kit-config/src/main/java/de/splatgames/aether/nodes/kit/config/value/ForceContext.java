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

package de.splatgames.aether.nodes.kit.config.value;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kit.config.ConfigPath;
import de.splatgames.aether.nodes.kit.config.Definition;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

/**
 * Exposes the active leaf, definition, diagnostics, and dependent lookups to a deferred computation.
 *
 * <p>A context is valid only during the {@link DeferredComputation#compute(ForceContext)} call that received it. It is
 * confined to that call's thread and must not be retained.
 *
 * <p>A lookup normalizes its path with the configuration's key normalizer and returns the resolved and forced leaf
 * value. When only descendants exist, it returns a table rebuilt from those leaves in first-surviving-appearance order.
 * A conflicting leaf or a cycle or force-depth failure returns a poisoned {@link UnknownValue}; cycles report
 * {@code AN1023} and excessive depth reports {@code AN1024}. Nested deferred values inside literal list or table values
 * remain opaque elements. A lookup returns {@code null} when no value is defined or the requested path exceeds the
 * configured path-depth limit, and it polls cancellation before resolving.
 *
 * <p>The following compiled example resolves a URL whose computation uses two forward lookups.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=configForcing :
 * final DeferredValue url = DeferredValue.of(context -> {
 *     final ConfigValue host = context.lookup(ConfigPath.of("server", "host"));
 *     final ConfigValue port = context.lookup(ConfigPath.of("server", "port"));
 *     if (host instanceof StringValue(final String h) && port instanceof IntegerValue(final long p)) {
 *         return StringValue.of("http://" + h + ":" + p);
 *     }
 *     return UnknownValue.of("server.host or server.port is not available");
 * });
 * final ResolvedConfig resolved = LayeredConfig.builder()
 *         .set(Layer.DEFAULT, ConfigPath.of("server", "url"), url, null)
 *         .set(Layer.DEFAULT, ConfigPath.of("server", "host"), StringValue.of("localhost"), null)
 *         .set(Layer.DEFAULT, ConfigPath.of("server", "port"), IntegerValue.of(8080), null)
 *         .build()
 *         .resolve()
 *         .configOrThrow();
 * // resolved.string("server", "url") -> http://localhost:8080
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DeferredComputation
 */
@ApiStatus.NonExtendable
public interface ForceContext {

    /**
     * Returns the normalized leaf path whose value is currently being computed.
     *
     * @return the active normalized path
     * @throws IllegalStateException if the computation that received this context has returned
     */
    @NotNull
    ConfigPath path();

    /**
     * Returns the definition carrying the deferred value being computed.
     *
     * @return the active definition
     * @throws IllegalStateException if the computation that received this context has returned
     */
    @NotNull
    Definition definition();

    /**
     * Returns the collector used by the running resolution.
     *
     * @return the active single-threaded diagnostics collector
     * @throws IllegalStateException if the computation that received this context has returned
     */
    @NotNull
    Diagnostics diagnostics();

    /**
     * Resolves and forces another path within the same configuration.
     *
     * <p>The path is normalized before lookup. A leaf takes precedence over descendants. With no leaf at the path, a
     * table is rebuilt from surviving leaves and markers below it; children follow first surviving appearance and every
     * deferred child leaf is forced. Looking up a table containing the calling leaf is a cycle. Computed table values
     * are not flattened, so lookup never descends into a table returned by another deferred computation.
     *
     * @param path the path to normalize and look up
     * @return the forced leaf, a rebuilt table, a poisoned unknown for a conflict, {@code AN1023}, or {@code AN1024},
     * or {@code null} when absent or deeper than
     * {@link de.splatgames.aether.nodes.kit.config.ConfigLimits#maxPathDepth()}
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalStateException if the computation that received this context has returned
     */
    @Nullable
    ConfigValue lookup(@NotNull final ConfigPath path);

    /**
     * Returns the current deferred-computation nesting depth.
     *
     * @return {@code 1} for the outermost computation, increasing for a forced nested lookup or a deferred value
     * returned by a computation
     * @throws IllegalStateException if the computation that received this context has returned
     */
    @Range(from = 1, to = Integer.MAX_VALUE)
    int depth();
}
