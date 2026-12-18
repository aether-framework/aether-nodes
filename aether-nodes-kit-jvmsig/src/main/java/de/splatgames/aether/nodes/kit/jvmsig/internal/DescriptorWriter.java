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

import de.splatgames.aether.nodes.kit.jvmsig.ConstructorShape;
import de.splatgames.aether.nodes.kit.jvmsig.model.ArrayType;
import de.splatgames.aether.nodes.kit.jvmsig.model.ClassType;
import de.splatgames.aether.nodes.kit.jvmsig.model.JvmType;
import de.splatgames.aether.nodes.kit.jvmsig.model.Parameter;
import de.splatgames.aether.nodes.kit.jvmsig.model.PrimitiveType;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeVariable;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.constant.ClassDesc;
import java.util.List;
import java.util.Objects;

/**
 * Writes erased field and method descriptors and counts parameter slots.
 *
 * <p>Erasure makes every supported descriptor flat: class and type-variable descriptors are already known, and arrays
 * have a canonical non-array component. No recursive walk or classfile API is needed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class DescriptorWriter {

    /**
     * Prevents instantiation of the stateless writer.
     */
    private DescriptorWriter() {
    }

    /**
     * Appends the erased field descriptor of a type.
     *
     * @param target the destination builder
     * @param type the type to erase and write
     * @throws NullPointerException if {@code target} or {@code type} is {@code null}
     */
    public static void appendDescriptor(@NotNull final StringBuilder target, @NotNull final JvmType type) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(type, "type");
        if (type instanceof final PrimitiveType primitive) {
            target.append(primitive.descriptorChar());
        } else if (type instanceof final ClassType classType) {
            target.append(classType.desc().descriptorString());
        } else if (type instanceof final TypeVariable variable) {
            target.append(variable.erasure().descriptorString());
        } else if (type instanceof final ArrayType array) {
            target.append("[".repeat(array.dimensions()));
            appendFlatComponent(target, array.component());
        }
    }

    /**
     * Builds a method descriptor including synthetic constructor parameters.
     *
     * @param shape the constructor shape, or {@code null} for an ordinary method
     * @param outer the outer-instance class for an inner constructor, otherwise {@code null}
     * @param parameters the source-level parameters
     * @param returnType the method return type
     * @return the complete JVM method descriptor
     * @throws NullPointerException if {@code parameters}, {@code returnType}, a parameter, or the required inner
     *         {@code outer} descriptor is {@code null}
     */
    @Contract(pure = true)
    @NotNull
    public static String methodDescriptor(@Nullable final ConstructorShape shape,
            @Nullable final ClassDesc outer,
            @NotNull final List<Parameter> parameters,
            @NotNull final JvmType returnType) {
        Objects.requireNonNull(parameters, "parameters");
        Objects.requireNonNull(returnType, "returnType");
        final StringBuilder descriptor = new StringBuilder("(");
        if (shape == ConstructorShape.INNER) {
            descriptor.append(Objects.requireNonNull(outer, "outer").descriptorString());
        } else if (shape == ConstructorShape.ENUM) {
            descriptor.append("Ljava/lang/String;I");
        }
        for (int index = 0; index < parameters.size(); index++) {
            final Parameter parameter = Objects.requireNonNull(parameters.get(index), "parameters[" + index + "]");
            appendDescriptor(descriptor, parameter.type());
        }
        descriptor.append(')');
        appendDescriptor(descriptor, returnType);
        return descriptor.toString();
    }

    /**
     * Returns the JVM parameter-slot width of one type.
     *
     * @param type the type to measure
     * @return {@code 0} for void, {@code 2} for long and double, otherwise {@code 1}
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @Contract(pure = true)
    public static int slots(@NotNull final JvmType type) {
        Objects.requireNonNull(type, "type");
        return type instanceof final PrimitiveType primitive ? primitive.slots() : 1;
    }

    /**
     * Counts descriptor parameter slots, including a constructor's synthetic prefix but excluding {@code this}.
     *
     * @param shape the constructor shape, or {@code null} for an ordinary method
     * @param parameters the source-level parameters
     * @return the descriptor parameter-slot count
     * @throws NullPointerException if {@code parameters} or an element is {@code null}
     */
    @Contract(pure = true)
    public static int descriptorSlots(@Nullable final ConstructorShape shape,
            @NotNull final List<Parameter> parameters) {
        Objects.requireNonNull(parameters, "parameters");
        int result = shape == ConstructorShape.INNER ? 1 : shape == ConstructorShape.ENUM ? 2 : 0;
        for (int index = 0; index < parameters.size(); index++) {
            final Parameter parameter = Objects.requireNonNull(parameters.get(index), "parameters[" + index + "]");
            result += slots(parameter.type());
        }
        return result;
    }

    /**
     * Appends the erased descriptor of a canonical array component without another method call through the model.
     *
     * @param target the destination builder
     * @param component the non-array, non-void component
     * @throws IllegalStateException if {@code component} is not a canonical JVM type
     */
    private static void appendFlatComponent(@NotNull final StringBuilder target,
            @NotNull final JvmType component) {
        if (component instanceof final PrimitiveType primitive) {
            target.append(primitive.descriptorChar());
        } else if (component instanceof final ClassType classType) {
            target.append(classType.desc().descriptorString());
        } else if (component instanceof final TypeVariable variable) {
            target.append(variable.erasure().descriptorString());
        } else {
            throw new IllegalStateException("array component is not canonical: " + component.getClass().getName());
        }
    }
}
