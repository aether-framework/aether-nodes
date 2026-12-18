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

package de.splatgames.aether.nodes.runtime.capability;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Stores explicit host authorities granted to one guest evaluation.
 *
 * <p>The default set is empty. Lookup uses exact {@link Class} identity, never assignability, so granting one
 * capability does not grant its parent or child interface implicitly. Types are exposed in binary-name order; equal
 * binary names from different class loaders retain grant order. Sets intentionally retain identity equality because
 * granted implementations need not have value semantics.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=grantCapability :
 * final CapabilitySet capabilities = CapabilitySet.builder()
 *         .grant(Greeter.class, (@NotNull final String name) -> "hello " + name)
 *         .build();
 * return capabilities.require(Greeter.class).greet("guest") + ", granted " + capabilities.types().size();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * A set is immutable and thread-safe. The granted objects remain owned by the embedder and retain their own
 * thread-safety contracts. A builder is mutable, reusable and confined to one thread at a time; each build is
 * independent.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Capability
 * @see CapabilityDeniedException
 */
public final class CapabilitySet {

    /**
     * Shared immutable set with no authorities.
     */
    @NotNull
    private static final CapabilitySet NONE = new CapabilitySet(new Class<?>[0], new Capability[0]);

    /**
     * Exact capability interface keys sorted by binary name.
     */
    @NotNull
    private final Class<?>[] types;

    /**
     * Capability implementations parallel to {@link #types}.
     */
    @NotNull
    private final Capability[] instances;

    /**
     * Unmodifiable typed view built once with the set.
     */
    @NotNull
    private final List<Class<? extends Capability>> typeView;

    /**
     * Creates an immutable set from owned sorted arrays.
     *
     * @param types exact interface keys
     * @param instances implementations parallel to the keys
     */
    private CapabilitySet(@NotNull final Class<?>[] types, @NotNull final Capability[] instances) {
        this.types = types;
        this.instances = instances;
        final List<Class<? extends Capability>> view = new ArrayList<>(types.length);
        for (int index = 0; index < types.length; index++) {
            view.add(asCapabilityType(types[index]));
        }
        this.typeView = List.copyOf(view);
    }

    /**
     * Returns the shared immutable set with no granted authorities.
     *
     * @return the shared empty set
     */
    @NotNull
    @Contract(pure = true)
    public static CapabilitySet none() {
        return NONE;
    }

    /**
     * Creates an empty mutable builder.
     *
     * @return a new independent builder
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Finds the implementation granted for an exact capability interface.
     *
     * @param <C> the authority type
     * @param type the exact capability sub-interface
     * @return the granted instance, or {@code null} when absent
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public <C extends Capability> C find(@NotNull final Class<C> type) {
        Objects.requireNonNull(type, "type");
        for (int index = 0; index < this.types.length; index++) {
            if (this.types[index] == type) {
                return type.cast(this.instances[index]);
            }
        }
        return null;
    }

    /**
     * Returns the implementation granted for an exact capability interface.
     *
     * @param <C> the authority type
     * @param type the exact capability sub-interface
     * @return the granted instance
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws CapabilityDeniedException if the interface was not granted
     */
    @NotNull
    public <C extends Capability> C require(@NotNull final Class<C> type) {
        Objects.requireNonNull(type, "type");
        final C found = this.find(type);
        if (found == null) {
            throw new CapabilityDeniedException(type);
        }
        return found;
    }

    /**
     * Reports whether an exact capability interface was granted.
     *
     * @param type the exact capability sub-interface
     * @return {@code true} when the set contains the interface identity
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @Contract(pure = true)
    public boolean has(@NotNull final Class<? extends Capability> type) {
        Objects.requireNonNull(type, "type");
        for (int index = 0; index < this.types.length; index++) {
            if (this.types[index] == type) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns granted interface types sorted by binary name.
     *
     * @return the unmodifiable deterministic type list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Class<? extends Capability>> types() {
        return this.typeView;
    }

    /**
     * Creates a mutable builder containing all current grants.
     *
     * @return a new independent builder
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public Builder toBuilder() {
        final Builder builder = new Builder();
        for (int index = 0; index < this.types.length; index++) {
            builder.types.add(asCapabilityType(this.types[index]));
            builder.instances.add(this.instances[index]);
        }
        return builder;
    }

    /**
     * Returns a bounded list of granted binary interface names.
     *
     * @return at most sixteen names followed by an omitted-count marker
     */
    @NotNull
    @Override
    public String toString() {
        final StringBuilder result = new StringBuilder("CapabilitySet[");
        final int shown = Math.min(16, this.types.length);
        for (int index = 0; index < shown; index++) {
            if (index > 0) {
                result.append(", ");
            }
            result.append(this.types[index].getName());
        }
        if (this.types.length > shown) {
            result.append(", ... ").append(this.types.length - shown).append(" more");
        }
        return result.append(']').toString();
    }

