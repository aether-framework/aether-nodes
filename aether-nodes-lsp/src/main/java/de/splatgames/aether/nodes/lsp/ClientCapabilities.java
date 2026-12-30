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

import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonBoolean;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Queries the immutable raw client-capability object by exact LSP member paths.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=capabilityLookup :
 * final JsonObject raw = JsonFields.requireObject(Json.parse("""
 *         {"textDocument":{"hover":{"contentFormat":["plaintext","markdown"]}}}
 *         """));
 * final ClientCapabilities capabilities = ClientCapabilities.of(raw);
 * return capabilities.supports(ProtocolFeature.HOVER_MARKDOWN)
 *         + ":" + capabilities.flag("window.workDoneProgress");
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * A dotted path has one or more non-empty segments. Lookup returns Java {@code null} when a member is absent or an
 * intermediate value is not an object; a present JSON null remains a JSON value. Boolean flags are enabled only by the
 * JSON literal {@code true}, never by a truthy string or number. Feature checks use each feature's declared value
 * shape.
 *
 * <h2>Thread safety and performance</h2>
 * Values are immutable and thread-safe. Every lookup walks the path once without caching and costs O(path segments).
 * The raw object itself is immutable and may be shared.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProtocolFeature
 */
public final class ClientCapabilities {

    /**
     * Shared wrapper around the shared empty JSON object.
     */
    @NotNull
    private static final ClientCapabilities EMPTY = new ClientCapabilities(JsonObject.empty());

    /**
     * Immutable raw capability object.
     */
    @NotNull
    private final JsonObject raw;

    /**
     * Retains an already immutable capability object.
     *
     * @param raw the non-null raw capability object
     */
    private ClientCapabilities(@NotNull final JsonObject raw) {
        this.raw = raw;
    }

    /**
     * Wraps an immutable raw capability object without changing its members.
     *
     * @param capabilities the raw {@code ClientCapabilities} JSON object
     * @return a new query view
     * @throws NullPointerException if {@code capabilities} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static ClientCapabilities of(@NotNull final JsonObject capabilities) {
        return new ClientCapabilities(Objects.requireNonNull(capabilities, "capabilities"));
    }

    /**
     * Returns the shared empty capability view.
     *
     * @return an immutable view whose raw object has no members
     */
    @NotNull
    public static ClientCapabilities empty() {
        return EMPTY;
    }

    /**
     * Returns the immutable raw object exactly as supplied.
     *
     * @return the retained capability object
     */
    @NotNull
    @Contract(pure = true)
    public JsonObject raw() {
        return this.raw;
    }

    /**
     * Tests whether a path identifies the JSON boolean literal {@code true}.
     *
     * @param dottedPath one or more non-empty member names separated by dots
     * @return {@code true} only for {@link JsonBoolean#TRUE}
     * @throws NullPointerException if {@code dottedPath} is {@code null}
     * @throws IllegalArgumentException if the path is empty or contains an empty segment
     */
    public boolean flag(@NotNull final String dottedPath) {
        return this.find(dottedPath) == JsonBoolean.TRUE;
    }

    /**
     * Finds a capability value by walking object members.
     *
     * @param dottedPath one or more non-empty member names separated by dots
     * @return the final JSON value, including JSON null, or Java {@code null} when lookup cannot continue
     * @throws NullPointerException if {@code dottedPath} is {@code null}
     * @throws IllegalArgumentException if the path is empty or contains an empty segment
     */
    @Nullable
    public JsonValue find(@NotNull final String dottedPath) {
        validatePath(dottedPath);
        JsonObject object = this.raw;
        int start = 0;
        while (true) {
            final int separator = dottedPath.indexOf('.', start);
            final int end = separator < 0 ? dottedPath.length() : separator;
            final JsonValue value = object.find(dottedPath.substring(start, end));
            if (separator < 0 || value == null) {
                return value;
            }
            if (!(value instanceof JsonObject nested)) {
                return null;
            }
            object = nested;
            start = separator + 1;
        }
    }

    /**
     * Tests a declared optional protocol feature using its required JSON shape.
     *
     * @param feature the open-set feature declaration
     * @return {@code true} exactly when the raw capabilities enable the feature
     * @throws NullPointerException if {@code feature} is {@code null}
     */
    public boolean supports(@NotNull final ProtocolFeature feature) {
        Objects.requireNonNull(feature, "feature");
        return switch (feature.check()) {
            case FLAG -> this.flag(feature.path());
            case NON_EMPTY_VALUE_SET -> hasNonEmptyValueSet(this.find(feature.path()));
            case CONTAINS_MARKDOWN -> contains(this.find(feature.path()), "markdown");
            case CONTAINS_ADDITIONAL_TEXT_EDITS -> contains(this.find(feature.path()), "additionalTextEdits");
            case CONTAINS_EDIT -> contains(this.find(feature.path()), "edit");
            case CONTAINS_TOOLTIP -> contains(this.find(feature.path()), "tooltip");
        };
    }

    /**
     * Compares the complete raw capability object.
     *
     * @param other the candidate value
     * @return {@code true} when both raw objects are equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other
                || other instanceof ClientCapabilities capabilities && this.raw.equals(capabilities.raw);
    }

    /**
     * Returns the deterministic raw JSON object hash.
     *
     * @return the raw object's value hash
     */
    @Override
    public int hashCode() {
        return this.raw.hashCode();
    }

    /**
     * Returns a bounded raw-capability description.
     *
     * @return {@code ClientCapabilities} followed by bounded JSON object text
     */
    @NotNull
    @Override
    public String toString() {
        return "ClientCapabilities" + this.raw;
    }

    /**
     * Rejects every path form that would contain an empty member name.
     *
     * @param dottedPath the candidate path
     * @throws NullPointerException if {@code dottedPath} is {@code null}
     * @throws IllegalArgumentException if the path is empty or contains an empty segment
     */
    private static void validatePath(@NotNull final String dottedPath) {
        Objects.requireNonNull(dottedPath, "dottedPath");
        if (dottedPath.isEmpty()
                || dottedPath.charAt(0) == '.'
                || dottedPath.charAt(dottedPath.length() - 1) == '.'
                || dottedPath.contains("..")) {
            throw new IllegalArgumentException("invalid capability path: " + dottedPath);
        }
    }

    /**
     * Checks the diagnostic-tag option shape.
     *
     * @param value the optional capability value
     * @return {@code true} for an object containing a non-empty {@code valueSet} array
     */
    private static boolean hasNonEmptyValueSet(@Nullable final JsonValue value) {
        if (!(value instanceof JsonObject object)) {
            return false;
        }
        return object.find("valueSet") instanceof JsonArray array && !array.isEmpty();
    }

    /**
     * Checks for an array that names one exact string.
     *
     * @param value the optional capability value
     * @param expected the exact string to find
     * @return {@code true} for an array containing the string
     * @since 0.2.0
     */
    private static boolean contains(@Nullable final JsonValue value, @NotNull final String expected) {
        if (!(value instanceof JsonArray array)) {
            return false;
        }
        for (final JsonValue element : array.elements()) {
            if (element instanceof JsonString string && string.value().equals(expected)) {
                return true;
            }
        }
        return false;
    }
}
