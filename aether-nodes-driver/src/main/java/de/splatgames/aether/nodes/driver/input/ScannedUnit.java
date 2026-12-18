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

import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Associates one portable unit identity with the absolute file path found by a scan.
 *
 * <p>The path is the actual {@link Path} returned by the directory walk or resolved from an explicit operand; the
 * scanner never reconstructs it from potentially lossy file-name text. Values are immutable and thread-safe.
 *
 * @param id portable unit identity
 * @param path absolute path of the discovered regular file or file symbolic link
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ScannedUnit(@NotNull UnitId id, @NotNull Path path) {

    /**
     * Rejects null identity or path components.
     *
     * @throws NullPointerException if {@code id} or {@code path} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ScannedUnit {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(path, "path");
    }
}
