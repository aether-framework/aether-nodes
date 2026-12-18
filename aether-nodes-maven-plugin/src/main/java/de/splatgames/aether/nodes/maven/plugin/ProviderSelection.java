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

package de.splatgames.aether.nodes.maven.plugin;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.driver.CompilerDriverProvider;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Represents the closed result of compiler-provider discovery.
 *
 * <p>A result either carries the selected provider or one locationless configuration diagnostic. Values are immutable
 * and thread-safe. The permitted set is frozen, so callers may use an exhaustive pattern switch.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProviderDiscovery#select(ClassLoader, String)
 */
@ApiStatus.Internal
public sealed interface ProviderSelection permits ProviderSelection.Selected, ProviderSelection.Problem {

    /**
     * Carries the one compiler provider selected for an execution.
     *
     * @param provider discovered provider whose language matched the configuration
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Internal
    record Selected(@NotNull CompilerDriverProvider provider) implements ProviderSelection {

        /**
         * Rejects a missing provider.
         *
         * @throws NullPointerException if {@code provider} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Selected {
            Objects.requireNonNull(provider, "provider");
        }
    }

    /**
     * Carries a locationless provider-selection diagnostic.
     *
     * <p>The diagnostic is {@code AN0875} when no provider exists, {@code AN0876} when several providers match, or
     * {@code AN0877} when no provider declares the configured language.
     *
     * @param diagnostic provider-selection error
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Internal
    record Problem(@NotNull Diagnostic diagnostic) implements ProviderSelection {

        /**
         * Rejects a missing diagnostic.
         *
         * @throws NullPointerException if {@code diagnostic} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Problem {
            Objects.requireNonNull(diagnostic, "diagnostic");
        }
    }
}
