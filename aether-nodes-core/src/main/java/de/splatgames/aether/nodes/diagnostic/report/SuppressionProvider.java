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

package de.splatgames.aether.nodes.diagnostic.report;

import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import de.splatgames.aether.nodes.source.Span;
import java.util.Objects;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Resolves an optional source-local lint level for a diagnostic anchor.
 *
 * <p>The collector calls the provider only for lint codes that are not forbidden by policy. A locationless diagnostic
 * supplies a {@code null} anchor. Returning {@code null} means that no source-local level applies. Implementations must
 * be side-effect free and fast; calls are synchronous on the collector's thread. Implementations choose their own
 * thread-safety policy.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DiagnosticPolicy.Builder#suppressions(SuppressionProvider)
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface SuppressionProvider {

    /**
     * Finds the source-local level for one lint occurrence.
     *
     * @param lint a code whose {@link DiagnosticCode#lint()} is non-null
     * @param anchor the primary span, or {@code null} for a locationless diagnostic
     * @return the overriding level, or {@code null} when no source-local override applies
     * @throws NullPointerException if an implementation rejects a {@code null} {@code lint}
     */
    @Nullable
    LintLevel levelAt(@NotNull final DiagnosticCode lint, @Nullable final Span anchor);

    /**
     * Returns the shared provider that supplies no source-local overrides.
     *
     * @return the shared stateless provider
     */
    @NotNull
    @Contract(pure = true)
    static SuppressionProvider none() {
        return NoSuppressions.INSTANCE;
    }
}

/**
 * Holds the shared provider without publishing another implementation type.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class NoSuppressions {

    /**
     * Shared provider returning {@code null} for every lookup.
     */
    @NotNull
    static final SuppressionProvider INSTANCE = (lint, anchor) -> {
        Objects.requireNonNull(lint, "lint");
        return null;
    };

    /**
     * Prevents instances of the holder.
     */
    private NoSuppressions() {
    }
}
