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

package de.splatgames.aether.nodes.kit.jvmsig;

import de.splatgames.aether.nodes.diagnostic.DiagnosticException;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.source.SourceMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Signals fail-fast conversion of a signature result containing errors.
 *
 * <p>The inherited message renders the first diagnostic against the retained source map and summarizes additional
 * errors. The map is transient and becomes {@code null} after Java deserialization; diagnostics and the eager message
 * remain available.
 *
 * <h2>Thread safety</h2>
 * <p>The retained values are immutable. Exception instances are conventionally confined while being thrown.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SignatureResult#valueOrThrow()
 */
public final class InvalidSignatureException extends DiagnosticException {

    /**
     * Serialization id for the stable exception shape.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Matching source map, omitted from serialization.
     */
    @Nullable
    private final transient SourceMap sourceMap;

    /**
     * Creates an exception for one immutable diagnostic batch.
     *
     * @param diagnostics diagnostics containing at least one error or bug
     * @param sourceMap matching source lineage, or {@code null} when unavailable
     * @throws NullPointerException if {@code diagnostics} is {@code null}
     */
    public InvalidSignatureException(@NotNull final DiagnosticList diagnostics,
            @Nullable final SourceMap sourceMap) {
        super(Objects.requireNonNull(diagnostics, "diagnostics"), sourceMap);
        this.sourceMap = sourceMap;
    }

    /**
     * Returns the matching source map retained by the in-memory exception.
     *
     * @return the source map, or {@code null} when absent or after deserialization
     */
    @Nullable
    public SourceMap sourceMap() {
        return this.sourceMap;
    }
}