    /**
     * Narrows a class key after the builder has verified its marker-interface relation.
     *
     * @param type the verified capability interface
     * @return the same class with its capability bound restored
     */
    @NotNull
    @SuppressWarnings("unchecked")
    private static Class<? extends Capability> asCapabilityType(@NotNull final Class<?> type) {
        return (Class<? extends Capability>) type;
    }

    /**
     * Accumulates exact capability-interface grants before producing immutable sets.
     *
     * <p>Granting an existing interface again replaces its instance without changing insertion position. Revoking an
     * absent interface is a no-op. A builder is mutable and confined to one thread at a time.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see CapabilitySet#builder()
     */
    public static final class Builder {

        /**
         * Capability keys in first-grant order.
         */
        @NotNull
        private final List<Class<? extends Capability>> types = new ArrayList<>();

        /**
         * Capability values parallel to {@link #types}.
         */
        @NotNull
        private final List<Capability> instances = new ArrayList<>();

        /**
         * Creates an empty builder.
         */
        private Builder() {
        }

        /**
         * Grants or replaces one exact capability sub-interface.
         *
         * <p>The type must itself be an interface below {@link Capability}; granting the marker directly is rejected.
         * The instance must implement the exact supplied interface. Validation uses read-only class metadata only.
         *
         * @param <C> the authority type
         * @param type the exact capability sub-interface key
         * @param instance the implementation granted under that key
         * @return this builder
         * @throws NullPointerException if {@code type} or {@code instance} is {@code null}
         * @throws IllegalArgumentException if {@code type} is not a capability sub-interface or {@code instance} does
         *         not implement it
         */
        @NotNull
        @Contract(value = "_, _ -> this", mutates = "this")
        public <C extends Capability> Builder grant(@NotNull final Class<C> type, @NotNull final C instance) {
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(instance, "instance");
            if (!type.isInterface()) {
                throw new IllegalArgumentException("capability type must be an interface: " + type.getName());
            }
            if (type == Capability.class) {
                throw new IllegalArgumentException("capability type must be a sub-interface of Capability");
            }
            if (!Capability.class.isAssignableFrom(type)) {
                throw new IllegalArgumentException("capability type must extend Capability: " + type.getName());
            }
            if (!type.isInstance(instance)) {
                throw new IllegalArgumentException("instance does not implement " + type.getName());
            }
            for (int index = 0; index < this.types.size(); index++) {
                if (this.types.get(index) == type) {
                    this.instances.set(index, instance);
                    return this;
                }
            }
            this.types.add(type);
            this.instances.add(instance);
            return this;
        }

        /**
         * Revokes a grant under an exact capability interface.
         *
         * @param type the exact key to remove
         * @return this builder
         * @throws NullPointerException if {@code type} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder revoke(@NotNull final Class<? extends Capability> type) {
            Objects.requireNonNull(type, "type");
            for (int index = 0; index < this.types.size(); index++) {
                if (this.types.get(index) == type) {
                    this.types.remove(index);
                    this.instances.remove(index);
                    break;
                }
            }
            return this;
        }

        /**
         * Builds an independent immutable set sorted by interface binary name.
         *
         * <p>The sort is stable, so equal names from different class loaders retain grant order. Building an empty
         * builder returns a new empty set rather than the shared value from {@link CapabilitySet#none()}.
         *
         * @return a new immutable set
         */
        @NotNull
        @Contract(value = "-> new", pure = true)
        public CapabilitySet build() {
            final Class<?>[] sortedTypes = this.types.toArray(Class<?>[]::new);
            final Capability[] sortedInstances = this.instances.toArray(Capability[]::new);
            for (int index = 1; index < sortedTypes.length; index++) {
                final Class<?> type = sortedTypes[index];
                final Capability instance = sortedInstances[index];
                int target = index;
                while (target > 0 && sortedTypes[target - 1].getName().compareTo(type.getName()) > 0) {
                    sortedTypes[target] = sortedTypes[target - 1];
                    sortedInstances[target] = sortedInstances[target - 1];
                    target--;
                }
                sortedTypes[target] = type;
                sortedInstances[target] = instance;
            }
            return new CapabilitySet(
                    Arrays.copyOf(sortedTypes, sortedTypes.length),
                    Arrays.copyOf(sortedInstances, sortedInstances.length));
        }
    }
}
