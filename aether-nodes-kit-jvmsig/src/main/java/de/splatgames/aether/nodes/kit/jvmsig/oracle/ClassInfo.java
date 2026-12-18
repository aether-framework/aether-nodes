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

package de.splatgames.aether.nodes.kit.jvmsig.oracle;

import de.splatgames.aether.nodes.kit.jvmsig.internal.JvmNames;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Describes one class lookup result and the metadata required by JVM signature resolution.
 *
 * <p>The internal name is always retained, including for absent and unknown results. Metadata that cannot be known has
 * explicit sentinels: {@code null} for the class kind and outer name, {@link NestKind#UNKNOWN} for nesting, and
 * {@code -1} for the type-parameter count. Present values are created with a reusable {@link Builder}.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=classInfoBuilder :
 * final ClassInfo entry = ClassInfo.present("java/util/Map$Entry", ClassKind.INTERFACE)
 *         .nestKind(NestKind.STATIC_MEMBER)
 *         .outerInternalName("java/util/Map")
 *         .typeParameterCount(2)
 *         .build();
 * // entry.status()             -> LookupStatus.PRESENT
 * // entry.outerInternalName()  -> java/util/Map
 * // entry.typeParameterCount() -> 2
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * <p>Internal names consist of one or more non-empty slash-separated segments. Dots, descriptor delimiters, generic
 * signature delimiters, and empty path segments are rejected. Names are never normalized, so an internal name that
 * contains a dollar sign remains unchanged. Member nesting requires an outer internal name; top-level nesting forbids
 * one. A name is not required to start with its outer name because the JVM imposes no such requirement.
 *
 * <h2>Thread safety</h2>
 * <p>Instances are immutable and thread-safe. Builders are mutable, reusable, and confined to one thread. Every
 * {@link Builder#build()} call copies the builder state into an independent value.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ClassOracle
 * @see Builder
 */
public final class ClassInfo {

    /**
     * The requested slash-separated JVM internal name.
     */
    @NotNull
    private final String internalName;

    /**
     * How authoritatively the lookup answered.
     */
    @NotNull
    private final LookupStatus status;

    /**
     * The declaration kind, present only when the lookup succeeded.
     */
    @Nullable
    private final ClassKind kind;

    /**
     * The class nesting relation, or the explicit unknown sentinel.
     */
    @NotNull
    private final NestKind nestKind;

    /**
     * The enclosing class internal name when known.
     */
    @Nullable
    private final String outerInternalName;

    /**
     * Whether the class is an enum declaration rather than an enum constant body.
     */
    private final boolean enumType;

    /**
     * The number of formal type parameters, or {@code -1} when unknown.
     */
    private final int typeParameterCount;

    /**
     * Copies a complete, already validated value state.
     *
     * @param internalName the requested internal name
     * @param status the lookup status
     * @param kind the class kind, or {@code null}
     * @param nestKind the nesting relation
     * @param outerInternalName the outer internal name, or {@code null}
     * @param enumType whether the class is an enum declaration
     * @param typeParameterCount the formal parameter count, or {@code -1}
     */
    private ClassInfo(@NotNull final String internalName,
            @NotNull final LookupStatus status,
            @Nullable final ClassKind kind,
            @NotNull final NestKind nestKind,
            @Nullable final String outerInternalName,
            final boolean enumType,
            final int typeParameterCount) {
        this.internalName = internalName;
        this.status = status;
        this.kind = kind;
        this.nestKind = nestKind;
        this.outerInternalName = outerInternalName;
        this.enumType = enumType;
        this.typeParameterCount = typeParameterCount;
    }

    /**
     * Creates an authoritative result for a missing class.
     *
     * @param internalName the valid JVM internal name that was requested
     * @return a new absent value with all metadata set to unknown sentinels
     * @throws NullPointerException if {@code internalName} is {@code null}
     * @throws IllegalArgumentException if {@code internalName} is malformed
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    public static ClassInfo absent(@NotNull final String internalName) {
        final String checkedName = JvmNames.requireInternalName(
                Objects.requireNonNull(internalName, "internalName"), "class internal name");
        return new ClassInfo(checkedName, LookupStatus.ABSENT, null, NestKind.UNKNOWN, null, false, -1);
    }

    /**
     * Creates a result for a class whose existence or metadata could not be determined.
     *
     * @param internalName the valid JVM internal name that was requested
     * @return a new unknown value with all metadata set to unknown sentinels
     * @throws NullPointerException if {@code internalName} is {@code null}
     * @throws IllegalArgumentException if {@code internalName} is malformed
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    public static ClassInfo unknown(@NotNull final String internalName) {
        final String checkedName = JvmNames.requireInternalName(
                Objects.requireNonNull(internalName, "internalName"), "class internal name");
        return new ClassInfo(checkedName, LookupStatus.UNKNOWN, null, NestKind.UNKNOWN, null, false, -1);
    }

    /**
     * Starts a reusable builder for a class that exists.
     *
     * <p>The initial nesting kind is {@link NestKind#UNKNOWN}, the outer name is {@code null}, the enum flag is false,
     * and the type-parameter count is {@code -1}.
     *
     * @param internalName the valid JVM internal name of the class
     * @param kind whether the declaration is a class or interface
     * @return a fresh builder with unknown metadata defaults
     * @throws NullPointerException if {@code internalName} or {@code kind} is {@code null}
     * @throws IllegalArgumentException if {@code internalName} is malformed
     */
    @Contract(value = "_, _ -> new", pure = true)
    @CheckReturnValue
    @NotNull
    public static Builder present(@NotNull final String internalName, @NotNull final ClassKind kind) {
        return new Builder(
                JvmNames.requireInternalName(
                        Objects.requireNonNull(internalName, "internalName"), "class internal name"),
                Objects.requireNonNull(kind, "kind"));
    }

    /**
     * Returns the exact JVM internal name supplied for the lookup.
     *
     * @return the validated, unnormalized internal name
     */
    @Contract(pure = true)
    @NotNull
    public String internalName() {
        return this.internalName;
    }

    /**
     * Returns how authoritatively the lookup answered.
     *
     * @return {@link LookupStatus#PRESENT}, {@link LookupStatus#ABSENT}, or {@link LookupStatus#UNKNOWN}
     */
    @Contract(pure = true)
    @NotNull
    public LookupStatus status() {
        return this.status;
    }

    /**
     * Returns whether a present declaration is a class or interface.
     *
     * @return the declaration kind, or {@code null} when {@link #status()} is not {@link LookupStatus#PRESENT}
     */
    @Contract(pure = true)
    @Nullable
    public ClassKind kind() {
        return this.kind;
    }

    /**
     * Returns the class's nesting relation.
     *
     * @return the determined relation, or {@link NestKind#UNKNOWN} when it was not determined
     */
    @Contract(pure = true)
    @NotNull
    public NestKind nestKind() {
        return this.nestKind;
    }

    /**
     * Returns the enclosing class internal name when known.
     *
     * @return the validated outer name, or {@code null} for top-level or unknown enclosing classes
     */
    @Contract(pure = true)
    @Nullable
    public String outerInternalName() {
        return this.outerInternalName;
    }

    /**
     * Returns whether the described class is an enum declaration.
     *
     * <p>An enum constant body is not an enum declaration even though its class file can carry {@code ACC_ENUM}.
     *
     * @return {@code true} only for a present enum declaration
     */
    @Contract(pure = true)
    public boolean isEnum() {
        return this.enumType;
    }

    /**
     * Returns the number of formal class type parameters.
     *
     * @return the non-negative count, or {@code -1} when it could not be determined
     */
    @Contract(pure = true)
    public @Range(from = -1, to = Integer.MAX_VALUE) int typeParameterCount() {
        return this.typeParameterCount;
    }

    /**
     * Compares all seven value fields structurally.
     *
     * @param other the candidate value
     * @return {@code true} when both values contain identical lookup information
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof final ClassInfo info
                && this.enumType == info.enumType
                && this.typeParameterCount == info.typeParameterCount
                && this.internalName.equals(info.internalName)
                && this.status == info.status
                && this.kind == info.kind
                && this.nestKind == info.nestKind
                && Objects.equals(this.outerInternalName, info.outerInternalName);
    }

    /**
     * Returns a deterministic structural hash over all seven value fields.
     *
     * @return the structural value hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return Objects.hash(
                this.internalName,
                this.status,
                this.kind,
                this.nestKind,
                this.outerInternalName,
                this.enumType,
                this.typeParameterCount);
    }

    /**
     * Returns a bounded rendering of the lookup status and available metadata.
     *
     * @return a rendering that bounds each internal name to 256 UTF-16 code units
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String toString() {
        final StringBuilder result = new StringBuilder("ClassInfo[")
                .append(JvmNames.bounded(this.internalName))
                .append(' ')
                .append(this.status);
        if (this.status == LookupStatus.PRESENT) {
            result.append(' ').append(this.kind);
            if (this.enumType) {
                result.append(" enum");
            }
            result.append(' ').append(this.nestKind);
            if (this.outerInternalName != null) {
                result.append(" outer=").append(JvmNames.bounded(this.outerInternalName));
            }
            result.append(" typeParameters=");
            if (this.typeParameterCount < 0) {
                result.append("unknown");
            } else {
                result.append(this.typeParameterCount);
            }
        }
        return result.append(']').toString();
    }

    /**
     * Accumulates metadata for one present class.
     *
     * <h2>Thread safety</h2>
     * <p>The builder is mutable, reusable, and confined to one thread. Each build creates an immutable, thread-safe
     * {@link ClassInfo} value from the current state.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see ClassInfo#present(String, ClassKind)
     */
    public static final class Builder {

        /**
         * The validated internal name fixed when the builder is created.
         */
        @NotNull
        private final String internalName;

        /**
         * The declaration kind fixed when the builder is created.
         */
        @NotNull
        private final ClassKind kind;

        /**
         * The currently configured nesting relation.
         */
        @NotNull
        private NestKind nestKind = NestKind.UNKNOWN;

        /**
         * The currently configured enclosing class name.
         */
        @Nullable
        private String outerInternalName;

        /**
         * Whether the result describes an enum declaration.
         */
        private boolean enumType;

        /**
         * The current type-parameter count, or {@code -1}.
         */
        private int typeParameterCount = -1;

        /**
         * Creates a builder whose identity fields have already been validated.
         *
         * @param internalName the class internal name
         * @param kind the declaration kind
         */
        private Builder(@NotNull final String internalName, @NotNull final ClassKind kind) {
            this.internalName = internalName;
            this.kind = kind;
        }

        /**
         * Sets the nesting relation.
         *
         * @param nestKind the relation to record
         * @return the same builder
         * @throws NullPointerException if {@code nestKind} is {@code null}
         */
        @Contract("_ -> this")
        @NotNull
        public Builder nestKind(@NotNull final NestKind nestKind) {
            this.nestKind = Objects.requireNonNull(nestKind, "nestKind");
            return this;
        }

        /**
         * Sets or clears the enclosing class internal name.
         *
         * @param outerInternalName the valid outer class internal name, or {@code null} to clear it
         * @return the same builder
         * @throws IllegalArgumentException if a non-null {@code outerInternalName} is malformed
         */
        @Contract("_ -> this")
        @NotNull
        public Builder outerInternalName(@Nullable final String outerInternalName) {
            this.outerInternalName = outerInternalName == null
                    ? null
                    : JvmNames.requireInternalName(outerInternalName, "outer class internal name");
            return this;
        }

        /**
         * Sets whether the class is an enum declaration.
         *
         * @param enumType whether the declaration is an enum
         * @return the same builder
         */
        @Contract("_ -> this")
        @NotNull
        public Builder enumType(final boolean enumType) {
            this.enumType = enumType;
            return this;
        }

        /**
         * Sets the number of formal class type parameters.
         *
         * @param typeParameterCount a non-negative count, or {@code -1} when unknown
         * @return the same builder
         * @throws IllegalArgumentException if {@code typeParameterCount} is below {@code -1}
         */
        @Contract("_ -> this")
        @NotNull
        public Builder typeParameterCount(final int typeParameterCount) {
            if (typeParameterCount < -1) {
                throw new IllegalArgumentException(
                        "type parameter count must be -1 or non-negative: " + typeParameterCount);
            }
            this.typeParameterCount = typeParameterCount;
            return this;
        }

        /**
         * Validates the cross-field relations and creates an independent immutable value.
         *
         * @return a new present class description
         * @throws IllegalArgumentException if a top-level class has an outer name, a member class lacks one, or an
         *         interface is marked as an enum
         */
        @Contract("-> new")
        @CheckReturnValue
        @NotNull
        public ClassInfo build() {
            if (this.nestKind == NestKind.TOP_LEVEL && this.outerInternalName != null) {
                throw new IllegalArgumentException("a top-level class has no outer class: " + this.outerInternalName);
            }
            if ((this.nestKind == NestKind.STATIC_MEMBER || this.nestKind == NestKind.INNER_MEMBER)
                    && this.outerInternalName == null) {
                throw new IllegalArgumentException("a member class needs its outer class: " + this.internalName);
            }
            if (this.enumType && this.kind == ClassKind.INTERFACE) {
                throw new IllegalArgumentException("an enum is a class, not an interface: " + this.internalName);
            }
            return new ClassInfo(
                    this.internalName,
                    LookupStatus.PRESENT,
                    this.kind,
                    this.nestKind,
                    this.outerInternalName,
                    this.enumType,
                    this.typeParameterCount);
        }
    }
}
