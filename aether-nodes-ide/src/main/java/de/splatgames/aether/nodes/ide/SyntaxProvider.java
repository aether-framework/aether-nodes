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

package de.splatgames.aether.nodes.ide;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Parses one immutable file text into a lossless syntax tree inside the host source lineage.
 *
 * <p>The host invokes a provider inside {@link IdeQueries#PARSE}, potentially concurrently for different files. The
 * supplied unit is the root for {@code text} in {@code sources}; it is named after the file's {@link VfsPath}. The
 * returned tree must be attached to {@link SourceUnit#id()} and cover exactly the supplied text. Violating either rule
 * fails the query and is reported as {@code AN0950} at the diagnostics boundary.
 *
 * <p>The collector is open and owned by the query. Providers emit parse diagnostics with spans from {@code sources} and
 * must not finish the collector. Input-proportional loops poll cancellation at least every 4,096 steps. A cancellation
 * exception signals cancellation only when the supplied token is cancelled; one raised independently fails the query.
 * Providers may add derived units to the map but otherwise have no side effects, must not retain the map, unit or
 * collector, and must not call an analysis host or {@link Analysis}.
 *
 * <h2>Thread safety</h2>
 * Implementations must be thread-safe because calls for distinct files can overlap.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LanguageFeatures.Builder#syntax(SyntaxProvider)
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface SyntaxProvider {

    /**
     * Parses one current file in the host lineage.
     *
     * @param text the exact immutable text to parse
     * @param sources the current host source lineage
     * @param unit the root unit for {@code text}
     * @param diagnostics the open query-owned diagnostics collector
     * @param cancellation the running query's cancellation token
     * @return a non-null parsed file covering {@code text} and attached to {@code unit}
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    ParsedFile parse(@NotNull final SourceText text, @NotNull final SourceMap sources,
                     @NotNull final SourceUnit unit, @NotNull final Diagnostics diagnostics,
                     @NotNull final Cancellation cancellation);
}
