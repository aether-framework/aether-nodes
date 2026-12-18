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

package de.splatgames.aether.nodes.preprocess.include;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.source.SourceUnit;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Parses one source unit into a caller-defined value and its structural include requests.
 *
 * <h2>Implementing</h2>
 * An {@link IncludeGraph} invokes a loader at most once per canonical resource during one resolution, starting with the
 * root, on the resolving thread. Implementations report their own malformed-input diagnostics to the supplied collector
 * and poll cancellation in loops proportional to source size. Every returned request directive must be a live,
 * in-bounds span in the resolving source map, normally belonging to {@code unit}.
 *
 * <p>A null return or invalid directive span is a broken callback contract and causes graph resolution to throw
 * {@link IllegalStateException}. Any exception thrown by an implementation propagates unchanged.
 *
 * <h2>Thread safety</h2>
 * Implementations need only support calls from one resolving thread at a time unless they are shared between builders.
 *
 * @param <U> the caller-defined parsed value type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see IncludeGraph
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface IncludeLoader<U> {

    /**
     * Parses one live source unit and returns requests in processing order.
     *
     * @param unit the live unit whose complete text is available
     * @param diagnostics the open collector receiving loader diagnostics
     * @param cancellation the effective graph and budget cancellation signal
     * @return a non-null parsed value and request list
     */
    @NotNull
    IncludeParse<U> parse(@NotNull final SourceUnit unit,
            @NotNull final Diagnostics diagnostics,
            @NotNull final Cancellation cancellation);
}
