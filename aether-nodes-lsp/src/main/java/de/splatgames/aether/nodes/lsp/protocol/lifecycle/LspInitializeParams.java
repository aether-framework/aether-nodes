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

import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.ClientCapabilities;
import de.splatgames.aether.nodes.lsp.protocol.internal.Texts;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspWorkspaceFolder;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Carries the represented basis of the LSP {@code InitializeParams} structure.
 *
 * <p>{@code processId} and {@code rootUri} are required-but-nullable on the wire and are therefore always encoded,
 * including as JSON null. Missing inputs decode to the same Java-null values for compatibility. Raw
 * {@code initializationOptions} preserves a present JSON null but uses Java null for absence. Workspace-folder JSON
 * null and absence both become Java null, while an empty array stays an empty copied list. {@code workDoneToken} and
 * the deprecated {@code rootPath} are deliberately omitted. The raw capabilities object is wrapped with
 * {@link ClientCapabilities#of(JsonObject)} when queried.
 *
 * <h2>Thread safety and performance</h2>
 * Values are immutable and thread-safe. Lists are copied. Codec work is linear in the held raw JSON values and folder
 * count, and the description remains bounded.
 *
 * @param processId client process id, or {@code null}
 * @param clientInfo optional client identity
 * @param locale optional client locale
 * @param rootUri workspace root URI, or {@code null}
 * @param capabilities raw immutable client capabilities
 * @param initializationOptions optional raw initialization data; JSON null may be preserved
 * @param trace optional trace level
 * @param workspaceFolders optional copied workspace-folder list; empty and {@code null} remain distinct
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LspInitializeParams(@Nullable Integer processId,
        @Nullable LspClientInfo clientInfo,
        @Nullable String locale,
        @Nullable String rootUri,
        @NotNull JsonObject capabilities,
        @Nullable JsonValue initializationOptions,
        @Nullable LspTraceValue trace,
        @Nullable @Unmodifiable List<LspWorkspaceFolder> workspaceFolders) {

    /**
     * Codec for workspace-folder arrays with indexed failure paths.
     */
    @NotNull
    private static final JsonCodec<List<LspWorkspaceFolder>> FOLDERS = JsonCodecs.listOf(LspWorkspaceFolder.CODEC);

    /**
     * Codec for represented initialization members in protocol order.
     */
    @NotNull
    public static final JsonCodec<LspInitializeParams> CODEC =
            Wire.codec("LspInitializeParams", LspInitializeParams::encode, LspInitializeParams::decode);

    /**
     * Copies optional workspace folders and rejects a missing capabilities object or null folder element.
     *
     * @throws NullPointerException if {@code capabilities} or a workspace-folder element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspInitializeParams {
        Objects.requireNonNull(capabilities, "capabilities");
        if (workspaceFolders != null) {
            workspaceFolders = List.copyOf(workspaceFolders);
        }
    }

    /**
     * Encodes required-nullable and optional members with their distinct omission rules.
     *
     * @param value initialization parameters
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspInitializeParams value) {
        final JsonObject.Builder builder = JsonObject.builder();
        if (value.processId == null) {
            builder.put("processId", JsonNull.INSTANCE);
        } else {
            builder.put("processId", value.processId.longValue());
        }
        builder.putIfNotNull("clientInfo", value.clientInfo, LspClientInfo.CODEC)
                .putIfNotNull("locale", value.locale, JsonCodecs.STRING);
        if (value.rootUri == null) {
            builder.put("rootUri", JsonNull.INSTANCE);
        } else {
            builder.put("rootUri", value.rootUri);
        }
        return builder.put("capabilities", value.capabilities)
                .putIfNotNull("initializationOptions", value.initializationOptions, JsonCodecs.RAW)
                .putIfNotNull("trace", value.trace, LspTraceValue.CODEC)
                .putIfNotNull("workspaceFolders", value.workspaceFolders, FOLDERS)
                .build();
    }

    /**
     * Decodes represented initialization members while retaining raw JSON null where specified.
     *
     * @param json candidate JSON value
     * @return decoded initialization parameters
     */
    @NotNull
    private static LspInitializeParams decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspInitializeParams(
                JsonFields.find(object, "processId", JsonCodecs.INT),
                JsonFields.find(object, "clientInfo", LspClientInfo.CODEC),
                JsonFields.find(object, "locale", JsonCodecs.STRING),
                JsonFields.find(object, "rootUri", JsonCodecs.STRING),
                JsonFields.require(object, "capabilities", Wire.OBJECT_CODEC),
                JsonFields.find(object, "initializationOptions", JsonCodecs.RAW),
                JsonFields.find(object, "trace", LspTraceValue.CODEC),
                JsonFields.find(object, "workspaceFolders", FOLDERS));
    }

    /**
     * Compares every represented component while preserving raw JSON value semantics.
     *
     * @param other candidate value
     * @return {@code true} for component-wise equality
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof LspInitializeParams params
                && Objects.equals(this.processId, params.processId)
                && Objects.equals(this.clientInfo, params.clientInfo)
                && Objects.equals(this.locale, params.locale)
                && Objects.equals(this.rootUri, params.rootUri)
                && this.capabilities.equals(params.capabilities)
                && Objects.equals(this.initializationOptions, params.initializationOptions)
                && this.trace == params.trace
                && Objects.equals(this.workspaceFolders, params.workspaceFolders);
    }

    /**
     * Hashes every component without enum or JSON singleton identity.
     *
     * @return deterministic component hash
     */
    @Override
    public int hashCode() {
        int result = Objects.hashCode(this.processId);
        result = 31 * result + Objects.hashCode(this.clientInfo);
        result = 31 * result + Objects.hashCode(this.locale);
        result = 31 * result + Objects.hashCode(this.rootUri);
        result = 31 * result + this.capabilities.hashCode();
        result = 31 * result + Wire.hash(this.initializationOptions);
        result = 31 * result + (this.trace == null ? 0 : this.trace.ordinal());
        return 31 * result + Objects.hashCode(this.workspaceFolders);
    }

    /**
     * Renders raw values and peer-controlled strings through bounded representations.
     *
     * @return bounded initialization summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LspInitializeParams[processId=" + this.processId
                + ", clientInfo=" + this.clientInfo
                + ", locale=" + Texts.text(this.locale)
                + ", rootUri=" + Texts.text(this.rootUri)
                + ", capabilities=" + this.capabilities
                + ", initializationOptions=" + this.initializationOptions
                + ", trace=" + this.trace
                + ", workspaceFolders="
                + (this.workspaceFolders == null ? "null" : Texts.list(this.workspaceFolders)) + ']';
    }
}
