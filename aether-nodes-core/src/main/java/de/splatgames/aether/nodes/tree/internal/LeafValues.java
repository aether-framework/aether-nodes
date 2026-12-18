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
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Supplies matching rendering, equality and hashing rules for non-child record values.
 *
 * <p>Arrays are handled by value, including acyclic nested object arrays, rather than by their identity-based inherited
 * methods. Enum values use their stable constant names. The operations are stateless and thread-safe.
 *
 * <p>Rendering and hashing are deterministic for {@code null}, strings, characters, enum values, boxed primitives,
 * records and arrays composed from those values. A leaf type that inherits {@link Object#toString()} or
 * {@link Object#hashCode()} carries that type's identity-dependent behaviour into a dump or hash.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class LeafValues {

    /**
     * Prevents instantiation of the stateless operation container.
     *
     * @throws AssertionError always
     */
    private LeafValues() {
        throw new AssertionError("no instances");
    }

    /**
     * Appends one deterministic leaf representation where the supported value kinds permit it.
     *
     * @param out the destination builder
     * @param value the nullable leaf value
     * @throws NullPointerException if {@code out} is {@code null}
     * @throws IllegalStateException if an object array contains itself through nested object arrays
     */
    public static void append(@NotNull final StringBuilder out, @Nullable final Object value) {
        Objects.requireNonNull(out, "out");
        if (value != null && value.getClass().isArray()) {
            appendArray(out, value);
        } else {
            appendNonArray(out, value);
        }
    }

    /**
     * Computes a value-based hash matching {@link #equal(Object, Object)} for supported leaf kinds.
     *
     * @param value the nullable leaf value
     * @return the leaf hash, with zero for {@code null}
     * @throws IllegalStateException if an object array contains itself through nested object arrays
     */
    public static int hash(@Nullable final Object value) {
        return value instanceof Object[] values ? hashObjectArray(values) : shallowHash(value);
    }

    /**
     * Compares nullable leaf values deeply so every Java array kind has value semantics.
     *
     * @param first the first nullable value
     * @param second the second nullable value
     * @return {@code true} when the values are deeply equal
     * @throws IllegalStateException if either non-identical object array contains itself through nested object arrays
     */
    public static boolean equal(@Nullable final Object first, @Nullable final Object second) {
        if (sameIdentity(first, second)) {
            return true;
        }
        if (first instanceof Object[] firstArray && second instanceof Object[] secondArray) {
            return equalObjectArrays(firstArray, secondArray);
        }
        return shallowEqual(first, second);
    }

    /**
     * Appends a non-array value using the established scalar rendering rules.
     *
     * @param out the destination builder
     * @param value the nullable non-array value
     */
    private static void appendNonArray(@NotNull final StringBuilder out, @Nullable final Object value) {
        if (value == null) {
            out.append("null");
        } else if (value instanceof String string) {
            StringEscapes.appendQuoted(out, string);
        } else if (value instanceof Character character) {
            out.append('\'');
            if (character == '\'') {
                out.append("\\'");
            } else {
                StringEscapes.appendEscaped(out, String.valueOf(character));
            }
            out.append('\'');
        } else if (value instanceof Enum<?> enumValue) {
            out.append(enumValue.name());
        } else {
            out.append(String.valueOf(value));
        }
    }

    /**
     * Appends an array of any component kind without exposing its identity hash.
     *
     * @param out the destination builder
     * @param array the array value
     * @throws IllegalStateException if an object array contains itself through nested object arrays
     */
    private static void appendArray(@NotNull final StringBuilder out, @NotNull final Object array) {
        final List<ArrayAppendFrame> frames = new ArrayList<>();
        final IdentityTable active = new IdentityTable(0);
        enterArray(active, array);
        out.append('[');
        frames.add(new ArrayAppendFrame(array));
        while (!frames.isEmpty()) {
            final ArrayAppendFrame frame = frames.getLast();
            if (frame.index == Array.getLength(frame.array)) {
                out.append(']');
                leaveArray(active, frame.array);
                frames.removeLast();
                continue;
            }
            if (frame.index > 0) {
                out.append(", ");
            }
            final Object element = Array.get(frame.array, frame.index);
            frame.index++;
            if (element != null && element.getClass().isArray()) {
                enterArray(active, element);
                out.append('[');
                frames.add(new ArrayAppendFrame(element));
            } else {
                appendNonArray(out, element);
            }
        }
    }

    /**
     * Computes one non-object-array value's hash under the leaf contract.
     *
     * @param value the nullable non-object-array value
     * @return the matching shallow hash
     */
    private static int shallowHash(@Nullable final Object value) {
        if (value == null) {
            return 0;
        }
        if (value instanceof Enum<?> enumValue) {
            return enumValue.name().hashCode();
        }
        if (value instanceof boolean[] values) {
            return Arrays.hashCode(values);
        }
        if (value instanceof byte[] values) {
            return Arrays.hashCode(values);
        }
        if (value instanceof char[] values) {
            return Arrays.hashCode(values);
        }
        if (value instanceof short[] values) {
            return Arrays.hashCode(values);
        }
        if (value instanceof int[] values) {
            return Arrays.hashCode(values);
        }
        if (value instanceof long[] values) {
            return Arrays.hashCode(values);
        }
        if (value instanceof float[] values) {
            return Arrays.hashCode(values);
        }
        if (value instanceof double[] values) {
            return Arrays.hashCode(values);
        }
        return value.hashCode();
    }

    /**
     * Folds nested object arrays in postorder without consuming the Java call stack.
     *
     * @param root the outer object array
     * @return its value-based hash
     * @throws IllegalStateException if an object array contains itself through nested object arrays
     */
    private static int hashObjectArray(@NotNull final Object[] root) {
        final List<ArrayHashFrame> frames = new ArrayList<>();
        final IdentityTable active = new IdentityTable(0);
        enterArray(active, root);
        frames.add(new ArrayHashFrame(root));
        while (true) {
            final ArrayHashFrame frame = frames.getLast();
            if (frame.index < frame.values.length) {
                final Object element = frame.values[frame.index];
                frame.index++;
                if (element instanceof Object[] array) {
                    enterArray(active, array);
                    frames.add(new ArrayHashFrame(array));
                } else {
                    frame.hash = 31 * frame.hash + shallowHash(element);
                }
                continue;
            }
            final int result = frame.hash;
            leaveArray(active, frame.values);
            frames.removeLast();
            if (frames.isEmpty()) {
                return result;
            }
            final ArrayHashFrame parent = frames.getLast();
            parent.hash = 31 * parent.hash + result;
        }
    }

    /**
     * Compares nested object arrays through an explicit frame stack.
     *
     * @param first the first outer object array
     * @param second the second outer object array
     * @return {@code true} when every corresponding element agrees
     * @throws IllegalStateException if either object-array graph contains a cycle
     */
    private static boolean equalObjectArrays(@NotNull final Object[] first, @NotNull final Object[] second) {
        if (first.length != second.length) {
            return false;
        }
        final List<ArrayEqualityFrame> frames = new ArrayList<>();
        final IdentityTable activeFirst = new IdentityTable(0);
        final IdentityTable activeSecond = new IdentityTable(0);
        enterArrayPair(activeFirst, activeSecond, first, second);
        frames.add(new ArrayEqualityFrame(first, second));
        while (!frames.isEmpty()) {
            final ArrayEqualityFrame frame = frames.getLast();
            if (frame.index == frame.first.length) {
                activeFirst.remove(frame.first);
                activeSecond.remove(frame.second);
                frames.removeLast();
                continue;
            }
            final Object left = frame.first[frame.index];
            final Object right = frame.second[frame.index];
            frame.index++;
            if (sameIdentity(left, right)) {
                continue;
            }
            if (left instanceof Object[] leftArray && right instanceof Object[] rightArray) {
                if (leftArray.length != rightArray.length) {
                    return false;
                }
                enterArrayPair(activeFirst, activeSecond, leftArray, rightArray);
                frames.add(new ArrayEqualityFrame(leftArray, rightArray));
            } else if (!shallowEqual(left, right)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Compares two non-identical values when neither pair requires nested object-array descent.
     *
     * @param first the first nullable value
     * @param second the second nullable value
     * @return {@code true} when the shallow values agree
     */
    private static boolean shallowEqual(@Nullable final Object first, @Nullable final Object second) {
        if (first instanceof boolean[] firstArray && second instanceof boolean[] secondArray) {
            return Arrays.equals(firstArray, secondArray);
        }
        if (first instanceof byte[] firstArray && second instanceof byte[] secondArray) {
            return Arrays.equals(firstArray, secondArray);
        }
        if (first instanceof char[] firstArray && second instanceof char[] secondArray) {
            return Arrays.equals(firstArray, secondArray);
        }
        if (first instanceof short[] firstArray && second instanceof short[] secondArray) {
            return Arrays.equals(firstArray, secondArray);
        }
        if (first instanceof int[] firstArray && second instanceof int[] secondArray) {
            return Arrays.equals(firstArray, secondArray);
        }
        if (first instanceof long[] firstArray && second instanceof long[] secondArray) {
            return Arrays.equals(firstArray, secondArray);
        }
        if (first instanceof float[] firstArray && second instanceof float[] secondArray) {
            return Arrays.equals(firstArray, secondArray);
        }
        if (first instanceof double[] firstArray && second instanceof double[] secondArray) {
            return Arrays.equals(firstArray, secondArray);
        }
        return !isArray(first) && !isArray(second) && Objects.equals(first, second);
    }

    /**
     * Registers an entering array when it can have nested array contents.
     *
     * @param active the identity set of ancestor object arrays
     * @param array the entering array of any component kind
     * @throws IllegalStateException if the array is already an ancestor
     */
    private static void enterArray(@NotNull final IdentityTable active, @NotNull final Object array) {
        if (array instanceof Object[] && active.orderOf(array) != IdentityTable.ABSENT) {
            throw cyclicArrayFailure();
        }
        if (array instanceof Object[]) {
            active.add(array, null);
        }
    }

    /**
     * Removes a completed object array from the active ancestry set.
     *
     * @param active the identity set of ancestor object arrays
     * @param array the completed array of any component kind
     */
    private static void leaveArray(@NotNull final IdentityTable active, @NotNull final Object array) {
        if (array instanceof Object[]) {
            active.remove(array);
        }
    }

    /**
     * Registers corresponding object-array ancestors for one deep comparison position.
     *
     * @param activeFirst the first graph's active object arrays
     * @param activeSecond the second graph's active object arrays
     * @param first the first entering object array
     * @param second the second entering object array
     * @throws IllegalStateException if either object array is already an ancestor
     */
    private static void enterArrayPair(@NotNull final IdentityTable activeFirst,
            @NotNull final IdentityTable activeSecond,
            @NotNull final Object[] first,
            @NotNull final Object[] second) {
        if (activeFirst.orderOf(first) != IdentityTable.ABSENT
                || activeSecond.orderOf(second) != IdentityTable.ABSENT) {
            throw cyclicArrayFailure();
        }
        activeFirst.add(first, null);
        activeSecond.add(second, null);
    }

    /**
     * Returns the common failure for unsupported cyclic object-array leaves.
     *
     * @return the cycle failure
     */
    @NotNull
    private static IllegalStateException cyclicArrayFailure() {
        return new IllegalStateException("a nested object-array leaf contains a cycle");
    }

    /**
     * Tests whether a value is any Java array kind.
     *
     * @param value the nullable candidate
     * @return {@code true} only when the candidate is an array
     */
    private static boolean isArray(@Nullable final Object value) {
        return value != null && value.getClass().isArray();
    }

    /**
     * Compares nullable references by identity without invoking user equality.
     *
     * @param first the first nullable reference
     * @param second the second nullable reference
     * @return {@code true} only for the same reference
     */
    @SuppressWarnings("ReferenceEquality")
    private static boolean sameIdentity(@Nullable final Object first, @Nullable final Object second) {
        return first == second;
    }

    /**
     * Holds one active array-rendering position.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ArrayAppendFrame {

        /**
         * Array whose elements are emitted in order.
         */
        @NotNull
        private final Object array;

        /**
         * Index of the next array element to emit.
         */
        private int index;

        /**
         * Creates one rendering frame.
         *
         * @param array the array whose elements will be emitted
         */
        private ArrayAppendFrame(@NotNull final Object array) {
            this.array = array;
        }
    }

    /**
     * Holds one active object-array hash fold position.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ArrayHashFrame {

        /**
         * Object-array elements in their source order.
         */
        @NotNull
        private final Object[] values;

        /**
         * Index of the next element to fold.
         */
        private int index;

        /**
         * Hash accumulated from prior elements.
         */
        private int hash = 1;

        /**
         * Creates one object-array hash frame.
         *
         * @param values the object-array elements to fold
         */
        private ArrayHashFrame(@NotNull final Object[] values) {
            this.values = values;
        }
    }

    /**
     * Holds one active object-array equality position.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ArrayEqualityFrame {

        /**
         * First array at the comparison position.
         */
        @NotNull
        private final Object[] first;

        /**
         * Second array at the comparison position.
         */
        @NotNull
        private final Object[] second;

        /**
         * Index of the next corresponding element pair.
         */
        private int index;

        /**
         * Creates one equality frame.
         *
         * @param first the first object array
         * @param second the second object array
         */
        private ArrayEqualityFrame(@NotNull final Object[] first, @NotNull final Object[] second) {
            this.first = first;
            this.second = second;
        }
    }
}
