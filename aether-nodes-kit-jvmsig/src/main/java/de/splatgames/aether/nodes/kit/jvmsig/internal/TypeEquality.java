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

package de.splatgames.aether.nodes.kit.jvmsig.internal;

import de.splatgames.aether.nodes.kit.jvmsig.model.ArrayType;
import de.splatgames.aether.nodes.kit.jvmsig.model.ClassType;
import de.splatgames.aether.nodes.kit.jvmsig.model.JvmType;
import de.splatgames.aether.nodes.kit.jvmsig.model.PrimitiveType;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeArgument;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeVariable;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayDeque;
import java.util.Objects;

/**
 * Compares recursive JVM type and argument models with explicit work stacks.
 *
 * <p>Record-generated equality would recurse through nested arguments and overflow on valid deep models. Parallel
 * stacks keep the operation linear in model size and independent of call-stack depth.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class TypeEquality {

    /**
     * Prevents instantiation of the stateless comparator.
     */
    private TypeEquality() {
    }

    /**
     * Compares two JVM types structurally.
     *
     * @param left the first type
     * @param right the second type
     * @return {@code true} when all corresponding type nodes are equal
     * @throws NullPointerException if either type is {@code null}
     */
    @Contract(pure = true)
    public static boolean types(@NotNull final JvmType left, @NotNull final JvmType right) {
        Objects.requireNonNull(left, "left");
        Objects.requireNonNull(right, "right");
        return equal(left, right);
    }

    /**
     * Compares two type arguments structurally.
     *
     * @param left the first argument
     * @param right the second argument
     * @return {@code true} when variance and nested types are equal
     * @throws NullPointerException if either argument is {@code null}
     */
    @Contract(pure = true)
    public static boolean arguments(@NotNull final TypeArgument left, @NotNull final TypeArgument right) {
        Objects.requireNonNull(left, "left");
        Objects.requireNonNull(right, "right");
        return equal(left, right);
    }

    /**
     * Runs the shared iterative comparison over type or argument roots.
     *
     * @param leftRoot the first root
     * @param rightRoot the second root
     * @return {@code true} when every paired node is equal
     * @throws IllegalStateException if the comparison reaches an unsupported node kind
     */
    @Contract(pure = true)
    @SuppressWarnings("ReferenceEquality")
    private static boolean equal(@NotNull final Object leftRoot, @NotNull final Object rightRoot) {
        final ArrayDeque<Object> leftStack = new ArrayDeque<>();
        final ArrayDeque<Object> rightStack = new ArrayDeque<>();
        leftStack.push(leftRoot);
        rightStack.push(rightRoot);
        while (!leftStack.isEmpty()) {
            final Object left = leftStack.pop();
            final Object right = rightStack.pop();
            if (left == right) {
                continue;
            }
            if (left.getClass() != right.getClass()) {
                return false;
            }
            if (left instanceof PrimitiveType) {
                return false;
            }
            if (left instanceof final ClassType leftClass) {
                final ClassType rightClass = (ClassType) right;
                if (!leftClass.desc().equals(rightClass.desc())
                        || leftClass.arguments().size() != rightClass.arguments().size()
                        || (leftClass.outer() == null) != (rightClass.outer() == null)) {
                    return false;
                }
                if (leftClass.outer() != null) {
                    leftStack.push(leftClass.outer());
                    rightStack.push(rightClass.outer());
                }
                for (int index = leftClass.arguments().size() - 1; index >= 0; index--) {
                    leftStack.push(leftClass.arguments().get(index));
                    rightStack.push(rightClass.arguments().get(index));
                }
                continue;
            }
            if (left instanceof final ArrayType leftArray) {
                final ArrayType rightArray = (ArrayType) right;
                if (leftArray.dimensions() != rightArray.dimensions()) {
                    return false;
                }
                leftStack.push(leftArray.component());
                rightStack.push(rightArray.component());
                continue;
            }
            if (left instanceof final TypeVariable leftVariable) {
                final TypeVariable rightVariable = (TypeVariable) right;
                if (!leftVariable.name().equals(rightVariable.name())
                        || !leftVariable.erasure().equals(rightVariable.erasure())) {
                    return false;
                }
                continue;
            }
            if (left instanceof final TypeArgument.Exact leftExact) {
                final TypeArgument.Exact rightExact = (TypeArgument.Exact) right;
                leftStack.push(leftExact.type());
                rightStack.push(rightExact.type());
                continue;
            }
            if (left instanceof final TypeArgument.Wildcard leftWildcard) {
                final TypeArgument.Wildcard rightWildcard = (TypeArgument.Wildcard) right;
                if (leftWildcard.kind() != rightWildcard.kind()
                        || (leftWildcard.bound() == null) != (rightWildcard.bound() == null)) {
                    return false;
                }
                if (leftWildcard.bound() != null) {
                    leftStack.push(leftWildcard.bound());
                    rightStack.push(rightWildcard.bound());
                }
                continue;
            }
            throw new IllegalStateException("unsupported model node: " + left.getClass().getName());
        }
        return rightStack.isEmpty();
    }
}
