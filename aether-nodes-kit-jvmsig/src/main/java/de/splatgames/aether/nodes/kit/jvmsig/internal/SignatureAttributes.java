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
import de.splatgames.aether.nodes.kit.jvmsig.model.ClassType;
import de.splatgames.aether.nodes.kit.jvmsig.model.JvmType;
import de.splatgames.aether.nodes.kit.jvmsig.model.Parameter;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeParameter;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeVariable;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * Encodes javac's rule for deciding whether a declaration needs a Signature attribute.
 *
 * <p>Method necessity includes generic declared types and top-level thrown type variables. Enum constructors are a
 * special case because their descriptor contains two synthetic parameters that their signature omits. Field and class
 * rules depend only on whether their represented types carry generic information.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class SignatureAttributes {

    /**
     * Prevents instantiation of the stateless rules.
     */
    private SignatureAttributes() {
    }

    /**
     * Reports whether a method or constructor needs a Signature attribute.
     *
     * @param typeParameters the method's formal type parameters
     * @param returnType the return type
     * @param parameters the source-level parameters
     * @param exceptions the declared exception types
     * @param shape the constructor shape, or {@code null} for a method
     * @return {@code true} for a formal type parameter, generic return or parameter, thrown type variable, or enum
     *         constructor
     * @throws NullPointerException if a required value, list, or list element is {@code null}
     */
    @Contract(pure = true)
    public static boolean method(@NotNull final List<TypeParameter> typeParameters,
            @NotNull final JvmType returnType,
            @NotNull final List<Parameter> parameters,
            @NotNull final List<JvmType> exceptions,
            @Nullable final ConstructorShape shape) {
        Objects.requireNonNull(typeParameters, "typeParameters");
        Objects.requireNonNull(returnType, "returnType");
        Objects.requireNonNull(parameters, "parameters");
        Objects.requireNonNull(exceptions, "exceptions");
        if (!typeParameters.isEmpty() || returnType.isGeneric() || shape == ConstructorShape.ENUM) {
            return true;
        }
        for (int index = 0; index < parameters.size(); index++) {
            final Parameter parameter = Objects.requireNonNull(parameters.get(index), "parameters[" + index + "]");
            if (parameter.type().isGeneric()) {
                return true;
            }
        }
        for (int index = 0; index < exceptions.size(); index++) {
            final JvmType exception = Objects.requireNonNull(exceptions.get(index), "exceptions[" + index + "]");
            if (exception instanceof TypeVariable) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether a class or interface header needs a Signature attribute.
     *
     * @param typeParameters the declaration's formal type parameters
     * @param superclass the resolved superclass
     * @param interfaces the superinterfaces in declaration order
     * @return {@code true} when a formal parameter or generic supertype is present
     * @throws NullPointerException if a required value, list, or list element is {@code null}
     */
    @Contract(pure = true)
    public static boolean classHeader(@NotNull final List<TypeParameter> typeParameters,
            @NotNull final ClassType superclass,
            @NotNull final List<ClassType> interfaces) {
        Objects.requireNonNull(typeParameters, "typeParameters");
        Objects.requireNonNull(superclass, "superclass");
        Objects.requireNonNull(interfaces, "interfaces");
        if (!typeParameters.isEmpty() || superclass.isGeneric()) {
            return true;
        }
        for (int index = 0; index < interfaces.size(); index++) {
            final ClassType superinterface = Objects.requireNonNull(interfaces.get(index), "interfaces[" + index + "]");
            if (superinterface.isGeneric()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether a field type needs a Signature attribute.
     *
     * @param type the field type
     * @return {@code true} exactly when the type contains generic information
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @Contract(pure = true)
    public static boolean field(@NotNull final JvmType type) {
        return Objects.requireNonNull(type, "type").isGeneric();
    }
}
