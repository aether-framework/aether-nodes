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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.hints.InlayHint;
import de.splatgames.aether.nodes.ide.hints.InlayHintKind;
import de.splatgames.aether.nodes.ide.navigation.Markup;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.ClientCapabilities;
import de.splatgames.aether.nodes.lsp.ProtocolFeature;
import de.splatgames.aether.nodes.lsp.convert.PositionConverter;
import de.splatgames.aether.nodes.lsp.protocol.hint.LspInlayHint;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspMarkupContent;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Converts inlay hints of the IDE layer to protocol hints that fit the capabilities of one client.
 *
 * <p>The data of a hint is wrapped together with the document and the text it was made for; {@link LazyTooltip} is
 * that shape. A client that cannot resolve a tooltip gets no data, because it would only carry it around.
 *
 * <p>The operations are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class InlayHintConversions {

    /**
     * Mask selecting every 1,024th unit of proportional work, as in {@link NavigationConversions}.
     */
    private static final int CANCELLATION_MASK = 1_023;

    /**
     * Prevents construction of the stateless conversion namespace.
     */
    private InlayHintConversions() {
        throw new AssertionError("no instances");
    }

    /**
     * Converts the hints of one document.
     *
     * <p>An offset between carriage return and line feed becomes the end of the line, because a client has no position
     * between the two.
     *
     * @param hints hints in display order
     * @param uri URI spelling of the client for the document
     * @param positions position converter of the text the hints were made for
     * @param client immutable client capabilities
     * @param cancellation cooperative cancellation token
     * @return immutable protocol hints in the same order
     * @throws NullPointerException if an argument is {@code null}
     * @throws IndexOutOfBoundsException if a hint lies outside the converter text
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    public static List<LspInlayHint> hints(@NotNull final List<InlayHint> hints, @NotNull final String uri,
                                           @NotNull final PositionConverter positions,
                                           @NotNull final ClientCapabilities client,
                                           @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(hints, "hints");
        Objects.requireNonNull(uri, "uri");
        Objects.requireNonNull(positions, "positions");
        Objects.requireNonNull(client, "client");
        Objects.requireNonNull(cancellation, "cancellation");
        final boolean lazy = client.supports(ProtocolFeature.INLAY_HINT_RESOLVE_TOOLTIP);
        final int hash = lazy ? positions.text().asString().hashCode() : 0;
        final List<LspInlayHint> result = new ArrayList<>(hints.size());
        for (int index = 0; index < hints.size(); index++) {
            if ((index & CANCELLATION_MASK) == 0) {
                cancellation.checkCancelled();
            }
            final InlayHint hint = hints.get(index);
            final String data = lazy ? hint.data() : null;
            result.add(new LspInlayHint(
                    positions.toPosition(hint.offset()),
                    hint.label(),
                    kind(hint.kind()),
                    hint.tooltip() == null ? null : tooltip(hint.tooltip(), client),
                    hint.hasPaddingBefore(),
                    hint.hasPaddingAfter(),
                    data == null ? null
                            : new LazyTooltip(uri, hash, positions.text().length(), data).encode()));
        }
        return List.copyOf(result);
    }

    /**
     * Converts a tooltip, as Markdown only for a client that reads it in hovers.
     *
     * <p>The protocol has no capability for the tooltips of hints.
     *
     * @param tooltip text of the language
     * @param client immutable client capabilities
     * @return converted tooltip
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static LspMarkupContent tooltip(@NotNull final Markup tooltip, @NotNull final ClientCapabilities client) {
        return NavigationConversions.markup(tooltip, client, ProtocolFeature.HOVER_MARKDOWN);
    }

    /**
     * Selects the protocol number of a kind.
     *
     * @param kind kind of the IDE layer
     * @return the number, or {@code null} for a kind that the protocol does not know
     */
    @Nullable
    private static Integer kind(@NotNull final InlayHintKind kind) {
        return switch (kind) {
            case TYPE -> LspInlayHint.TYPE;
            case PARAMETER -> LspInlayHint.PARAMETER;
            case OTHER -> null;
        };
    }

    /**
     * Holds what the server needs to compute the tooltip of a hint that the user points at.
     *
     * <p>The wire shape is {@code {"an":1,"uri":"file:///a","text":-7,"length":12,"data":"..."}}. Hash and length tell
     * whether the document still has the text the hint was made for, also after a restart of the server. Two texts can
     * agree in both and differ; the tooltip then belongs to another place, which does no harm.
     *
     * @param uri URI spelling of the client for the document
     * @param hash {@link String#hashCode()} of the text
     * @param length length of the text in UTF-16 units
     * @param data data of the inlay hint provider
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record LazyTooltip(@NotNull String uri, int hash, int length, @NotNull String data) {

        /**
         * Codec for the current shape of the object.
         */
        @NotNull
        private static final JsonCodec<LazyTooltip> CODEC =
                Wire.codec("LazyTooltip", LazyTooltip::encode, LazyTooltip::decode);

        /**
         * Rejects missing components.
         *
         * @throws NullPointerException if a reference component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        LazyTooltip {
            Objects.requireNonNull(uri, "uri");
            Objects.requireNonNull(data, "data");
        }

        /**
         * Reads the data of a hint.
         *
         * <p>A client may hand over hints of other servers and other versions, so every other shape means that the
         * hint does not belong to this server.
         *
         * @param hint raw inlay hint of the client
         * @return the data, or {@code null} when the hint has none of this shape
         * @throws NullPointerException if {@code hint} is {@code null}
         */
        @Nullable
        static LazyTooltip of(@NotNull final JsonObject hint) {
            Objects.requireNonNull(hint, "hint");
            try {
                return JsonFields.find(hint, "data", CODEC);
            } catch (final JsonDecodeException ignored) {
                return null;
            }
        }

        /**
         * Reports whether a text is the one the hint was made for.
         *
         * @param text current text of the document
         * @return whether hash and length agree
         * @throws NullPointerException if {@code text} is {@code null}
         */
        boolean isFor(@NotNull final SourceText text) {
            return text.length() == this.length && text.asString().hashCode() == this.hash;
        }

        /**
         * Encodes the version of the shape and the four components.
         *
         * @return JSON object
         */
        @NotNull
        private JsonValue encode() {
            return JsonObject.builder()
                    .put("an", 1)
                    .put("uri", this.uri)
                    .put("text", this.hash)
                    .put("length", this.length)
                    .put("data", this.data)
                    .build();
        }

        /**
         * Decodes the current shape.
         *
         * @param json candidate JSON value
         * @return decoded data
         * @throws JsonDecodeException if {@code json} has another shape or its data is longer than any hint's
         */
        @NotNull
        private static LazyTooltip decode(@NotNull final JsonValue json) {
            final JsonObject object = JsonFields.requireObject(json);
            Wire.requireIntIn(object, "an", 1, 1, "data version");
            final String data = JsonFields.require(object, "data", JsonCodecs.STRING);
            if (data.length() > InlayHint.MAX_DATA_LENGTH) {
                throw new JsonDecodeException("data is longer than any hint's: " + data.length());
            }
            return new LazyTooltip(
                    JsonFields.require(object, "uri", JsonCodecs.STRING),
                    JsonFields.require(object, "text", JsonCodecs.INT),
                    JsonFields.require(object, "length", JsonCodecs.INT),
                    data);
        }
    }
}
