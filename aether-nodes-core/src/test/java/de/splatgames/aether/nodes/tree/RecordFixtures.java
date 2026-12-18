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

package de.splatgames.aether.nodes.tree;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.invoke.MethodHandles;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Supplies a record-node family shared by record-tree and rewriting tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings({"ArrayRecordComponent", "NullableOptional"})
final class RecordFixtures {

    /**
     * Shared adapter whose enclosing-class lookup reaches every nested fixture record.
     */
    @NotNull
    static final RecordTrees<Expr> TREES = RecordTrees.of(Expr.class, MethodHandles.lookup());

    /**
     * Prevents construction of the fixture container.
     */
    private RecordFixtures() {
    }

    /**
     * Returns a lookup with nestmate access to private nested fixture records.
     *
     * @return the fixture class lookup
     */
    @NotNull
    static MethodHandles.Lookup lookup() {
        return MethodHandles.lookup();
    }

    /**
     * Builds a left-deep negation chain.
     *
     * @param edges the number of parent-child edges
     * @return a chain ending in {@code Num(0)}
     * @throws IllegalArgumentException if {@code edges} is negative
     */
    @NotNull
    static Expr chain(final int edges) {
        if (edges < 0) {
            throw new IllegalArgumentException("edges must be non-negative");
        }
        Expr result = new Num(0);
        for (int index = 0; index < edges; index++) {
            result = new Neg(result);
        }
        return result;
    }

    /**
     * Produces a deliberately heterogeneous list through an erased fixture boundary.
     *
     * @param values the values stored in list order
     * @return the same values viewed as expression elements
     */
    @NotNull
    @SuppressWarnings({"unchecked", "rawtypes"})
    static List<Expr> mixedArgs(@NotNull final Object... values) {
        final List<Object> result = new ArrayList<>(values.length);
        Collections.addAll(result, values);
        return (List) result;
    }

