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

package de.splatgames.aether.nodes.testkit.internal;

import de.splatgames.aether.nodes.testkit.Expect;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.io.File;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Resolves module-relative paths and ordered Java source-root candidates.
 *
 * <p>Maven Surefire exposes the module directory as {@code basedir}; direct runs commonly provide only
 * {@code user.dir}. The candidate resolver keeps both conventions deterministic and de-duplicates paths without losing
 * the caller's order.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class BaseDirectory {

    /**
     * Name of the Maven Surefire module-base system property.
     */
    private static final String BASEDIR_PROPERTY = "basedir";

    /**
     * Name of the standard process-working-directory system property.
     */
    private static final String USER_DIR_PROPERTY = "user.dir";

    /**
     * Prevents utility-class instantiation.
     */
    private BaseDirectory() {
    }

    /**
     * Resolves the current module base directory from process properties.
     *
     * @return an absolute normalized base path
     * @throws IllegalStateException if the selected property is not a valid path
     * @see #resolve(String, String)
     */
    @NotNull
    public static Path current() {
        return resolve(System.getProperty(BASEDIR_PROPERTY), System.getProperty(USER_DIR_PROPERTY));
    }

    /**
     * Resolves the first non-blank path from the Maven base and working-directory values.
     *
     * <p>When both are absent or blank, the process default directory represented by an empty path is used.
     *
     * @param basedir the Maven module directory, or {@code null}
     * @param userDir the process working directory, or {@code null}
     * @return an absolute normalized base path
     * @throws IllegalStateException if the selected value is not a valid path
     */
    @NotNull
    public static Path resolve(@Nullable final String basedir, @Nullable final String userDir) {
        final String selected;
        if (basedir != null && !basedir.isBlank()) {
            selected = basedir;
        } else if (userDir != null && !userDir.isBlank()) {
            selected = userDir;
        } else {
            selected = "";
        }
        try {
            return Path.of(selected).toAbsolutePath().normalize();
        } catch (final InvalidPathException exception) {
            throw new IllegalStateException("invalid base directory " + selected, exception);
        }
    }

    /**
     * Returns source-root candidates configured for the current process.
     *
     * @return ordered, normalized and de-duplicated source-root paths
     * @throws IllegalStateException if any configured value is not a valid path
     * @see #sourceRootCandidates(String, String, String)
     */
    @NotNull
    public static @Unmodifiable List<Path> sourceRootCandidates() {
        return sourceRootCandidates(
                System.getProperty(Expect.SOURCE_ROOTS_PROPERTY),
                System.getProperty(BASEDIR_PROPERTY),
                System.getProperty(USER_DIR_PROPERTY));
    }

    /**
     * Builds source-root candidates in configured, Maven-default and working-directory-default order.
     *
     * <p>The configured value is a platform path-separator list. Blank entries are ignored, each entry is stripped, and
     * relative entries are resolved against {@link #resolve(String, String)}. A non-blank base or working directory
     * then contributes its {@code src/test/java} child. First occurrence wins when normalized paths repeat.
     *
     * @param configured path-separator-delimited explicit source roots, or {@code null}
     * @param basedir the Maven module directory, or {@code null}
     * @param userDir the process working directory, or {@code null}
     * @return ordered, normalized and de-duplicated source-root paths
     * @throws IllegalStateException if any configured value is not a valid path
     */
    @NotNull
    public static @Unmodifiable List<Path> sourceRootCandidates(@Nullable final String configured,
            @Nullable final String basedir,
            @Nullable final String userDir) {
        final Path base = resolve(basedir, userDir);
        final Set<Path> roots = new LinkedHashSet<>();
        if (configured != null) {
            addConfiguredRoots(configured, base, roots);
        }
        if (basedir != null && !basedir.isBlank()) {
            roots.add(pathOf(basedir, "base directory").toAbsolutePath().normalize().resolve("src/test/java"));
        }
        if (userDir != null && !userDir.isBlank()) {
            roots.add(pathOf(userDir, "user directory").toAbsolutePath().normalize().resolve("src/test/java"));
        }
        return List.copyOf(roots);
    }

    /**
     * Scans the configured path list without regular-expression splitting, preserving platform separator semantics.
     *
     * @param configured the raw path list
     * @param base the base for relative entries
     * @param roots the ordered destination set
     */
    private static void addConfiguredRoots(@NotNull final String configured,
            @NotNull final Path base,
            @NotNull final Set<Path> roots) {
        int start = 0;
        for (int index = 0; index <= configured.length(); index++) {
            if (index == configured.length() || configured.charAt(index) == File.pathSeparatorChar) {
                final String entry = configured.substring(start, index).strip();
                if (!entry.isEmpty()) {
                    final Path path = pathOf(entry, "source root");
                    roots.add((path.isAbsolute() ? path : base.resolve(path)).normalize());
                }
                start = index + 1;
            }
        }
    }

    /**
     * Converts one value while replacing platform-specific path exceptions with a stable configuration exception.
     *
     * @param value the path spelling
     * @param role the role named by the failure message
     * @return the parsed path
     * @throws IllegalStateException if {@code value} is not a valid path
     */
    @NotNull
    private static Path pathOf(@NotNull final String value, @NotNull final String role) {
        try {
            return Path.of(value);
        } catch (final InvalidPathException exception) {
            throw new IllegalStateException("invalid " + role + " " + value, exception);
        }
    }
}
