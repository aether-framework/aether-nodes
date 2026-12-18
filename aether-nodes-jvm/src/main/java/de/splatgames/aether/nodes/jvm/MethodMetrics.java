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

package de.splatgames.aether.nodes.jvm;

import de.splatgames.aether.nodes.jvm.internal.ClassFileFailures;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.lang.constant.MethodTypeDesc;
import java.util.Objects;

/**
 * Describes the encoded size and frame bounds of one generated method body.
 *
 * <p>An emitted class has one entry for every method carrying a {@code Code} attribute, in class-file order. Abstract
 * and native methods are omitted. The code length is in bytes; stack and local counts are JVM slots, so {@code long}
 * and {@code double} values occupy two. Instances are immutable and thread-safe.
 *
 * @param name the exact class-file method name
 * @param type the method descriptor
 * @param codeLength the {@code Code} attribute bytecode length in {@code 1..65535}
 * @param maxStack the encoded operand-stack slot count in {@code 0..65535}
 * @param maxLocals the encoded local-variable slot count in {@code 0..65535}
 * @author Erik Pförtner
 * @since 0.1.0
 * @see EmittedClass#methods()
 */
public record MethodMetrics(@NotNull String name,
        @NotNull MethodTypeDesc type,
        @Range(from = 1, to = 65_535) int codeLength,
        @Range(from = 0, to = 65_535) int maxStack,
        @Range(from = 0, to = 65_535) int maxLocals) {

    /**
     * Maximum display text retained by {@link #toString()}.
     */
    private static final int MAX_TO_STRING_DISPLAY = 160;

    /**
     * Validates the representable class-file ranges.
     *
     * @throws NullPointerException if {@code name} or {@code type} is {@code null}
     * @throws IllegalArgumentException if {@code name} is empty, {@code codeLength} is outside {@code 1..65535}, or a
     *         stack or local count is outside {@code 0..65535}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public MethodMetrics {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(type, "type");
        if (name.isEmpty()) {
            throw new IllegalArgumentException("name must not be empty");
        }
        if (codeLength < 1 || codeLength > 65_535) {
            throw new IllegalArgumentException("codeLength must be in [1, 65535]: " + codeLength);
        }
        if (maxStack < 0 || maxStack > 65_535) {
            throw new IllegalArgumentException("maxStack must be in [0, 65535]: " + maxStack);
        }
        if (maxLocals < 0 || maxLocals > 65_535) {
            throw new IllegalArgumentException("maxLocals must be in [0, 65535]: " + maxLocals);
        }
    }

    /**
     * Returns the method name followed by its display descriptor.
     *
     * @return a diagnostic spelling such as {@code answer()int}
     */
    @NotNull
    public String display() {
        return this.name + this.type.displayDescriptor();
    }

    /**
     * Compares names, descriptors and encoded counts structurally.
     *
     * @param other the candidate value
     * @return {@code true} when every component is equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof MethodMetrics that)) {
            return false;
        }
        return this.codeLength == that.codeLength
                && this.maxStack == that.maxStack
                && this.maxLocals == that.maxLocals
                && this.name.equals(that.name)
                && this.type.equals(that.type);
    }

    /**
     * Hashes the descriptor spelling rather than identity-bearing JDK descriptor implementation details.
     *
     * @return a deterministic structural hash code
     */
    @Override
    public int hashCode() {
        int result = this.name.hashCode();
        result = 31 * result + this.type.descriptorString().hashCode();
        result = 31 * result + this.codeLength;
        result = 31 * result + this.maxStack;
        result = 31 * result + this.maxLocals;
        return result;
    }

    /**
     * Returns a bounded method and metric summary.
     *
     * @return the display name followed by code, stack and local counts
     */
    @NotNull
    @Override
    public String toString() {
        return ClassFileFailures.summarize(this.display(), MAX_TO_STRING_DISPLAY)
                + "[code=" + this.codeLength + ", stack=" + this.maxStack
                + ", locals=" + this.maxLocals + "]";
    }
}
