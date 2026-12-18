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

package de.splatgames.aether.nodes.json.rpc;

import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Represents one structured JSON-RPC error object.
 *
 * <p>Every signed {@code int} is accepted as an application or protocol code. A Java-null {@code data} means the member
 * is absent, while a JSON null value means the member is present with {@code null}. Instances are immutable and
 * thread-safe.
 *
 * @param code the protocol or application error code
 * @param message the exact human-readable message
 * @param data optional structured error data, or {@code null} when absent
 * @author Erik Pförtner
 * @since 0.1.0
 * @see RpcErrorCodes
 */
public record RpcError(int code, @NotNull String message, @Nullable JsonValue data) {

    /**
     * Validates the required error message.
     *
     * @throws NullPointerException if {@code message} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public RpcError {
        Objects.requireNonNull(message, "message");
    }

    /**
     * Creates an error without a data member.
     *
     * @param code the protocol or application error code
     * @param message the exact human-readable message
     * @return a new error whose data member is absent
     * @throws NullPointerException if {@code message} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static RpcError of(final int code, @NotNull final String message) {
        return new RpcError(code, Objects.requireNonNull(message, "message"), null);
    }

    /**
     * Returns a bounded diagnostic representation that distinguishes absent data.
     *
     * @return the code, bounded quoted message, and optional bounded data
     */
    @NotNull
    @Override
    public String toString() {
        return "RpcError[code=" + this.code + ", message=" + new JsonString(this.message)
                + (this.data == null ? "" : ", data=" + this.data) + "]";
    }
}
