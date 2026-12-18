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

package de.splatgames.aether.nodes.kit.jvmsig.print;

import de.splatgames.aether.nodes.kit.jvmsig.model.JvmType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Carries one successfully read JVM method-signature shape without imposing Java source model restrictions.
 *
 * @param typeParameters formal signature parameters
 * @param parameters parameter signatures
 * @param result result signature, including void
 * @param exceptions thrown class types and type variables
 * @author Erik Pförtner
 * @since 0.1.0
 */
record ReadMethod(@NotNull @Unmodifiable List<ReadTypeParameter> typeParameters,
        @NotNull @Unmodifiable List<JvmType> parameters,
        @NotNull JvmType result,
        @NotNull @Unmodifiable List<JvmType> exceptions) {

    /**
     * Copies every list after checking all references.
     *
     * @param typeParameters formal signature parameters
     * @param parameters parameter signatures
     * @param result result signature
     * @param exceptions thrown signatures
     * @throws NullPointerException if a reference or list element is {@code null}
     */
    ReadMethod(@NotNull final List<ReadTypeParameter> typeParameters,
            @NotNull final List<JvmType> parameters,
            @NotNull final JvmType result,
            @NotNull final List<JvmType> exceptions) {
        this.typeParameters = List.copyOf(Objects.requireNonNull(typeParameters, "typeParameters"));
        this.parameters = List.copyOf(Objects.requireNonNull(parameters, "parameters"));
        this.result = Objects.requireNonNull(result, "result");
        this.exceptions = List.copyOf(Objects.requireNonNull(exceptions, "exceptions"));
    }
}
