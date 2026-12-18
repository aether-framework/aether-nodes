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

package de.splatgames.aether.nodes.driver.internal;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.driver.DriverCodes;
import de.splatgames.aether.nodes.driver.input.UnitId;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Binds cache failures to locationless driver diagnostics.
 *
 * <p>The utility is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class CacheDiagnostics {

    /**
     * Prevents construction of the stateless diagnostic factory.
     */
    private CacheDiagnostics() {
    }

    /**
     * Reports a cache directory that could not be opened.
     *
     * @param path displayed cache path
     * @param reason concise path-free reason
     * @return {@code AN0853} warning diagnostic
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Diagnostic unusableCache(@NotNull final String path, @NotNull final String reason) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(reason, "reason");
        return Diagnostic.builder(
                DriverCodes.UNUSABLE_BUILD_CACHE,
                DriverCodes.UNUSABLE_BUILD_CACHE.template().bind(
                        Arg.path("path", path),
                        Arg.text("reason", reason))).build();
    }

    /**
     * Reports a cached unit result that failed validation.
     *
     * @param unit unit whose result was rejected
     * @param detail deterministic path-free corruption detail
     * @return {@code AN0854} warning diagnostic
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Diagnostic corruptResult(@NotNull final UnitId unit, @NotNull final String detail) {
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(detail, "detail");
        return Diagnostic.builder(
                DriverCodes.CORRUPT_CACHE_ENTRY,
                DriverCodes.CORRUPT_CACHE_ENTRY.template().bind(
                        Arg.path("unit", unit.toWire()),
                        Arg.text("detail", detail))).build();
    }
}