    /**
     * Marks every runtime value accepted as a fixture tree node.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    sealed interface Expr permits Num, Neg, Add, Mul, Call, Wrap, Nothing, Nil, BodyNil, ArrayBox, GenericArrayBox,
            GenericNumArrayBox, ListBox, LeafBox, Guarded, OverrideNode, ThrowingAccessor {
    }

    /**
     * Stores one numeric leaf.
     *
     * @param value the numeric payload
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Num(long value) implements Expr {
    }

    /**
     * Stores a nullable unary operand.
     *
     * @param operand the nullable operand
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Neg(@Nullable Expr operand) implements Expr {
    }

    /**
     * Stores two ordered operands.
     *
     * @param left the left operand
     * @param right the right operand
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Add(@NotNull Expr left, @NotNull Expr right) implements Expr {

        /**
         * Rejects null operands.
         *
         * @throws NullPointerException if an operand is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Add {
            Objects.requireNonNull(left, "left");
            Objects.requireNonNull(right, "right");
        }
    }

    /**
     * Stores two ordered multiplication operands.
     *
     * @param left the left operand
     * @param right the right operand
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Mul(@NotNull Expr left, @NotNull Expr right) implements Expr {

        /**
         * Rejects null operands.
         *
         * @throws NullPointerException if an operand is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Mul {
            Objects.requireNonNull(left, "left");
            Objects.requireNonNull(right, "right");
        }
    }

    /**
     * Exercises list, optional and array child containers beside shallow leaves.
     *
     * @param name the call name
     * @param args positional arguments
     * @param receiver the optional receiver
     * @param extras extra expressions
     * @param op the shallow operation marker
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Call(@NotNull String name,
            @NotNull List<Expr> args,
            @Nullable Optional<Expr> receiver,
            @NotNull Expr[] extras,
            @NotNull Op op) implements Expr {

        /**
         * Retains fixture container identities while rejecting required null components.
         *
         * @throws NullPointerException if {@code name}, {@code args}, {@code extras} or {@code op} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Call {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(args, "args");
            Objects.requireNonNull(extras, "extras");
            Objects.requireNonNull(op, "op");
        }
    }

    /**
     * Exercises an {@link Object}-declared potential node slot.
     *
     * @param payload the nullable node or non-node payload
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Wrap(@Nullable Object payload) implements Expr {
    }

    /**
     * Exercises a zero-component canonical constructor.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Nothing() implements Expr {
    }

    /**
     * Exercises an atomic enum node.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Nil implements Expr {

        /**
         * Sole atomic fixture node.
         */
        INSTANCE
    }

    /**
     * Exercises an atomic enum node whose constant has a class body.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum BodyNil implements Expr {

        /**
         * Atomic fixture node with a constant-specific class body.
         */
        INSTANCE {
        }
    }

    /**
     * Supplies shallow enum values.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Op {

        /**
         * Addition operation.
         */
        PLUS,

        /**
         * Subtraction operation.
         */
        MINUS
    }

    /**
     * Exercises declared-component allocation for covariant runtime arrays.
     *
     * @param children child occurrences
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record ArrayBox(@NotNull Expr[] children) implements Expr {

        /**
         * Rejects a null array while retaining its runtime component type.
         *
         * @throws NullPointerException if {@code children} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        ArrayBox {
            Objects.requireNonNull(children, "children");
        }
    }

    /**
     * Exercises a bounded type-variable array component whose generic type is a
     * {@link java.lang.reflect.GenericArrayType}.
     *
     * @param <T> the bounded node element type
     * @param children child occurrences
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record GenericArrayBox<T extends Expr>(@NotNull T[] children) implements Expr {

        /**
         * Rejects a null array while retaining the bounded declared component type.
         *
         * @throws NullPointerException if {@code children} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        GenericArrayBox {
            Objects.requireNonNull(children, "children");
        }
    }

    /**
     * Exercises replacement validation for a type-variable array with a narrower bound.
     *
     * @param <T> the numeric node element type
     * @param children child occurrences
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record GenericNumArrayBox<T extends Num>(@NotNull T[] children) implements Expr {

        /**
         * Rejects a null array while retaining the narrow declared component type.
         *
         * @throws NullPointerException if {@code children} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        GenericNumArrayBox {
            Objects.requireNonNull(children, "children");
        }
    }

    /**
     * Exercises a concrete mutable list declaration that cannot hold an immutable rebuilt list.
     *
     * @param children child occurrences
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record ListBox(@NotNull ArrayList<Expr> children) implements Expr {

        /**
         * Rejects a null list while retaining its concrete declaration.
         *
         * @throws NullPointerException if {@code children} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        ListBox {
            Objects.requireNonNull(children, "children");
        }
    }

    /**
     * Exercises escaped scalar and array leaf rendering.
     *
     * @param text the string leaf
     * @param character the character leaf
     * @param mask the primitive-array leaf
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record LeafBox(@NotNull String text, char character, @NotNull int[] mask) implements Expr {

        /**
         * Rejects required null leaves.
         *
         * @throws NullPointerException if {@code text} or {@code mask} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        LeafBox {
            Objects.requireNonNull(text, "text");
            Objects.requireNonNull(mask, "mask");
        }
    }

    /**
     * Exercises an exception from a compact canonical constructor.
     *
     * @param child the child accepted unless it is {@link Nil#INSTANCE}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Guarded(@NotNull Expr child) implements Expr {

        /**
         * Rejects the atomic sentinel to expose constructor exception propagation.
         *
         * @throws NullPointerException if {@code child} is {@code null}
         * @throws IllegalArgumentException if {@code child} is {@link Nil#INSTANCE}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Guarded {
            Objects.requireNonNull(child, "child");
            if (child == Nil.INSTANCE) {
                throw new IllegalArgumentException("nil is forbidden");
            }
        }
    }

    /**
     * Exercises a legal record accessor override whose result differs from the stored component.
     *
     * @param child the stored child hidden by the accessor
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record OverrideNode(@NotNull Expr child) implements Expr {

        /**
         * Returns no visible child regardless of the stored component.
         *
         * @return {@code null}
         */
        @Nullable
        @Override
        public Expr child() {
            return null;
        }
    }

    /**
     * Exercises an unchecked exception from a legal record accessor override.
     *
     * @param child the stored child never returned
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record ThrowingAccessor(@NotNull Expr child) implements Expr {

        /**
         * Throws the fixture failure on every access.
         *
         * @return never returns normally
         * @throws IllegalStateException always
         */
        @NotNull
        @Override
        public Expr child() {
            throw new IllegalStateException("accessor failed");
        }
    }

    /**
     * Exercises generic slot classification shapes.
     *
     * @param <T> the bounded node element type
     * @param raw raw list
     * @param wild wildcard list
     * @param upper upper-bounded wildcard list
     * @param nested nested list that remains a leaf
     * @param variable type-variable list
     * @param rawOptional raw optional
     * @param optional typed optional
     * @param primitives primitive array
     * @param nodes node array
     * @param object object-declared potential node
     * @param mapping unrelated map leaf
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("rawtypes")
    record Shapes<T extends Expr>(@NotNull List raw,
            @NotNull List<?> wild,
            @NotNull List<? extends Expr> upper,
            @NotNull List<List<Expr>> nested,
            @NotNull List<T> variable,
            @NotNull Optional rawOptional,
            @NotNull Optional<Expr> optional,
            @NotNull int[] primitives,
            @NotNull Expr[] nodes,
            @Nullable Object object,
            @NotNull Map<String, Expr> mapping) {
    }

    /**
     * Exercises configured leaf-type precedence over record-node classification.
     *
     * @param value the shallow source marker
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Span(int value) {
    }

    /**
     * Places a node and unrelated record beside each other for leaf-type reclassification tests.
     *
     * @param child the node component
     * @param span the unrelated record component
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Spanned(@NotNull Expr child, @NotNull Span span) {
    }
}
