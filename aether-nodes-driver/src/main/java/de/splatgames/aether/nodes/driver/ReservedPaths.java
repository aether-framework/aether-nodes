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

package de.splatgames.aether.nodes.driver;

import de.splatgames.aether.nodes.driver.cli.ParsedOptions;
import de.splatgames.aether.nodes.driver.cli.StandardOptions;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Resolves run-owned paths once and applies one exclusion rule to input scans and watch trees.
 *
 * <p>A reserved target is effective only when it lies strictly below the operand root. The target itself and all of its
 * descendants are excluded, preventing generated archives and metadata from becoming later inputs. Any relative path
 * segment named {@code .aether-nodes} is reserved independently of configured targets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ReservedPaths {

    /**
     * Configured output path, or null when the option set omits it.
     */
    @Nullable
    private final Path output;

    /**
     * Effective configured cache directory, or null when no usable spelling is available.
     */
    @Nullable
    private final Path cache;

    /**
     * Configured diagnostics file, or null when diagnostics use standard error.
     */
    @Nullable
    private final Path diagnostics;

    /**
     * Invocation-owned internal-error report directory.
     */
    @NotNull
    private final Path ice;

    /**
     * Stores resolved run-owned paths.
     *
     * @param output output path, or {@code null}
     * @param cache effective cache directory, or {@code null}
     * @param diagnostics diagnostics file, or {@code null}
     * @param ice internal-error report directory
     */
    private ReservedPaths(@Nullable final Path output,
            @Nullable final Path cache,
            @Nullable final Path diagnostics,
            @NotNull final Path ice) {
        this.output = output;
        this.cache = cache;
        this.diagnostics = diagnostics;
        this.ice = ice;
    }

    /**
     * Resolves all configured reserved paths against one invocation's working directory.
     *
     * @param options parsed run options
     * @param invocation invocation carrying working directory, environment, and report directory
     * @return immutable resolved reserved-path rule
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static ReservedPaths of(@NotNull final ParsedOptions options,
            @NotNull final DriverInvocation invocation) {
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(invocation, "invocation");
        final Path workingDirectory = invocation.workingDirectory();
        final Path output = options.optionSet().contains(StandardOptions.OUTPUT)
                ? resolve(workingDirectory, options.get(StandardOptions.OUTPUT))
                : null;
        final Path cache = cacheDirectory(options, invocation);
        final Path configuredDiagnostics = options.optionSet().contains(StandardOptions.DIAGNOSTICS_OUTPUT)
                ? options.find(StandardOptions.DIAGNOSTICS_OUTPUT)
                : null;
        final Path diagnostics = configuredDiagnostics == null
                ? null
                : resolve(workingDirectory, configuredDiagnostics);
        return new ReservedPaths(output, cache, diagnostics, invocation.iceReportDirectory());
    }

    /**
     * Tests whether one absolute normalized path is reserved beneath an absolute normalized operand root.
     *
     * @param root operand directory root
     * @param file candidate file or directory
     * @return whether the path has an internal metadata segment or lies at or below a run-owned target
     * @throws NullPointerException if an argument is {@code null}
     */
    boolean reserved(@NotNull final Path root, @NotNull final Path file) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(file, "file");
        if (file.startsWith(root)) {
            for (final Path segment : root.relativize(file)) {
                if (".aether-nodes".equals(segment.toString())) {
                    return true;
                }
            }
        }
        return atOrBelow(file, this.output, root)
                || atOrBelow(file, this.cache, root)
                || atOrBelow(file, this.diagnostics, root)
                || atOrBelow(file, this.ice, root);
    }

    /**
     * Resolves the effective standard-cache directory when it has a usable path spelling.
     *
     * @param options parsed run options
     * @param invocation invocation carrying environment and working directory
     * @return absolute normalized cache directory, or {@code null}
     */
    @Nullable
    private static Path cacheDirectory(@NotNull final ParsedOptions options,
            @NotNull final DriverInvocation invocation) {
        if (options.optionSet().contains(StandardOptions.CACHE_DIR)) {
            final Path configured = options.find(StandardOptions.CACHE_DIR);
            if (configured != null) {
                return resolve(invocation.workingDirectory(), configured);
            }
        }
        final String environment = invocation.environment().get("AETHER_NODES_CACHE");
        if (environment == null || environment.isEmpty()) {
            return null;
        }
        try {
            return resolve(invocation.workingDirectory(), Path.of(environment));
        } catch (final InvalidPathException _) {
            return null;
        }
    }

    /**
     * Tests whether a candidate is a configured reserved path or its descendant beneath one root.
     *
     * @param candidate absolute candidate path
     * @param reserved configured reserved path, or {@code null}
     * @param root absolute operand root
     * @return whether the effective reserved target contains the candidate
     */
    private static boolean atOrBelow(@NotNull final Path candidate,
            @Nullable final Path reserved,
            @NotNull final Path root) {
        return reserved != null && strictlyBelow(reserved, root) && candidate.startsWith(reserved);
    }

    /**
     * Tests normalized path ancestry without treating equality as descent.
     *
     * @param child possible descendant
     * @param parent possible ancestor
     * @return strict descendant relation
     */
    private static boolean strictlyBelow(@NotNull final Path child, @NotNull final Path parent) {
        return child.startsWith(parent) && !child.equals(parent);
    }

    /**
     * Resolves a potentially relative option path against an absolute working directory.
     *
     * @param workingDirectory absolute base directory
     * @param path configured path
     * @return absolute normalized path
     */
    @NotNull
    private static Path resolve(@NotNull final Path workingDirectory, @NotNull final Path path) {
        return (path.isAbsolute() ? path : workingDirectory.resolve(path)).normalize();
    }
}
