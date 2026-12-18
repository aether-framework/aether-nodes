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

package de.splatgames.aether.nodes.examples.signatures;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Objects;

/**
 * Represents a source-spelled type name with generic arguments and array dimensions.
 *
 * <p>The {@link #name()} is the dotted spelling found in the input rather than a resolved class name. Recovery may
 * produce an empty name. Empty generic arguments are normalized by rendering the type without angle brackets, so a
 * parsed {@code List<>} renders as {@code List}. Array dimensions are non-negative.
 *
 * <p>Values are immutable and thread-safe. The constructor copies the argument list. Values produced by
 * {@link SigParser} and {@link SigGrammar} have at most 512 nested argument groups. Generated record equality and
 * hashing recurse through {@link #arguments()}, so callers constructing substantially deeper values directly must
 * account for their thread's stack. Rendering is iterative and linear in the resulting text length.
 *
 * @param name dotted source spelling; an empty string represents a recovered missing identifier
 * @param arguments generic type arguments in source order
 * @param dimensions number of trailing array dimensions
 * @author Erik Pförtner
 * @since 0.1.0
 * @see #javaLike()
 */
public record TypeRef(@NotNull String name, @NotNull List<TypeRef> arguments,
                      @Range(from = 0, to = Integer.MAX_VALUE) int dimensions) {

    /**
     * Validates the dimensions and takes an immutable snapshot of the arguments.
     *
     * @throws NullPointerException if {@code name}, {@code arguments}, or an argument is {@code null}
     * @throws IllegalArgumentException if {@code dimensions} is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public TypeRef {
        Objects.requireNonNull(name, "name");
        arguments = List.copyOf(Objects.requireNonNull(arguments, "arguments"));
        if (dimensions < 0) {
            throw new IllegalArgumentException("dimensions must not be negative: " + dimensions);
        }
    }

    /**
     * Renders the source-like spelling without recursive calls.
     *
     * <p>Arguments are separated by a comma and one space. Empty argument lists produce no angle brackets, and each
     * dimension contributes one {@code []} suffix.
     *
     * @return the Java-like spelling of this type
     */
    @NotNull
    public String javaLike() {
        final StringBuilder result = new StringBuilder();
        final ArrayDeque<RenderTask> tasks = new ArrayDeque<>();
        tasks.push(new RenderTask(RenderOperation.TYPE, this));
        while (!tasks.isEmpty()) {
            final RenderTask task = tasks.pop();
            switch (task.operation()) {
                case TYPE -> {
                    final TypeRef type = task.type();
                    result.append(type.name());
                    tasks.push(new RenderTask(RenderOperation.DIMENSIONS, type));
                    if (!type.arguments().isEmpty()) {
                        result.append('<');
                        tasks.push(new RenderTask(RenderOperation.CLOSE_ARGUMENTS, type));
                        for (int index = type.arguments().size() - 1; index >= 0; index--) {
                            tasks.push(new RenderTask(RenderOperation.TYPE, type.arguments().get(index)));
                            if (index > 0) {
                                tasks.push(new RenderTask(RenderOperation.ARGUMENT_SEPARATOR, type));
                            }
                        }
                    }
                }
                case ARGUMENT_SEPARATOR -> result.append(", ");
                case CLOSE_ARGUMENTS -> result.append('>');
                case DIMENSIONS -> {
                    for (int dimension = 0; dimension < task.type().dimensions(); dimension++) {
                        result.append("[]");
                    }
                }
            }
        }
        return result.toString();
    }

    /**
     * Returns the bounded, Java-like spelling used by the example output and golden files.
     *
     * @return the result of {@link #javaLike()}
     */
    @Override
    @NotNull
    public String toString() {
        return this.javaLike();
    }

    /**
     * Identifies one append operation in the iterative renderer.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum RenderOperation {
        /**
         * Renders a complete type by scheduling its remaining pieces.
         */
        TYPE,
        /**
         * Inserts the separator between two generic arguments.
         */
        ARGUMENT_SEPARATOR,
        /**
         * Closes a non-empty generic argument list.
         */
        CLOSE_ARGUMENTS,
        /**
         * Appends the array suffixes after a type and all its arguments.
         */
        DIMENSIONS
    }

    /**
     * Associates a render operation with the type whose state it needs.
     *
     * @param operation append operation to perform
     * @param type type supplying the operation's data
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record RenderTask(@NotNull RenderOperation operation, @NotNull TypeRef type) {
    }
}
