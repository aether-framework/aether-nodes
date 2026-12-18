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

package de.splatgames.aether.nodes.kit.config.schema;

import de.splatgames.aether.nodes.kit.config.internal.ValueText;
import de.splatgames.aether.nodes.kit.config.value.ConfigValue;
import de.splatgames.aether.nodes.kit.config.value.StringValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Adds one requirement, default, deprecation, or documentation attribute to a declared schema key.
 *
 * <p>Options are interpreted by {@link TableSchema.Builder#key(String, ValueType, KeyOption...)}. Each kind may occur
 * at
 * most once on a key. Required and default options may be combined; supplying the schema's defaults to a layered
 * configuration then satisfies the requirement. A deprecated option may omit its replacement path.
 *
 * <p>Instances are immutable and thread-safe. Equality retains object identity intentionally; callers inspect effective
 * options through {@link TableSchema} rather than comparing option objects.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TableSchema.Builder#key(String, ValueType, KeyOption...)
 */
public final class KeyOption {

    /**
     * Shared required-key marker.
     */
    @NotNull
    private static final KeyOption REQUIRED = new KeyOption(Kind.REQUIRED, null, null);

    /**
     * Option category used for duplicate detection.
     */
    @NotNull
    private final Kind kind;

    /**
     * Default value payload, or {@code null}.
     */
    @Nullable
    private final ConfigValue value;

    /**
     * Deprecation replacement or documentation payload, or {@code null}.
     */
    @Nullable
    private final String text;

    /**
     * Creates one internally validated option.
     *
     * @param kind option category
     * @param value optional value payload
     * @param text optional text payload
     */
    private KeyOption(@NotNull final Kind kind,
            @Nullable final ConfigValue value,
            @Nullable final String text
    ) {
        this.kind = kind;
        this.value = value;
        this.text = text;
    }

    /**
     * Marks a key as required in every static or present dynamic table instance.
     *
     * @return the shared required-key option
     */
    @NotNull
    @Contract(pure = true)
    public static KeyOption required() {
        return REQUIRED;
    }

    /**
     * Supplies a value that callers may add to layered configuration as a schema default.
     *
     * <p>The value is not type-checked until its resolved entry is validated. Schema validation never coerces or
     * rewrites it.
     *
     * @param value the immutable configuration value
     * @return a new default-value option
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static KeyOption defaultValue(@NotNull final ConfigValue value) {
        return new KeyOption(Kind.DEFAULT_VALUE, Objects.requireNonNull(value, "value"), null);
    }

    /**
     * Marks a key as deprecated and optionally names a replacement path for diagnostic help.
     *
     * @param replacementPath replacement path text, or {@code null} when no replacement is known
     * @return a new deprecation option
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static KeyOption deprecated(@Nullable final String replacementPath) {
        return new KeyOption(Kind.DEPRECATED, null, replacementPath);
    }

    /**
     * Associates user-facing documentation with a key.
     *
     * <p>Documentation is included as a note when a required key is absent and is available through
     * {@link TableSchema#documentation(String)} for tooling.
     *
     * @param text the documentation text, possibly empty
     * @return a new documentation option
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static KeyOption documentation(@NotNull final String text) {
        return new KeyOption(Kind.DOCUMENTATION, null, Objects.requireNonNull(text, "text"));
    }

    /**
     * Returns the internal category used while building a table schema.
     *
     * @return the option category
     */
    @NotNull
    Kind kind() {
        return this.kind;
    }

    /**
     * Returns the default-value payload.
     *
     * @return the value, or {@code null} for another option kind
     */
    @Nullable
    ConfigValue value() {
        return this.value;
    }

    /**
     * Returns the deprecation or documentation payload.
     *
     * @return the text, or {@code null} when absent or inapplicable
     */
    @Nullable
    String text() {
        return this.text;
    }

    /**
     * Returns a bounded one-line option description.
     *
     * <p>Values and text use the configuration value renderer, which quotes strings and keeps at most 40 original
     * UTF-16 units without cutting a surrogate pair.
     *
     * @return {@code required}, {@code defaultValue(...)}, {@code deprecated(...)}, or {@code documentation(...) }
     */
    @Override
    @NotNull
    public String toString() {
        return switch (this.kind) {
            case REQUIRED -> "required";
            case DEFAULT_VALUE -> "defaultValue(" + ValueText.describe(Objects.requireNonNull(this.value)) + ")";
            case DEPRECATED -> "deprecated(" + (this.text == null
                    ? "none" : ValueText.describe(StringValue.of(this.text))) + ")";
            case DOCUMENTATION -> "documentation("
                    + ValueText.describe(StringValue.of(Objects.requireNonNull(this.text))) + ")";
        };
    }

    /**
     * Enumerates option kinds whose uniqueness is enforced per key.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Kind {
        /**
         * Required-key marker.
         */
        REQUIRED,
        /**
         * Default-value payload.
         */
        DEFAULT_VALUE,
        /**
         * Deprecation metadata.
         */
        DEPRECATED,
        /**
         * User-facing documentation.
         */
        DOCUMENTATION
    }
}
