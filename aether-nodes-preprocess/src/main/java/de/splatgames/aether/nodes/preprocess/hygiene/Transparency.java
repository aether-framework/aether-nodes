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

package de.splatgames.aether.nodes.preprocess.hygiene;

import de.splatgames.aether.nodes.source.hygiene.HygieneMode;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Describes how one expansion mark participates in syntax-context normalization.
 *
 * <p>The declaration order is closed forever and increases in opacity:
 * {@link #TRANSPARENT}, {@link #SEMI_OPAQUE}, then {@link #OPAQUE}.
 *
 * <h2>Thread safety</h2>
 * Enum constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ContextNormalization
 */
@ApiStatus.Experimental
public enum Transparency {

    /**
     * Resolves at the call site under every normalization.
     */
    TRANSPARENT,

    /**
     * Resolves at the definition site for semi-opaque namespaces and at the call site for opaque namespaces.
     */
    SEMI_OPAQUE,

    /**
     * Resolves at the definition site under every hygienic normalization.
     */
    OPAQUE;

    /**
     * Maps a source expansion mode to the corresponding mark transparency.
     *
     * <p>{@link HygieneMode#NONE} contributes no mark and maps to {@code null}.
     *
     * @param mode the source expansion mode
     * @return the corresponding transparency, or {@code null} when hygiene is disabled
     * @throws NullPointerException if {@code mode} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static Transparency of(@NotNull final HygieneMode mode) {
        Objects.requireNonNull(mode, "mode");
        return switch (mode) {
            case NONE -> null;
            case CALL_SITE -> TRANSPARENT;
            case MIXED_SITE -> SEMI_OPAQUE;
            case DEF_SITE -> OPAQUE;
        };
    }
}
