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
package de.splatgames.aether.nodes.lsp;

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.lsp.internal.ClientChannel;
import de.splatgames.aether.nodes.lsp.protocol.internal.Texts;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Describes the successfully decoded client initialization parameters supplied to an initialization hook.
 *
 * <p>Java {@code null} initialization options mean the member was absent; {@code JsonNull.INSTANCE} means the peer sent
 * JSON null. Workspace roots retain client order and exact URI spelling. Values are immutable and thread-safe.
 *
 * @param initializationOptions optional raw initialization options
 * @param workspaceRoots copied ordered workspace-root URIs
 * @param client immutable client capabilities
 * @param clientName optional client display name
 * @param clientVersion optional client version
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record InitializeContext(@Nullable JsonValue initializationOptions,
        @NotNull @Unmodifiable List<String> workspaceRoots,
        @NotNull ClientCapabilities client,
        @Nullable String clientName,
        @Nullable String clientVersion) {

    /**
     * Copies workspace roots and rejects missing required components.
     *
     * @throws NullPointerException if {@code workspaceRoots}, an element, or {@code client} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public InitializeContext {
        workspaceRoots = List.copyOf(Objects.requireNonNull(workspaceRoots, "workspaceRoots"));
        Objects.requireNonNull(client, "client");
    }

    /**
     * Compares all five components using JSON value equality.
     *
     * @param other candidate value
     * @return whether every component is equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof InitializeContext context
                && Objects.equals(this.initializationOptions, context.initializationOptions)
                && this.workspaceRoots.equals(context.workspaceRoots)
                && this.client.equals(context.client)
                && Objects.equals(this.clientName, context.clientName)
                && Objects.equals(this.clientVersion, context.clientVersion);
    }

    /**
     * Hashes all components deterministically, including enum-backed JSON values.
     *
     * @return deterministic component hash
     */
    @Override
    public int hashCode() {
        int hash = Wire.hash(this.initializationOptions);
        hash = 31 * hash + this.workspaceRoots.hashCode();
        hash = 31 * hash + this.client.hashCode();
        hash = 31 * hash + Objects.hashCode(this.clientName);
        return 31 * hash + Objects.hashCode(this.clientVersion);
    }

    /**
     * Returns a bounded component description.
     *
     * @return bounded initialization summary
     */
    @NotNull
    @Override
    public String toString() {
        final String options = this.initializationOptions == null
                ? "null" : Texts.text(Json.write(this.initializationOptions));
        return ClientChannel.bounded("InitializeContext[initializationOptions=" + options
                + ", workspaceRoots=" + Texts.list(this.workspaceRoots)
                + ", client=" + this.client
                + ", clientName=" + Texts.text(this.clientName)
                + ", clientVersion=" + Texts.text(this.clientVersion) + ']');
    }
}
