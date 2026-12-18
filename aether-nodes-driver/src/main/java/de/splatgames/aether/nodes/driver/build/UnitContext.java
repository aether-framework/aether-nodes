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

package de.splatgames.aether.nodes.driver.build;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.driver.cli.ParsedOptions;
import de.splatgames.aether.nodes.driver.input.UnitId;
import de.splatgames.aether.nodes.driver.output.OutputKind;
import de.splatgames.aether.nodes.driver.output.OutputPath;
import de.splatgames.aether.nodes.driver.output.OutputSink;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Gives a unit compiler its source, declared dependencies, tracked inputs, diagnostics, and output buffer.
 *
 * <h2>Tracked inputs</h2>
 * File and directory operations through {@link #resources()} and values read through {@link #environment(String)} are
 * recorded and verified before a cached result is reused. Reads that bypass these methods are not tracked and can leave
 * a stale cache result. Cache verification detects such stale output as {@code AN0855}.
 *
 * <p>The source is registered in the shared source map as a root using its absolute normalized file resource.
 * Additional
 * source units whose diagnostics must survive cache replay are derived from that source or loaded through the recording
 * resolver.
 *
 * <h2>Dependencies and outputs</h2>
 * A dependency must be declared by the unit scanner or belong to the same compile group. The returned value is decoded
 * through the configured interface codec. It is {@code null} when the dependency failed, has no interface, is a later
 * member of the same group, or no codec is configured. Outputs remain buffered until the complete job ends without an
 * error. An artifact classifies a path already written to that buffer; the last classification wins.
 *
 * <h2>Lifecycle and thread safety</h2>
 * The context and all of its methods are valid only during the compiler call. Later use fails with
 * {@link IllegalStateException}. It is confined to the job thread. The diagnostic collector and output buffer are
 * shared
 * by members of one compile group but are still used sequentially.
 *
 * @param <I> language-specific interface type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see UnitCompiler
 */
@ApiStatus.NonExtendable
public interface UnitContext<I> {

    /**
     * Returns the stable identity of the active unit.
     *
     * @return active unit id
     * @throws IllegalStateException if the compiler call ended
     */
    @NotNull
    UnitId unitId();

    /**
     * Returns the active root source unit.
     *
     * @return loaded source registered in {@link #sources()}
     * @throws IllegalStateException if the compiler call ended
     */
    @NotNull
    SourceUnit source();

    /**
     * Returns the build's shared thread-safe source map.
     *
     * @return source map containing the active root
     * @throws IllegalStateException if the compiler call ended
     */
    @NotNull
    SourceMap sources();

    /**
     * Returns the private collector for the compile job.
     *
     * <p>Finished diagnostics are delivered to the build collector in plan order. Saturation is local to the job.
     *
     * @return active job collector without visibility limits
     * @throws IllegalStateException if the compiler call ended
     */
    @NotNull
    Diagnostics diagnostics();

    /**
     * Returns parsed invocation options.
     *
     * @return immutable options visible to every job
     * @throws IllegalStateException if the compiler call ended
     */
    @NotNull
    ParsedOptions options();

    /**
     * Returns the compile job's output buffer.
     *
     * @return active output sink
     * @throws IllegalStateException if the compiler call ended
     */
    @NotNull
    OutputSink outputs();

    /**
     * Returns the build cancellation token.
     *
     * @return token checked by proportional compiler work
     * @throws IllegalStateException if the compiler call ended
     */
    @NotNull
    Cancellation cancellation();

    /**
     * Returns a decoded declared dependency interface when available.
     *
     * @param unit declared dependency or member of the active group
     * @return decoded interface, or {@code null} when unavailable
     * @throws NullPointerException if {@code unit} is {@code null}
     * @throws IllegalArgumentException if {@code unit} is not a declared dependency or group member
     * @throws IllegalStateException if the compiler call ended
     */
    @Nullable
    I dependency(@NotNull final UnitId unit);

    /**
     * Returns a source-root-confined resolver whose answers are verified before a cached result is reused.
     *
     * @return recording resource resolver
     * @throws IllegalStateException if the compiler call ended
     */
    @NotNull
    ResourceResolver resources();

    /**
     * Returns and records one build environment value.
     *
     * <p>An absent value is distinct from a present empty value.
     *
     * @param name non-empty environment variable name
     * @return configured value, or {@code null} when absent
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is empty
     * @throws IllegalStateException if the compiler call ended
     */
    @Nullable
    String environment(@NotNull final String name);

    /**
     * Classifies a path already written through {@link #outputs()}.
     *
     * <p>The last classification wins. Unclassified paths commit as {@link OutputKind#OTHER} and produce no artifact
     * event.
     *
     * @param path written path
     * @param kind semantic artifact kind
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the path was not written
     * @throws IllegalStateException if the compiler call ended
     */
    void artifact(@NotNull final OutputPath path, @NotNull final OutputKind kind);
}
