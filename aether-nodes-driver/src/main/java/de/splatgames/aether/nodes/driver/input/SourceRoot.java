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

package de.splatgames.aether.nodes.driver.input;

import de.splatgames.aether.nodes.driver.internal.RelativePathRule;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * Declares one logical source root and the globs that select files below it.
 *
 * <p>A regular file is selected when the include list is empty or at least one include matches, and no exclude matches.
 * Construction validates the logical id but performs no file-system access; scanning reports a missing or invalid
 * directory. Values are immutable and thread-safe.
 *
 * @param id stable logical root id
 * @param directory source directory, absolute or relative
 * @param includes ordered include globs; an empty list includes every regular file
 * @param excludes ordered exclude globs applied after includes
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record SourceRoot(@NotNull String id,
        @NotNull Path directory,
        @NotNull @Unmodifiable List<Glob> includes,
        @NotNull @Unmodifiable List<Glob> excludes) {

    /**
     * Validates and defensively copies the declaration.
     *
     * @throws NullPointerException if a component or list element is {@code null}
     * @throws IllegalArgumentException if {@code id} violates the source-root id grammar
     */
    @SuppressWarnings("RequireJavadocComplete")
    public SourceRoot {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(directory, "directory");
        RelativePathRule.requireValidRoot(id, "source root id");
        includes = List.copyOf(Objects.requireNonNull(includes, "includes"));
        excludes = List.copyOf(Objects.requireNonNull(excludes, "excludes"));
    }
}
