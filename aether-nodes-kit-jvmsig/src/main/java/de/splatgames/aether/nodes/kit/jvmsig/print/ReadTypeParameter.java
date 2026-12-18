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
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Retains a formal signature parameter whose grammar-level bounds may be invalid Java source types.
 *
 * <p>The JVM grammar admits array bounds and a type-variable class bound followed by interface bounds. The public model
 * rejects those source-invalid shapes, so the reader keeps this smaller lossless value instead.
 *
 * @param name formal parameter name
 * @param classBound optional class-bound slot
 * @param interfaceBounds remaining reference-type bounds
 * @author Erik Pförtner
 * @since 0.1.0
 */
record ReadTypeParameter(@NotNull String name,
        @Nullable JvmType classBound,
        @NotNull @Unmodifiable List<JvmType> interfaceBounds) {

    /**
     * Copies the bounds after validating references.
     *
     * @param name formal parameter name
     * @param classBound optional class-bound slot
     * @param interfaceBounds remaining bounds
     * @throws NullPointerException if {@code name}, {@code interfaceBounds}, or an element is {@code null}
     */
    ReadTypeParameter(@NotNull final String name,
            @Nullable final JvmType classBound,
            @NotNull final List<JvmType> interfaceBounds) {
        this.name = Objects.requireNonNull(name, "name");
        this.classBound = classBound;
        this.interfaceBounds = List.copyOf(Objects.requireNonNull(interfaceBounds, "interfaceBounds"));
    }
}
