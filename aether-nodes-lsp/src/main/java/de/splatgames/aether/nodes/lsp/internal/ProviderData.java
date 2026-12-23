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
package de.splatgames.aether.nodes.lsp.internal;

import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Holds the data of a language provider together with the document it belongs to, as an editor keeps it.
 *
 * <p>The editor sends back what it got with an item, an action or a hint. The object starts with
 * {@code {"an":1,"uri":"file:///a","data":"..."}}, and each feature adds the members it needs to tell whether the data
 * is still good. An editor may also hand over objects of other servers and of other versions, so every other shape is
 * refused.
 *
 * @param uri URI of the document as the client spelled it
 * @param value data of the provider
 * @author Erik Pförtner
 * @since 0.2.0
 */
record ProviderData(@NotNull String uri, @NotNull String value) {

    /**
     * Version of the shape, which marks an object as one of this server.
     */
    private static final int VERSION = 1;

    /**
     * Rejects missing parts.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    ProviderData {
        Objects.requireNonNull(uri, "uri");
        Objects.requireNonNull(value, "value");
    }

    /**
     * Starts the object that is sent to the editor.
     *
     * @return builder with the common members, to which a feature adds its own
     */
    @NotNull
    JsonObject.Builder encode() {
        return JsonObject.builder().put("an", VERSION).put("uri", this.uri).put("data", this.value);
    }

    /**
     * Reads the common members of an object that an editor sent back.
     *
     * @param object candidate object
     * @param longest greatest length of the data that a provider of this feature may use
     * @return the data and its document
     * @throws JsonDecodeException if {@code object} has another shape or longer data, so that it is not from here
     */
    @NotNull
    static ProviderData decode(@NotNull final JsonObject object, final int longest) {
        Wire.requireIntIn(object, "an", VERSION, VERSION, "data version");
        final String value = JsonFields.require(object, "data", JsonCodecs.STRING);
        if (value.length() > longest) {
            throw new JsonDecodeException("data is longer than any provider's: " + value.length());
        }
        return new ProviderData(JsonFields.require(object, "uri", JsonCodecs.STRING), value);
    }
}
