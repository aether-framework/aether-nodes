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

package de.splatgames.aether.nodes.kit.config.internal;

import de.splatgames.aether.nodes.kit.config.ConfigPath;
import de.splatgames.aether.nodes.kit.config.Definition;
import de.splatgames.aether.nodes.kit.config.ResolvedConfig;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

/**
 * Bridges schema validation to package-private resolved-configuration state without expanding the public lookup API.
 *
 * <p>{@link ResolvedConfig} installs the first accessor during class initialization. Installation is synchronized and
 * first-wins; reads use one volatile snapshot. A resolved configuration necessarily initializes that class before any
 * bridge operation can use it.
 *
 * <h2>Thread safety</h2>
 * Accessor publication and all operations reached through the accessor are thread-safe. Returned configurations and
 * definition lists retain the immutability of their source configuration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ResolvedConfig
 */
@ApiStatus.Internal
public final class ResolvedConfigAccess {

    /**
     * Accessor installed by the resolved-configuration class initializer.
     */
    private static volatile Accessor accessor;

    /**
     * Prevents construction of the internal bridge.
     */
    private ResolvedConfigAccess() {
        throw new AssertionError("no instances");
    }

    /**
     * Installs the first resolved-configuration accessor and ignores later installations.
     *
     * @param candidate the accessor candidate
     * @throws NullPointerException if {@code candidate} is {@code null}
     */
    public static synchronized void install(@NotNull final Accessor candidate) {
        Objects.requireNonNull(candidate, "candidate");
        if (ResolvedConfigAccess.accessor == null) {
            ResolvedConfigAccess.accessor = candidate;
        }
    }

    /**
     * Returns surviving table-marker definitions in flattening order.
     *
     * @param config the initialized resolved configuration
     * @return the immutable marker list
     * @throws NullPointerException if {@code config} is {@code null}
     * @throws IllegalStateException if the resolved-configuration class did not install its accessor
     */
    @NotNull
    public static @Unmodifiable List<Definition> markers(@NotNull final ResolvedConfig config) {
        Objects.requireNonNull(config, "config");
        return installed().markers(config);
    }

    /**
     * Retains resolved paths selected by a synchronous predicate.
     *
     * @param config the initialized resolved configuration
     * @param keep the predicate applied to every entry, marker, and clear path
     * @return a new immutable configuration containing selected state
     * @throws NullPointerException if {@code config} or {@code keep} is {@code null}
     * @throws IllegalStateException if the resolved-configuration class did not install its accessor
     */
    @NotNull
    public static ResolvedConfig retain(@NotNull final ResolvedConfig config,
            @NotNull final Predicate<? super ConfigPath> keep
    ) {
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(keep, "keep");
        return installed().retain(config, keep);
    }

    /**
     * Returns the published accessor or reports broken class initialization.
     *
     * @return the installed accessor
     * @throws IllegalStateException if no accessor has been installed
     */
    @NotNull
    private static Accessor installed() {
        final Accessor installed = ResolvedConfigAccess.accessor;
        if (installed == null) {
            throw new IllegalStateException("resolved configuration did not install its internal accessor");
        }
        return installed;
    }

    /**
     * Defines the package-private resolved-configuration operations required by schema validation.
     *
     * <p>The interface is implemented only by the resolved-configuration package and invoked only by configuration
     * internals.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Internal
    public interface Accessor {

        /**
         * Reads surviving table markers.
         *
         * @param config the resolved configuration
         * @return the immutable marker list
         */
        @NotNull
        @Unmodifiable
        List<Definition> markers(@NotNull final ResolvedConfig config);

        /**
         * Retains selected resolved paths.
         *
         * @param config the resolved configuration
         * @param keep the path predicate
         * @return a new immutable configuration
         */
        @NotNull
        ResolvedConfig retain(@NotNull final ResolvedConfig config,
                @NotNull final Predicate<? super ConfigPath> keep
        );
    }
}
