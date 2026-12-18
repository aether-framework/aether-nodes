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

package de.splatgames.aether.nodes.process.toolchain.diagnostic;

import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Maps external-tool positions back to guest source spans.
 *
 * <p>Implementations return {@code null} when a position cannot be attributed. The standard mapper first resolves
 * opaque presumed names, then optionally refines them through generated {@code #line} regions and a generated source
 * map. A generated-file position is mapped directly and has no whole-line fallback. It reports stale source-map
 * lineage whose retained unit no longer has source text with {@link IllegalStateException}.
 *
 * <p>Implementations are thread-safe. The standard mapper scans generated text once when it is created.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PresumedNames
 * @see GeneratedSourceMap
 */
@FunctionalInterface
public interface LocationMapper {

    /**
     * Maps one tool-reported location to guest source.
     *
     * @param location validated tool position
     * @return attributed guest span, or {@code null}
     * @throws NullPointerException if {@code location} is {@code null}
     * @throws IllegalStateException if a standard mapper resolves a retained source unit whose text was swept
     */
    @Nullable
    Span map(@NotNull final ToolLocation location);

    /**
     * Creates an immutable mapper over presumed names and optional generated-source information.
     *
     * @param names opaque presumed-name associations
     * @param sources source-map lineage that owns returned spans
     * @param generatedFileName generated file spelling used by the tool, or {@code null}
     * @param generatedText complete generated source text, or {@code null}
     * @param generatedMap generated-to-guest map, or {@code null}
     * @return a new immutable mapper
     * @throws NullPointerException if {@code names} or {@code sources} is {@code null}
     */
    @NotNull
    static LocationMapper of(@NotNull final PresumedNames names,
            @NotNull final SourceMap sources,
            @Nullable final String generatedFileName,
            @Nullable final String generatedText,
            @Nullable final GeneratedSourceMap generatedMap) {
        Objects.requireNonNull(names, "names");
        Objects.requireNonNull(sources, "sources");
        return new SourceLocationMapper(names, sources, generatedFileName, generatedText, generatedMap);
    }

    /**
     * Returns a shared mapper that attributes no location.
     *
     * @return the shared null-returning mapper
     */
    @NotNull
    @Contract(pure = true)
    static LocationMapper none() {
        return SourceLocationMapper.NONE;
    }
}
