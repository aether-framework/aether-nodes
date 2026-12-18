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

package de.splatgames.aether.nodes.tree.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Describes how one runtime record class exposes and reconstructs its tree-bearing components.
 *
 * <p>Accessors and the canonical constructor are method handles created only through a caller-supplied
 * {@link MethodHandles.Lookup}. Slot order is record declaration order. Non-record classes have an atomic layout with
 * no handles. Layouts are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class RecordLayout {

    /**
     * Classifies how one record component participates in a record tree.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum SlotKind {

        /**
         * Holds at most one direct node value.
         */
        NODE,

        /**
         * Holds node occurrences among list elements.
         */
        LIST,

        /**
         * Holds at most one node inside an optional value.
         */
        OPTIONAL,

        /**
         * Holds node occurrences among array elements.
         */
        ARRAY,

        /**
         * Contributes shallow data and no children.
         */
        LEAF
    }

    /**
     * Describes one record component and its adapted accessor handle.
     *
     * @param name the declared component name
     * @param kind how the component contributes child occurrences
     * @param rawType the declared raw component type
     * @param elementType the resolved container element type, or {@code null} outside containers
     * @param accessor the accessor adapted to {@code (Object)Object}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Slot(@NotNull String name,
            @NotNull SlotKind kind,
            @NotNull Class<?> rawType,
            @Nullable Class<?> elementType,
            @NotNull MethodHandle accessor) {

        /**
         * Validates the non-null component metadata retained by a slot.
         *
         * @throws NullPointerException if {@code name}, {@code kind}, {@code rawType} or {@code accessor} is
         *         {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Slot {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(rawType, "rawType");
            Objects.requireNonNull(accessor, "accessor");
        }
    }

    /**
     * Runtime class represented by the layout.
     */
    @NotNull
    private final Class<?> type;

    /**
     * Record components in declaration order, empty for an atomic class.
     */
    @NotNull
    private final List<Slot> slots;

    /**
     * Canonical constructor adapted to {@code (Object[])Object}, absent for an atomic class.
     */
    @Nullable
    private final MethodHandle constructor;

    /**
     * Retains immutable layout data produced by a successful lookup.
     *
     * @param type the runtime class
     * @param slots the immutable component slots
     * @param constructor the adapted canonical constructor, or {@code null} for an atomic class
     */
    private RecordLayout(@NotNull final Class<?> type,
            @NotNull final List<Slot> slots,
            @Nullable final MethodHandle constructor) {
        this.type = type;
        this.slots = slots;
        this.constructor = constructor;
    }

    /**
     * Creates a layout using the first lookup that can access every required record member.
     *
     * <p>Configured leaf types take precedence over container and node classification. Raw and wildcard containers use
     * {@link Object} as their element type, so runtime node instances remain visible. Nested containers are leaves.
     *
     * @param type the runtime node class to describe
     * @param nodeType the common node type
     * @param leafTypes types whose assignable values never become children
     * @param lookups caller-supplied access capabilities tried in order
     * @return an immutable atomic or record layout
     * @throws NullPointerException if an argument or list element is {@code null}
     * @throws IllegalStateException if no lookup can access the record class and all of its required members, or its
     *         canonical constructor cannot be found
     */
    @NotNull
    public static RecordLayout of(@NotNull final Class<?> type,
            @NotNull final Class<?> nodeType,
            @NotNull final List<Class<?>> leafTypes,
            @NotNull final List<MethodHandles.Lookup> lookups) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(nodeType, "nodeType");
        Objects.requireNonNull(leafTypes, "leafTypes");
        Objects.requireNonNull(lookups, "lookups");
        validateElements(leafTypes, "leafTypes");
        validateElements(lookups, "lookups");
        if (!type.isRecord()) {
            return new RecordLayout(type, List.of(), null);
        }
        final RecordComponent[] components = type.getRecordComponents();
        final Class<?>[] rawTypes = new Class<?>[components.length];
        for (int index = 0; index < components.length; index++) {
            rawTypes[index] = components[index].getType();
        }
        for (final MethodHandles.Lookup lookup : lookups) {
            try {
                lookup.accessClass(type);
                final List<Slot> slots = slots(components, nodeType, leafTypes, lookup);
                final MethodHandle constructor = lookup.findConstructor(
                                type, MethodType.methodType(void.class, rawTypes))
                        .asType(MethodType.methodType(Object.class, rawTypes))
                        .asSpreader(Object[].class, rawTypes.length);
                return new RecordLayout(type, List.copyOf(slots), constructor);
            } catch (final IllegalAccessException ignored) {
                // The next caller-supplied lookup may have the required package or nest access.
            } catch (final NoSuchMethodException exception) {
                throw new IllegalStateException(
                        "record class " + type.getName() + " has no accessible canonical constructor", exception);
            }
        }
        final Package typePackage = type.getPackage();
        final String packageName = typePackage == null ? "" : typePackage.getName();
        throw new IllegalStateException("record class " + type.getName() + " in package " + packageName
                + " is not accessible from any supplied lookup; pass MethodHandles.lookup() from package "
                + packageName + " to RecordTrees.builder(...).lookup(...)");
    }

    /**
     * Returns the runtime class represented by the layout.
     *
     * @return the record or atomic class
     */
    @NotNull
    @Contract(pure = true)
    public Class<?> type() {
        return this.type;
    }

    /**
     * Reports whether the runtime class has no record component model.
     *
     * @return {@code true} for a non-record class
     */
    @Contract(pure = true)
    public boolean atomic() {
        return this.constructor == null;
    }

    /**
     * Returns record components in declaration order.
     *
     * @return an immutable slot list, empty for an atomic class
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<Slot> slots() {
        return this.slots;
    }

    /**
     * Invokes one adapted record accessor.
     *
     * @param slot a slot belonging to the layout
     * @param node the receiver record
     * @return the nullable component value, with primitive values boxed
     * @throws NullPointerException if {@code slot} or {@code node} is {@code null}
     * @throws RuntimeException if the accessor throws a runtime exception
     * @throws Error if the accessor throws an error
     * @throws IllegalStateException if an adapted accessor unexpectedly throws a checked exception
     */
    @Nullable
    public Object value(@NotNull final Slot slot, @NotNull final Object node) {
        Objects.requireNonNull(slot, "slot");
        Objects.requireNonNull(node, "node");
        try {
            return slot.accessor().invokeExact(node);
        } catch (final RuntimeException | Error failure) {
            throw failure;
        } catch (final Throwable failure) {
            throw new IllegalStateException(
                    "record accessor " + this.type.getName() + "." + slot.name()
                            + " unexpectedly threw a checked exception",
                    failure);
        }
    }

    /**
     * Invokes the adapted canonical record constructor with declaration-ordered component values.
     *
     * @param values the component values in slot order
     * @return a newly constructed record instance
     * @throws NullPointerException if {@code values} is {@code null}
     * @throws IllegalArgumentException if the value count differs from the component count
     * @throws IllegalStateException if the layout is atomic or the adapted constructor unexpectedly throws a checked
     *         exception
     * @throws RuntimeException if the canonical constructor throws a runtime exception
     * @throws Error if the canonical constructor throws an error
     */
    @NotNull
    public Object construct(@NotNull final Object[] values) {
        Objects.requireNonNull(values, "values");
        if (this.constructor == null) {
            throw new IllegalStateException("atomic class " + this.type.getName() + " has no record constructor");
        }
        if (values.length != this.slots.size()) {
            throw new IllegalArgumentException("record class " + this.type.getName() + " requires "
                    + this.slots.size() + " component values but received " + values.length);
        }
        try {
            return (Object) this.constructor.invokeExact(values);
        } catch (final RuntimeException | Error failure) {
            throw failure;
        } catch (final Throwable failure) {
            throw new IllegalStateException(
                    "canonical constructor of record class " + this.type.getName()
                            + " unexpectedly threw a checked exception",
                    failure);
        }
    }

    /**
     * Builds declaration-ordered slots with accessors adapted through one candidate lookup.
     *
     * @param components the record components
     * @param nodeType the common node type
     * @param leafTypes configured leaf classes
     * @param lookup the candidate access capability
     * @return mutable slots ready for an immutable snapshot
     * @throws IllegalAccessException if the lookup cannot unreflect an accessor
     */
    @NotNull
    private static List<Slot> slots(@NotNull final RecordComponent[] components,
            @NotNull final Class<?> nodeType,
            @NotNull final List<Class<?>> leafTypes,
            @NotNull final MethodHandles.Lookup lookup) throws IllegalAccessException {
        final List<Slot> result = new ArrayList<>(components.length);
        for (final RecordComponent component : components) {
            final Class<?> rawType = component.getType();
            final Class<?> genericElementType = elementType(component.getGenericType());
            final SlotKind kind = classify(rawType, genericElementType, nodeType, leafTypes);
            final MethodHandle accessor = lookup.unreflect(component.getAccessor())
                    .asType(MethodType.methodType(Object.class, Object.class));
            final Class<?> keptElementType = switch (kind) {
                case LIST, OPTIONAL -> genericElementType;
                case ARRAY -> rawType.getComponentType();
                case NODE, LEAF -> null;
            };
            result.add(new Slot(component.getName(), kind, rawType, keptElementType, accessor));
        }
        return result;
    }

    /**
     * Applies the ordered slot-classification rules to one component.
     *
     * @param rawType the declared raw component type
     * @param elementType the resolved element type when the component is a container
     * @param nodeType the common node type
     * @param leafTypes configured leaf classes
     * @return the first matching slot kind
     */
    @NotNull
    private static SlotKind classify(@NotNull final Class<?> rawType,
            @NotNull final Class<?> elementType,
            @NotNull final Class<?> nodeType,
            @NotNull final List<Class<?>> leafTypes) {
        if (rawType.isPrimitive() || isConfiguredLeaf(rawType, leafTypes)) {
            return SlotKind.LEAF;
        }
        if (List.class.isAssignableFrom(rawType) && canHoldNode(elementType, nodeType, leafTypes)) {
            return SlotKind.LIST;
        }
        if (Optional.class.isAssignableFrom(rawType) && canHoldNode(elementType, nodeType, leafTypes)) {
            return SlotKind.OPTIONAL;
        }
        if (rawType.isArray() && canHoldNode(rawType.getComponentType(), nodeType, leafTypes)) {
            return SlotKind.ARRAY;
        }
        if (canHoldNode(rawType, nodeType, leafTypes)) {
            return SlotKind.NODE;
        }
        return SlotKind.LEAF;
    }

    /**
     * Reports whether one declared value type can contain a direct node rather than a nested container.
     *
     * @param candidate the declared value or element type
     * @param nodeType the common node type
     * @param leafTypes configured leaf classes
     * @return {@code true} when runtime node instances can inhabit the type
     */
    private static boolean canHoldNode(@NotNull final Class<?> candidate,
            @NotNull final Class<?> nodeType,
            @NotNull final List<Class<?>> leafTypes) {
        return !candidate.isPrimitive()
                && !List.class.isAssignableFrom(candidate)
                && !Optional.class.isAssignableFrom(candidate)
                && !candidate.isArray()
                && !isConfiguredLeaf(candidate, leafTypes)
                && (nodeType.isAssignableFrom(candidate) || candidate.isAssignableFrom(nodeType));
    }

    /**
     * Reports whether instances of a type are covered by a configured leaf supertype.
     *
     * @param candidate the type being classified
     * @param leafTypes configured leaf classes
     * @return {@code true} when a configured leaf type is assignable from the candidate
     */
    private static boolean isConfiguredLeaf(@NotNull final Class<?> candidate,
            @NotNull final List<Class<?>> leafTypes) {
        for (final Class<?> leafType : leafTypes) {
            if (leafType.isAssignableFrom(candidate)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Resolves the first generic container argument to a conservative runtime class.
     *
     * @param genericType the component's generic type
     * @return a class usable for runtime compatibility checks
     */
    @NotNull
    private static Class<?> elementType(@NotNull final Type genericType) {
        if (!(genericType instanceof ParameterizedType parameterized)) {
            if (genericType instanceof Class<?> type && type.isArray()) {
                return type.getComponentType();
            }
            return Object.class;
        }
        final Type argument = parameterized.getActualTypeArguments()[0];
        return typeClass(argument);
    }

    /**
     * Converts one generic type shape to its first usable raw or upper-bound class.
     *
     * @param type the generic type shape
     * @return the resolved class, or {@link Object} when no class is available
     */
    @NotNull
    private static Class<?> typeClass(@NotNull final Type type) {
        if (type instanceof Class<?> value) {
            return value;
        }
        if (type instanceof ParameterizedType parameterized && parameterized.getRawType() instanceof Class<?> raw) {
            return raw;
        }
        if (type instanceof WildcardType wildcard) {
            final Type[] bounds = wildcard.getUpperBounds();
            return bounds.length == 0 ? Object.class : directClass(bounds[0]);
        }
        if (type instanceof TypeVariable<?> variable) {
            final Type[] bounds = variable.getBounds();
            return bounds.length == 0 ? Object.class : directClass(bounds[0]);
        }
        if (type instanceof GenericArrayType) {
            return Object.class;
        }
        return Object.class;
    }

    /**
     * Accepts only a direct class bound, keeping compound generic bounds conservative.
     *
     * @param type the candidate bound
     * @return the class bound, or {@link Object} for another generic shape
     */
    @NotNull
    private static Class<?> directClass(@NotNull final Type type) {
        return type instanceof Class<?> value ? value : Object.class;
    }

    /**
     * Rejects null elements before metadata processing begins.
     *
     * @param values the list to inspect
     * @param name the parameter name used in a failure
     * @throws NullPointerException if an element is {@code null}
     */
    private static void validateElements(@NotNull final List<?> values, @NotNull final String name) {
        for (int index = 0; index < values.size(); index++) {
            if (values.get(index) == null) {
                throw new NullPointerException(name + " contains null at index " + index);
            }
        }
    }
}
