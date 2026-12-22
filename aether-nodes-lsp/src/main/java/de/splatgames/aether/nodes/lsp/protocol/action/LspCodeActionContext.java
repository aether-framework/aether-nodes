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

package de.splatgames.aether.nodes.lsp.protocol.action;

import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.protocol.internal.Texts;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Describes what a client knows and wants when it asks for code actions.
 *
 * <p>The diagnostics are kept as raw objects. An answer refers to them by sending the same object back, and a client
 * may add members that a typed value would drop. A client gives no guarantee that the list is complete or up to date.
 *
 * <p>An absent {@code only} becomes an empty list, and an empty one is not written; both mean that every kind is
 * wanted. The trigger kind is {@link #INVOKED}, {@link #AUTOMATIC} or a later value that is kept as it came. Unknown
 * members are ignored. Values are immutable and thread-safe.
 *
 * @param diagnostics copied raw diagnostics the client shows at the range
 * @param only copied wanted action kinds, empty for all of them
 * @param triggerKind optional reason of the request
 * @author Erik Pförtner
 * @since 0.2.0
 */
public record LspCodeActionContext(@NotNull @Unmodifiable List<JsonObject> diagnostics,
        @NotNull @Unmodifiable List<String> only,
        @Nullable Integer triggerKind) {

    /**
     * Protocol trigger kind of a request by the user or by another program.
     */
    public static final int INVOKED = 1;

    /**
     * Protocol trigger kind of a request that the editor sent on its own, for example after the caret moved.
     */
    public static final int AUTOMATIC = 2;

    /**
     * Codec for raw diagnostics.
     */
    @NotNull
    private static final JsonCodec<List<JsonObject>> DIAGNOSTICS = JsonCodecs.listOf(Wire.OBJECT_CODEC);

    /**
     * Codec for wanted action kinds.
     */
    @NotNull
    private static final JsonCodec<List<String>> KINDS = JsonCodecs.listOf(JsonCodecs.STRING);

    /**
     * Codec for the required diagnostics and the optional filter and trigger.
     */
    @NotNull
    public static final JsonCodec<LspCodeActionContext> CODEC =
            Wire.codec("LspCodeActionContext", LspCodeActionContext::encode, LspCodeActionContext::decode);

    /**
     * Copies the lists.
     *
     * @throws NullPointerException if a list or an element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspCodeActionContext {
        diagnostics = List.copyOf(Objects.requireNonNull(diagnostics, "diagnostics"));
        only = List.copyOf(Objects.requireNonNull(only, "only"));
    }

    /**
     * Encodes the diagnostics and the present optional members in protocol order.
     *
     * @param value code action context
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspCodeActionContext value) {
        return JsonObject.builder()
                .put("diagnostics", value.diagnostics, DIAGNOSTICS)
                .putIfNotNull("only", value.only.isEmpty() ? null : value.only, KINDS)
                .putIfNotNull("triggerKind", value.triggerKind, JsonCodecs.INT)
                .build();
    }

    /**
     * Decodes the required diagnostics and the optional members.
     *
     * @param json candidate JSON value
     * @return decoded context
     */
    @NotNull
    private static LspCodeActionContext decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspCodeActionContext(
                JsonFields.require(object, "diagnostics", DIAGNOSTICS),
                JsonFields.findOr(object, "only", KINDS, List.of()),
                JsonFields.find(object, "triggerKind", JsonCodecs.INT));
    }

    /**
     * Renders the number of diagnostics, the filter and the trigger.
     *
     * @return bounded context summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LspCodeActionContext[diagnostics=" + this.diagnostics.size()
                + ", only=" + Texts.list(this.only.stream().limit(4).map(Texts::text).toList())
                + ", triggerKind=" + this.triggerKind + ']';
    }
}
