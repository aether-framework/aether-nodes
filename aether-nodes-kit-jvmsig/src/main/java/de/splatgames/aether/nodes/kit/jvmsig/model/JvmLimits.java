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

package de.splatgames.aether.nodes.kit.jvmsig.model;

import de.splatgames.aether.nodes.kit.jvmsig.internal.DescriptorWriter;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Defines JVM limits enforced by the resolved signature model.
 *
 * <p>A field descriptor permits at most 255 array dimensions. A method descriptor permits at most 255 parameter slots,
 * counting {@code long} and {@code double} twice and counting {@code this} for an instance invocation. Constructors are
 * always instance methods, and their synthetic parameters count as well. The JVM refuses to load a class whose method
 * descriptor violates the slot limit.
 *
 * <p>The constants class is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ArrayType
 * @see MethodModel
 */
public final class JvmLimits {

    /**
     * The maximum number of array dimensions accepted by a JVM field descriptor.
     */
    public static final int MAX_ARRAY_DIMENSIONS = 255;

    /**
     * The maximum total parameter-slot count accepted by a JVM method descriptor.
     */
    public static final int MAX_PARAMETER_SLOTS = 255;

    /**
     * Prevents instantiation of the constants class.
     */
    private JvmLimits() {
    }

    /**
     * Counts parameter slots including synthetic constructor parameters and any required receiver.
     *
     * <p>A constructor always contributes one slot for {@code this}, regardless of {@code instance}. For an ordinary
     * method, {@code instance} selects whether to include that slot. Valid models contain at most 255 descriptor slots,
     * so asking for an instance count of a 255-slot static-capable method can return 256.
     *
     * @param method the validated method model
     * @param instance whether an ordinary method is invoked with a receiver
     * @return the descriptor slots plus one when the method is a constructor or {@code instance} is {@code true}
     * @throws NullPointerException if {@code method} is {@code null}
     */
    @Contract(pure = true)
    public static @Range(from = 0, to = 256) int parameterSlots(@NotNull final MethodModel method,
            final boolean instance) {
        Objects.requireNonNull(method, "method");
        final int descriptorSlots = DescriptorWriter.descriptorSlots(
                method.constructorShape(), method.parameters());
        return descriptorSlots + (instance || method.isConstructor() ? 1 : 0);
    }
}
