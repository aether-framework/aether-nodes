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

package de.splatgames.aether.nodes.driver.watch;

import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Describes one file-system change hint delivered by a {@link ChangeSource}.
 *
 * <p>A change is a hint rather than proof that file contents differ. Watch mode rescans affected trees and compares
 * content hashes before rebuilding. For {@link Kind#OVERFLOW}, {@link #path()} identifies the registered directory
 * whose individual events were lost.
 *
 * <p>Values are immutable and thread-safe.
 *
 * @param path absolute normalized path affected by the change
 * @param kind kind of observed change
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ChangeSource#poll(java.time.Duration)
 */
public record FileChange(@NotNull Path path, @NotNull Kind kind) {

    /**
     * Validates and normalizes a change hint.
     *
     * @param path absolute path affected by the change
     * @param kind kind of observed change
     * @throws NullPointerException if a component is {@code null}
     * @throws IllegalArgumentException if {@code path} is relative
     */
    public FileChange(@NotNull final Path path, @NotNull final Kind kind) {
        Objects.requireNonNull(path, "path");
        if (!path.isAbsolute()) {
            throw new IllegalArgumentException("change path must be absolute: " + path);
        }
        this.path = path.normalize();
        this.kind = Objects.requireNonNull(kind, "kind");
    }

    /**
     * Classifies a file-system change hint.
     *
     * <p>Additional constants may be added in later releases. A switch that must remain source-compatible needs a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Kind {

        /**
         * Indicates that a path appeared.
         */
        CREATED,

        /**
         * Indicates that a path's metadata or contents may have changed.
         */
        MODIFIED,

        /**
         * Indicates that a path disappeared.
         */
        DELETED,

        /**
         * Indicates that individual events for a registered directory were lost.
         */
        OVERFLOW
    }
}
