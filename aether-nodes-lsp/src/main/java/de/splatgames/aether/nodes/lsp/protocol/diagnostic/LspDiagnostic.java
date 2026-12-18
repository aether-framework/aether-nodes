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
package de.splatgames.aether.nodes.lsp.protocol.diagnostic;

import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import de.splatgames.aether.nodes.lsp.protocol.internal.Texts;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Represents the supported basis of an LSP {@code Diagnostic}.
 *
 * <p>Severity is optional and validates the closed range 1 error through 4 hint. A wire integer diagnostic code is
 * normalized to decimal text; encode always emits a string, so this conversion is intentionally lossy. Code-description
 * href is represented directly while retaining its nested wire object. LSP 3.18 markup-content messages are not
 * represented and therefore fail as non-string messages. Tags and related information are copied and omitted when
 * empty. Raw data preserves a present JSON null and is omitted for Java null. Unknown members are ignored.
 *
 * <h2>Thread safety and performance</h2>
 * Values are immutable and thread-safe. Codec and equality work are linear in lists and raw data; descriptions render
 * at most three list elements and bounded peer strings.
 *
 * @param range diagnostic range
 * @param severity optional closed diagnostic severity in {@code 1..4}
 * @param code optional normalized string code
 * @param codeDescriptionHref optional code-description URI text
 * @param source optional diagnostic source
 * @param message required plain-text message
 * @param tags copied closed diagnostic tags, each in {@code 1..2}
 * @param relatedInformation copied related diagnostic information
 * @param data optional raw data; a present JSON null may be retained
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LspDiagnostic(@NotNull LspRange range,
        @Nullable Integer severity,
        @Nullable String code,
        @Nullable String codeDescriptionHref,
        @Nullable String source,
        @NotNull String message,
        @NotNull @Unmodifiable List<Integer> tags,
        @NotNull @Unmodifiable List<LspRelatedInformation> relatedInformation,
        @Nullable JsonValue data) {

    /**
     * Codec for one closed diagnostic tag.
     */
    @NotNull
    private static final JsonCodec<Integer> TAG = Wire.codec(
            "DiagnosticTag", JsonCodecs.INT::encode, value -> Wire.intIn(value, 1, 2, "DiagnosticTag"));

    /**
     * Codec for ordered closed diagnostic tags.
     */
    @NotNull
    private static final JsonCodec<List<Integer>> TAGS = JsonCodecs.listOf(TAG);

    /**
     * Codec for ordered related-information values.
     */
    @NotNull
    private static final JsonCodec<List<LspRelatedInformation>> RELATED =
            JsonCodecs.listOf(LspRelatedInformation.CODEC);

    /**
     * Codec flattening the nested {@code codeDescription.href} object into one string component.
     */
    @NotNull
    private static final JsonCodec<String> CODE_DESCRIPTION = Wire.codec(
            "CodeDescription", LspDiagnostic::encodeCodeDescription, LspDiagnostic::decodeCodeDescription);

    /**
     * Codec for represented diagnostic members in protocol order.
     */
    @NotNull
    public static final JsonCodec<LspDiagnostic> CODEC =
            Wire.codec("LspDiagnostic", LspDiagnostic::encode, LspDiagnostic::decode);

    /**
     * Validates optional severity and tags, copies lists, and rejects missing required values or null elements.
     *
     * @throws NullPointerException if a required component or list element is {@code null}
     * @throws IllegalArgumentException if severity is outside {@code 1..4} or a tag is outside {@code 1..2}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LspDiagnostic {
        Objects.requireNonNull(range, "range");
        Objects.requireNonNull(message, "message");
        if (severity != null && (severity < 1 || severity > 4)) {
            throw new IllegalArgumentException("severity must be in [1, 4]: " + severity);
        }
        tags = List.copyOf(Objects.requireNonNull(tags, "tags"));
        for (final int tag : tags) {
            if (tag < 1 || tag > 2) {
                throw new IllegalArgumentException("tag must be in [1, 2]: " + tag);
            }
        }
        relatedInformation = List.copyOf(Objects.requireNonNull(relatedInformation, "relatedInformation"));
    }

    /**
     * Encodes represented diagnostic members and omits null or empty optional members.
     *
     * @param value diagnostic
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspDiagnostic value) {
        final JsonObject.Builder builder = JsonObject.builder()
                .put("range", value.range, LspRange.CODEC)
                .putIfNotNull("severity", value.severity, JsonCodecs.INT)
                .putIfNotNull("code", value.code, JsonCodecs.STRING)
                .putIfNotNull("codeDescription", value.codeDescriptionHref, CODE_DESCRIPTION)
                .putIfNotNull("source", value.source, JsonCodecs.STRING)
                .put("message", value.message);
        if (!value.tags.isEmpty()) {
            builder.put("tags", value.tags, TAGS);
        }
        if (!value.relatedInformation.isEmpty()) {
            builder.put("relatedInformation", value.relatedInformation, RELATED);
        }
        return builder.putIfNotNull("data", value.data, JsonCodecs.RAW).build();
    }

    /**
     * Decodes and validates every represented diagnostic member before construction.
     *
     * @param json candidate JSON value
     * @return decoded diagnostic
     */
    @NotNull
    private static LspDiagnostic decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return new LspDiagnostic(
                JsonFields.require(object, "range", LspRange.CODEC),
                Wire.findIntIn(object, "severity", 1, 4, "DiagnosticSeverity"),
                Wire.findIntegerOrString(object, "code"),
                JsonFields.find(object, "codeDescription", CODE_DESCRIPTION),
                JsonFields.find(object, "source", JsonCodecs.STRING),
                JsonFields.require(object, "message", JsonCodecs.STRING),
                JsonFields.findOr(object, "tags", TAGS, List.of()),
                JsonFields.findOr(object, "relatedInformation", RELATED, List.of()),
                JsonFields.find(object, "data", JsonCodecs.RAW));
    }

    /**
     * Encodes a flattened href under its required nested member.
     *
     * @param href URI text
     * @return code-description object
     */
    @NotNull
    private static JsonValue encodeCodeDescription(@NotNull final String href) {
        return JsonObject.builder().put("href", href).build();
    }

    /**
     * Decodes the required nested href string.
     *
     * @param json candidate code-description value
     * @return href URI text
     */
    @NotNull
    private static String decodeCodeDescription(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        return JsonFields.require(object, "href", JsonCodecs.STRING);
    }

    /**
     * Compares every represented component using raw JSON value semantics.
     *
     * @param other candidate value
     * @return {@code true} for component-wise equality
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof LspDiagnostic diagnostic
                && this.range.equals(diagnostic.range)
                && Objects.equals(this.severity, diagnostic.severity)
                && Objects.equals(this.code, diagnostic.code)
                && Objects.equals(this.codeDescriptionHref, diagnostic.codeDescriptionHref)
                && Objects.equals(this.source, diagnostic.source)
                && this.message.equals(diagnostic.message)
                && this.tags.equals(diagnostic.tags)
                && this.relatedInformation.equals(diagnostic.relatedInformation)
                && Objects.equals(this.data, diagnostic.data);
    }

    /**
     * Hashes every component without JSON enum singleton identity.
     *
     * @return deterministic component hash
     */
    @Override
    public int hashCode() {
        int result = this.range.hashCode();
        result = 31 * result + Objects.hashCode(this.severity);
        result = 31 * result + Objects.hashCode(this.code);
        result = 31 * result + Objects.hashCode(this.codeDescriptionHref);
        result = 31 * result + Objects.hashCode(this.source);
        result = 31 * result + this.message.hashCode();
        result = 31 * result + this.tags.hashCode();
        result = 31 * result + this.relatedInformation.hashCode();
        return 31 * result + Wire.hash(this.data);
    }

    /**
     * Renders bounded strings and at most three members of either list.
     *
     * @return bounded diagnostic summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LspDiagnostic[range=" + this.range
                + ", severity=" + this.severity
                + ", code=" + Texts.text(this.code)
                + ", codeDescriptionHref=" + Texts.text(this.codeDescriptionHref)
                + ", source=" + Texts.text(this.source)
                + ", message=" + Texts.text(this.message)
                + ", tags=" + Texts.list(this.tags)
                + ", relatedInformation=" + Texts.list(this.relatedInformation)
                + ", data=" + this.data + ']';
    }
}
