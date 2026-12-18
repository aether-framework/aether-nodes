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
package de.splatgames.aether.nodes.lsp.protocol.lifecycle;

import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Selects the closed LSP {@code TraceValues} or {@code TraceValue} wire enumeration.
 *
 * <p>Matching is exact and case-sensitive. Unknown strings fail decoding rather than becoming extension values because
 * the protocol enumeration does not support custom values. Constants and their codec are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum LspTraceValue {

    /**
     * Disables protocol tracing and uses wire text {@code off}.
     */
    OFF("off"),

    /**
     * Traces messages and uses wire text {@code messages}.
     */
    MESSAGES("messages"),

    /**
     * Traces messages with verbose details and uses wire text {@code verbose}.
     */
    VERBOSE("verbose");

    /**
     * Exact lower-case protocol spelling.
     */
    @NotNull
    private final String wire;

    /**
     * Retains one closed protocol spelling.
     *
     * @param wire exact wire value
     */
    LspTraceValue(@NotNull final String wire) {
        this.wire = wire;
    }

    /**
     * Codec for exact string values of the closed trace enumeration.
     */
    @NotNull
    public static final JsonCodec<LspTraceValue> CODEC =
            JsonCodecs.stringEnum(LspTraceValue.class, LspTraceValue::wire);

    /**
     * Returns the exact lower-case protocol spelling.
     *
     * @return {@code off}, {@code messages}, or {@code verbose}
     */
    @NotNull
    @Contract(pure = true)
    public String wire() {
        return this.wire;
    }
}
