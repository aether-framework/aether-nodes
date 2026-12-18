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

package de.splatgames.aether.nodes.kit.config;

import de.splatgames.aether.nodes.kit.config.value.ConfigValue;
import de.splatgames.aether.nodes.kit.config.value.NullValue;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Describes one ordered contribution to a layered configuration.
 *
 * <p>A freshly built definition has sequence {@code -1}; its normalized path and spelled path are then the same object.
 * A {@link LayeredConfig} assigns a non-negative sequence in insertion order and replaces {@link #path()} with the
 * normalized path while retaining {@link #spelledPath()} for messages. Definitions are ordered lexicographically by
 * priority, layer rank, and sequence. Greater order keys take precedence, and layer names do not participate.
 *
 * <p>A clear operation must carry {@link NullValue#INSTANCE}. An append may carry any value at construction time;
 * whether that value can be appended at a resolved leaf is a resolution concern rather than builder misuse.
 *
 * <p>The following compiled example builds one user-layer definition.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=configDefinition :
 * final Layer user = Layer.of("user", 10);
 * final Definition definition = Definition.builder(ConfigPath.of("server", "port"), IntegerValue.of(8080))
 *         .layer(user)
 *         .priority(Priority.of(5))
 *         .description("command line flag --port")
 *         .build();
 * // definition.operation() -> SET
 * // definition.sequence()  -> -1
 * }
 * <!-- @formatter:on -->
 *
 * <p>Definitions are immutable and thread-safe. Equality and hashing include all fields, including spelled path and
 * provenance sites. They are linear in the nested value size; text rendering delegates to the value's bounded container
 * rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Builder
 * @see Operation
 */
public final class Definition {

    /**
     * Deterministic replacement for the enum identity hash of {@link NullValue#INSTANCE}.
     */
    private static final int NULL_VALUE_HASH = 0x6E756C6C;

    /**
     * The active path, normalized after sequencing.
     */
    @NotNull
    private final ConfigPath path;

    /**
     * The path spelling supplied to the builder.
     */
    @NotNull
    private final ConfigPath spelledPath;

    /**
     * The contribution value.
     */
    @NotNull
    private final ConfigValue value;

    /**
     * The contribution operation.
     */
    @NotNull
    private final Operation operation;

    /**
     * The source layer.
     */
    @NotNull
    private final Layer layer;

    /**
     * The priority that forms the first order-key component.
     */
    @NotNull
    private final Priority priority;

    /**
     * The insertion sequence, or {@code -1} before sequencing.
     */
    private final long sequence;

    /**
     * The source site covering the complete definition, or {@code null}.
     */
    @Nullable
    private final Span site;

    /**
     * The source site covering the key, or {@code null}.
     */
    @Nullable
    private final Span keySite;

    /**
     * The source site covering the value, or {@code null}.
     */
    @Nullable
    private final Span valueSite;

    /**
     * The optional user-facing description.
     */
    @Nullable
    private final String description;

    /**
     * Caches the structural hash with zero as the uncomputed sentinel.
     *
     * <p>A benign race can only repeat deterministic work. A real zero hash is recomputed, so no volatile publication
     * is
     * required.
     */
    private int hash;

    /**
     * Creates an immutable definition from validated builder or sequencing state.
     *
     * @param path the active path
     * @param spelledPath the original spelled path
     * @param value the contribution value
     * @param operation the operation
     * @param layer the source layer
     * @param priority the definition priority
     * @param sequence the insertion sequence, or {@code -1}
     * @param site the complete definition site, or {@code null}
     * @param keySite the key site, or {@code null}
     * @param valueSite the value site, or {@code null}
     * @param description the optional description
     */
    private Definition(@NotNull final ConfigPath path,
            @NotNull final ConfigPath spelledPath,
            @NotNull final ConfigValue value,
            @NotNull final Operation operation,
            @NotNull final Layer layer,
            @NotNull final Priority priority,
            final long sequence,
            @Nullable final Span site,
            @Nullable final Span keySite,
            @Nullable final Span valueSite,
            @Nullable final String description
    ) {
        this.path = path;
        this.spelledPath = spelledPath;
        this.value = value;
        this.operation = operation;
        this.layer = layer;
        this.priority = priority;
        this.sequence = sequence;
        this.site = site;
        this.keySite = keySite;
        this.valueSite = valueSite;
        this.description = description;
    }

    /**
     * Starts a definition with set operation, default layer, normal priority, and no source metadata.
     *
     * @param path the verbatim spelled path
     * @param value the contribution value
     * @return a new single-thread-confined builder
     * @throws NullPointerException if {@code path} or {@code value} is {@code null}
     */
    @Contract(value = "_, _ -> new", pure = true)
    @NotNull
    public static Builder builder(@NotNull final ConfigPath path, @NotNull final ConfigValue value) {
        return new Builder(
                Objects.requireNonNull(path, "path"),
                Objects.requireNonNull(value, "value"));
    }

    /**
     * Returns the active path used for key identity.
     *
     * @return the spelled path before sequencing, then the normalized path
     */
    @Contract(pure = true)
    @NotNull
    public ConfigPath path() {
        return this.path;
    }

    /**
     * Returns the original path spelling supplied to the builder.
     *
     * @return the immutable spelled path, unchanged by sequencing
     */
    @Contract(pure = true)
    @NotNull
    public ConfigPath spelledPath() {
        return this.spelledPath;
    }

    /**
     * Returns the value contributed by the definition.
     *
     * @return the immutable configuration value
     */
    @Contract(pure = true)
    @NotNull
    public ConfigValue value() {
        return this.value;
    }

    /**
     * Returns how the definition contributes its value.
     *
     * @return the set, append, or clear operation
     */
    @Contract(pure = true)
    @NotNull
    public Operation operation() {
        return this.operation;
    }

    /**
     * Returns the named precedence layer.
     *
     * @return the source layer
     */
    @Contract(pure = true)
    @NotNull
    public Layer layer() {
        return this.layer;
    }

    /**
     * Returns the first component of the definition order key.
     *
     * @return the definition priority
     */
    @Contract(pure = true)
    @NotNull
    public Priority priority() {
        return this.priority;
    }

    /**
     * Returns the insertion sequence assigned by a layered configuration.
     *
     * @return {@code -1} before insertion, otherwise a non-negative sequence
     */
    @Contract(pure = true)
    public long sequence() {
        return this.sequence;
    }

    /**
     * Returns the source site covering the complete definition.
     *
     * @return the complete source site, or {@code null} when unavailable
     */
    @Contract(pure = true)
    @Nullable
    public Span site() {
        return this.site;
    }

    /**
     * Returns the source site covering the key spelling.
     *
     * @return the key source site, or {@code null} when unavailable
     */
    @Contract(pure = true)
    @Nullable
    public Span keySite() {
        return this.keySite;
    }

    /**
     * Returns the source site covering the value spelling.
     *
     * @return the value source site, or {@code null} when unavailable
     */
    @Contract(pure = true)
    @Nullable
    public Span valueSite() {
        return this.valueSite;
    }

    /**
     * Returns the optional user-facing description.
     *
     * @return the description, or {@code null} when none was supplied
     */
    @Contract(pure = true)
    @Nullable
    public String description() {
        return this.description;
    }

    /**
     * Compares the lexicographic order key {@code (priority, layer rank, sequence)}.
     *
     * <p>A greater result means this definition is later and takes precedence. Signed values are compared without
     * subtraction, so minimum and maximum ranks and sequences are ordered without overflow.
     *
     * @param other the definition to compare with
     * @return a negative value, zero, or a positive value as this order key is lower, equal, or greater
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @Contract(pure = true)
    public int compareOrder(@NotNull final Definition other) {
        Objects.requireNonNull(other, "other");
        final int priorityComparison = this.priority.compareTo(other.priority);
        if (priorityComparison != 0) {
            return priorityComparison;
        }
        final int rankComparison = Integer.compare(this.layer.rank(), other.layer.rank());
        return rankComparison != 0 ? rankComparison : Long.compare(this.sequence, other.sequence);
    }

    /**
     * Copies the definition with a normalized active path and assigned sequence.
     *
     * @param normalizedPath the normalized path with the same depth as the spelled path
     * @param sequence the non-negative insertion sequence
     * @return a new sequenced definition preserving every other field
     * @throws NullPointerException if {@code normalizedPath} is {@code null}
     * @throws IllegalArgumentException if {@code sequence} is negative or the path depth differs from the spelling
     */
    @Contract(value = "_, _ -> new", pure = true)
    @NotNull
    Definition sequenced(@NotNull final ConfigPath normalizedPath, final long sequence) {
        Objects.requireNonNull(normalizedPath, "normalizedPath");
        if (sequence < 0) {
            throw new IllegalArgumentException("definition sequence must be non-negative, got " + sequence);
        }
        if (normalizedPath.depth() != this.spelledPath.depth()) {
            throw new IllegalArgumentException(
                    "normalized path depth " + normalizedPath.depth()
                            + " differs from spelled path depth " + this.spelledPath.depth());
        }
        return new Definition(
                normalizedPath,
                this.spelledPath,
                this.value,
                this.operation,
                this.layer,
                this.priority,
                sequence,
                this.site,
                this.keySite,
                this.valueSite,
                this.description);
    }

    /**
     * Compares every definition field, including provenance metadata.
     *
     * @param other the candidate value
     * @return {@code true} when every field is equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof final Definition definition
                && this.sequence == definition.sequence
                && this.path.equals(definition.path)
                && this.spelledPath.equals(definition.spelledPath)
                && this.value.equals(definition.value)
                && this.operation == definition.operation
                && this.layer.equals(definition.layer)
                && this.priority.equals(definition.priority)
                && Objects.equals(this.site, definition.site)
                && Objects.equals(this.keySite, definition.keySite)
                && Objects.equals(this.valueSite, definition.valueSite)
                && Objects.equals(this.description, definition.description);
    }

    /**
     * Returns a cached hash over every field used by equality.
     *
     * @return the complete structural hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        int result = this.hash;
        if (result == 0) {
            result = 1;
            result = 31 * result + this.path.hashCode();
            result = 31 * result + this.spelledPath.hashCode();
            result = 31 * result + structuralValueHash(this.value);
            result = 31 * result + this.operation.ordinal();
            result = 31 * result + this.layer.hashCode();
            result = 31 * result + this.priority.hashCode();
            result = 31 * result + Long.hashCode(this.sequence);
            result = 31 * result + Objects.hashCode(this.site);
            result = 31 * result + Objects.hashCode(this.keySite);
            result = 31 * result + Objects.hashCode(this.valueSite);
            result = 31 * result + Objects.hashCode(this.description);
            this.hash = result;
        }
        return result;
    }

    /**
     * Returns the deterministic value hash used by definitions.
     *
     * <p>Configuration null is an enum whose inherited hash uses object identity, so definitions replace only that
     * component with the fixed structural value. Every other value type supplies a structural hash consistent with its
     * equality contract.
     *
     * @param value the non-null definition value
     * @return the deterministic structural value hash
     */
    @Contract(pure = true)
    private static int structuralValueHash(@NotNull final ConfigValue value) {
        return value == NullValue.INSTANCE ? NULL_VALUE_HASH : value.hashCode();
    }

    /**
     * Returns a concise rendering of the operation, path, value, layer, priority, and sequence.
     *
     * @return the deterministic definition text
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String toString() {
        final String assignment = this.operation == Operation.CLEAR ? "" : " = " + this.value;
        return "Definition[" + this.operation + " " + this.path + assignment
                + ", layer " + this.layer.name() + " (rank " + this.layer.rank() + ")"
                + ", priority " + this.priority + ", sequence " + this.sequence + "]";
    }

    /**
     * Accumulates optional metadata and ordering for one immutable definition.
     *
     * <p>A builder starts with {@link Operation#SET}, {@link Layer#DEFAULT}, and {@link Priority#NORMAL}. It is
     * confined
     * to one thread. Building repeatedly creates distinct equal definitions; later changes do not affect earlier
     * results.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see Definition
     */
    public static final class Builder {

        /**
         * The verbatim path retained as both active and spelled path before sequencing.
         */
        @NotNull
        private final ConfigPath path;

        /**
         * The contribution value.
         */
        @NotNull
        private final ConfigValue value;

        /**
         * The selected operation, initially set.
         */
        @NotNull
        private Operation operation = Operation.SET;

        /**
         * The selected source layer, initially the default layer.
         */
        @NotNull
        private Layer layer = Layer.DEFAULT;

        /**
         * The selected priority, initially normal zero.
         */
        @NotNull
        private Priority priority = Priority.NORMAL;

        /**
         * The optional complete definition site.
         */
        @Nullable
        private Span site;

        /**
         * The optional key site.
         */
        @Nullable
        private Span keySite;

        /**
         * The optional value site.
         */
        @Nullable
        private Span valueSite;

        /**
         * The optional user-facing description.
         */
        @Nullable
        private String description;

        /**
         * Creates a builder after the factory has validated its required fields.
         *
         * @param path the non-null spelled path
         * @param value the non-null contribution value
         */
        private Builder(@NotNull final ConfigPath path, @NotNull final ConfigValue value) {
            this.path = path;
            this.value = value;
        }

        /**
         * Selects the set, append, or clear operation.
         *
         * @param operation the operation to use
         * @return this builder
         * @throws NullPointerException if {@code operation} is {@code null}
         */
        @Contract("_ -> this")
        @NotNull
        public Builder operation(@NotNull final Operation operation) {
            this.operation = Objects.requireNonNull(operation, "operation");
            return this;
        }

        /**
         * Selects the source layer used by the order key.
         *
         * @param layer the layer to use
         * @return this builder
         * @throws NullPointerException if {@code layer} is {@code null}
         */
        @Contract("_ -> this")
        @NotNull
        public Builder layer(@NotNull final Layer layer) {
            this.layer = Objects.requireNonNull(layer, "layer");
            return this;
        }

        /**
         * Selects the priority used by the order key.
         *
         * @param priority the priority to use
         * @return this builder
         * @throws NullPointerException if {@code priority} is {@code null}
         */
        @Contract("_ -> this")
        @NotNull
        public Builder priority(@NotNull final Priority priority) {
            this.priority = Objects.requireNonNull(priority, "priority");
            return this;
        }

        /**
         * Sets or clears the source site covering the complete definition.
         *
         * @param site the complete definition site, or {@code null}
         * @return this builder
         */
        @Contract("_ -> this")
        @NotNull
        public Builder site(@Nullable final Span site) {
            this.site = site;
            return this;
        }

        /**
         * Sets or clears the source site covering the key spelling.
         *
         * @param keySite the key source site, or {@code null}
         * @return this builder
         */
        @Contract("_ -> this")
        @NotNull
        public Builder keySite(@Nullable final Span keySite) {
            this.keySite = keySite;
            return this;
        }

        /**
         * Sets or clears the source site covering the value spelling.
         *
         * @param valueSite the value source site, or {@code null}
         * @return this builder
         */
        @Contract("_ -> this")
        @NotNull
        public Builder valueSite(@Nullable final Span valueSite) {
            this.valueSite = valueSite;
            return this;
        }

        /**
         * Sets or clears the optional user-facing description.
         *
         * @param description the description, or {@code null}
         * @return this builder
         */
        @Contract("_ -> this")
        @NotNull
        public Builder description(@Nullable final String description) {
            this.description = description;
            return this;
        }

        /**
         * Creates a new unsequenced immutable definition from the current builder state.
         *
         * @return a new definition with sequence {@code -1}
         * @throws IllegalArgumentException if a clear operation does not carry {@link NullValue#INSTANCE}
         */
        @CheckReturnValue
        @Contract("-> new")
        @NotNull
        public Definition build() {
            if (this.operation == Operation.CLEAR && this.value != NullValue.INSTANCE) {
                throw new IllegalArgumentException(
                        "a CLEAR definition carries NullValue.INSTANCE, got " + this.value.typeName());
            }
            return new Definition(
                    this.path,
                    this.path,
                    this.value,
                    this.operation,
                    this.layer,
                    this.priority,
                    -1,
                    this.site,
                    this.keySite,
                    this.valueSite,
                    this.description);
        }
    }
}
