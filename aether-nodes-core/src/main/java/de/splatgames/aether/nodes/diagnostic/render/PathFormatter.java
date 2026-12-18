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

package de.splatgames.aether.nodes.diagnostic.render;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceUnit;
import java.nio.file.Path;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Formats a source unit's path-like name for a diagnostic location.
 *
 * <p>Implementations are both supplied to renderers and callable directly by users. A formatter performs no I/O. It
 * must return a non-null value; renderers reject a null result with a {@link NullPointerException} that identifies the
 * unit. Exceptions deliberately thrown by a user implementation propagate unchanged.
 *
 * <h2>Supplied formatters</h2>
 * {@link #unitName()} preserves the registered display name. {@link #relativeTo(Path)} uses a normalized file path only
 * when it lies under the normalized root and joins relative name elements with {@code /}; all unsupported resources
 * fall back to the unit name. Supplied formatters are immutable and thread-safe.
 *
 * <!-- @formatter:off -->
 * <p>{@snippet lang=java id=relativePaths :
 * final SourceMap sources = SourceMap.create();
 * final SourceUnit unit = sources.addRoot(SourceText.of("app.cfg", ""),
 *         ResourceId.file(Path.of("/project/src/app.cfg")));
 * final PathFormatter formatter = PathFormatter.relativeTo(Path.of("/project"));
 * return formatter.format(unit);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * A custom implementation must be thread-safe when a renderer containing it is shared between threads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ShortRenderer.Builder#pathFormatter(PathFormatter)
 * @see RawRenderer.Builder#pathFormatter(PathFormatter)
 */
@FunctionalInterface
public interface PathFormatter {

    /**
     * Formats one live source unit without performing I/O.
     *
     * @param unit the unit whose user-facing path is requested
     * @return a non-null path-like display string
     * @throws NullPointerException if {@code unit} is {@code null}
     */
    @NotNull
    String format(@NotNull final SourceUnit unit);

    /**
     * Returns the shared formatter that uses {@link SourceUnit#name()} exactly.
     *
     * @return the same immutable formatter instance on every call
     */
    @NotNull
    @Contract(pure = true)
    static PathFormatter unitName() {
        return PathFormatterSupport.UNIT_NAME;
    }

    /**
     * Creates a formatter relative to a file-system root.
     *
     * <p>A relative root is resolved against the working directory once, when the formatter is created.
     *
     * <p>A unit without a file resource, with an unrepresentable path, outside the root, on another file-system
     * provider or exactly at the root falls back to {@link SourceUnit#name()}. Relative output always uses {@code /}
     * regardless of platform. The operation uses only path arithmetic and performs no file-system I/O.
     *
     * @param root the directory-like path against which unit paths are relativized
     * @return a new immutable formatter storing the absolute, normalized root
     * @throws NullPointerException if {@code root} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static PathFormatter relativeTo(@NotNull final Path root) {
        final Path normalizedRoot = Objects.requireNonNull(root, "root").toAbsolutePath().normalize();
        return unit -> PathFormatterSupport.relative(normalizedRoot, unit);
    }
}

/**
 * Keeps supplied formatter implementation details out of the public functional interface.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PathFormatterSupport {

    /**
     * Shared immutable registered-unit-name formatter.
     */
    @NotNull
    static final PathFormatter UNIT_NAME = unit -> Objects.requireNonNull(unit, "unit").name();

    /**
     * Prevents construction of the formatter implementation holder.
     */
    private PathFormatterSupport() {
        throw new AssertionError("no instances");
    }

    /**
     * Formats one unit relative to a normalized root.
     *
     * @param root the absolute, normalized root path
     * @param unit the source unit to format
     * @return a slash-separated relative path or the unit name fallback
     * @throws NullPointerException if {@code unit} is {@code null}
     */
    @NotNull
    static String relative(@NotNull final Path root, @NotNull final SourceUnit unit) {
        Objects.requireNonNull(unit, "unit");
        final ResourceId resource = unit.resource();
        if (resource == null) {
            return unit.name();
        }
        final Path path = resource.toPath();
        if (path == null) {
            return unit.name();
        }
        final Path normalizedPath = path.toAbsolutePath().normalize();
        if (!normalizedPath.startsWith(root)) {
            return unit.name();
        }
        final Path relative = root.relativize(normalizedPath);
        if (relative.toString().isEmpty()) {
            return unit.name();
        }
        final StringBuilder result = new StringBuilder();
        for (final Path name : relative) {
            if (!result.isEmpty()) {
                result.append('/');
            }
            result.append(name);
        }
        return result.isEmpty() ? unit.name() : result.toString();
    }
}
