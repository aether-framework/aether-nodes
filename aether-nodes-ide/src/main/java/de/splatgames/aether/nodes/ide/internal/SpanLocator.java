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

package de.splatgames.aether.nodes.ide.internal;

import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceOrigin;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Maps source-lineage spans to host-local file ranges shared by diagnostics and request contexts.
 *
 * <p>A source id carries no source-map identity, so callers must supply spans from the host lineage. Mapping first uses
 * the source map's complete file-range projection and then its point location. Only root and included units with valid
 * virtual-file paths become results.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class SpanLocator {

    /**
     * Prevents construction of the static mapping helper.
     */
    private SpanLocator() {
        throw new AssertionError("no instances");
    }

    /**
     * Resolves one host-lineage span to a root or included workspace unit.
     *
     * @param span the source-lineage span to map
     * @param environment the current host generation
     * @return the mapped host file and range, or {@code null} when mapping is impossible
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    public static FileRange locate(@NotNull final Span span, @NotNull final HostEnvironment environment) {
        Objects.requireNonNull(span, "span");
        Objects.requireNonNull(environment, "environment");
        final SourceMap sources = environment.sources();
        if (sources.findUnit(span.unit()) == null) {
            return null;
        }
        final Span mapped;
        try {
            final Span range = sources.fileRange(span);
            mapped = range == null ? sources.fileLocation(span) : range;
        } catch (final IllegalArgumentException | IndexOutOfBoundsException exception) {
            return null;
        }
        if (mapped == null) {
            return null;
        }
        final FileId file = fileOf(sources.findUnit(mapped.unit()), environment);
        return file == null ? null : new FileRange(file, mapped.range());
    }

    /**
     * Names the workspace file whose text a source unit holds.
     *
     * <p>The answer says nothing about the content: a unit can hold an older text of the file.
     *
     * @param unit a unit of the host lineage, or {@code null}
     * @param environment the current host generation
     * @return the host file of a root or included unit with a valid path, otherwise {@code null}
     * @throws NullPointerException if {@code environment} is {@code null}
     * @since 0.2.0
     */
    @Nullable
    static FileId fileOf(@Nullable final SourceUnit unit, @NotNull final HostEnvironment environment) {
        Objects.requireNonNull(environment, "environment");
        if (unit == null || !(unit.origin() instanceof SourceOrigin.Root
                || unit.origin() instanceof SourceOrigin.Included)) {
            return null;
        }
        final String path = unit.resource() == null ? unit.name() : unit.resource().canonical();
        try {
            return environment.registry().assign(VfsPath.of(path));
        } catch (final IllegalArgumentException exception) {
            return null;
        }
    }
}
