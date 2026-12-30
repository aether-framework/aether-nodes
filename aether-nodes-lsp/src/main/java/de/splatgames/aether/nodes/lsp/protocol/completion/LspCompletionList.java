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
package de.splatgames.aether.nodes.lsp.protocol.completion;

import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Answers a completion request in the object form of LSP {@code CompletionList}.
 *
 * <p>The protocol also allows a plain array and {@code null}. Only the object form can say that the list is
 * incomplete, so this type represents nothing else and an array fails decoding. {@code itemDefaults} and
 * {@code applyKind} are not represented; they and other unknown members are ignored.
 *
 * <p>Values are immutable and thread-safe. Construction copies the ordered items.
 *
 * @param isIncomplete whether typing on has to ask the server again
 * @param items immutable proposals in the order of the server
 * @author Erik Pförtner
 * @since 0.2.0
 * @see LspCompletionParams
 */
public record LspCompletionList(boolean isIncomplete, @NotNull @Unmodifiable List<LspCompletionItem> items) {

    /**
     * Codec for an ordered item list.
     */
    @NotNull
    private static final JsonCodec<List<LspCompletionItem>> ITEMS = JsonCodecs.listOf(LspCompletionItem.CODEC);

    /**
     * Codec for the completeness flag and the items.
     */
    @NotNull
    public static final JsonCodec<LspCompletionList> CODEC =
            Wire.codec("LspCompletionList", LspCompletionList::encode, LspCompletionList::decode);

    /**
     * Copies the items.
     *
     * @throws NullPointerException if {@code items} or an item is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspCompletionList {
        items = List.copyOf(Objects.requireNonNull(items, "items"));
    }

    /**
     * Encodes the flag and the items in protocol order.
     *
     * @param value completion list
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspCompletionList value) {
        return JsonObject.builder()
                .put("isIncomplete", value.isIncomplete)
                .put("items", value.items, ITEMS)
                .build();
    }

    /**
     * Decodes the required flag and items.
     *
     * @param json candidate JSON value
     * @return decoded completion list
     */
    @NotNull
    private static LspCompletionList decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspCompletionList(
                JsonFields.require(object, "isIncomplete", JsonCodecs.BOOLEAN),
                JsonFields.require(object, "items", ITEMS));
    }

    /**
     * Reports the number of items instead of their texts.
     *
     * @return bounded list summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LspCompletionList[isIncomplete=" + this.isIncomplete + ", items=" + this.items.size() + ']';
    }
}
