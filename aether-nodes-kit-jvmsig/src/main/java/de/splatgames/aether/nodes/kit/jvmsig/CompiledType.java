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

package de.splatgames.aether.nodes.kit.jvmsig;

import de.splatgames.aether.nodes.kit.jvmsig.model.JvmType;
import de.splatgames.aether.nodes.kit.jvmsig.model.PrimitiveType;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.constant.ClassDesc;
import java.util.Objects;

/**
 * Exposes a resolved field or standalone type through descriptor views.
 *
 * <p>The optional name is retained only for field input. The generic signature is always available; the nullable
 * Signature-attribute payload is present exactly when the resolved type contains generic information. Void is never a
 * valid compiled type.
 *
 * <h2>Thread safety</h2>
 * <p>Instances and all retained values are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SignatureCompiler#type(String)
 */
public final class CompiledType {

    /**
     * Resolved non-void type.
     */
    @NotNull
    private final JvmType type;

    /**
     * Optional field name.
     */
    @Nullable
    private final String name;

    /**
     * Eager validated descriptor view.
     */
    @NotNull
    private final ClassDesc classDesc;

    /**
     * Creates descriptor views of a resolved non-void type.
     *
     * @param type resolved field or standalone type
     * @param name optional field name
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if {@code type} is {@link PrimitiveType#VOID}
     */
    CompiledType(@NotNull final JvmType type, @Nullable final String name) {
        this.type = Objects.requireNonNull(type, "type");
        if (type == PrimitiveType.VOID) {
            throw new IllegalArgumentException("compiled field and standalone types cannot be void");
        }
        this.name = name;
        this.classDesc = ClassDesc.ofDescriptor(type.descriptorString());
    }

    /**
     * Returns the resolved JVM type model.
     *
     * @return the immutable non-void type
     */
    @NotNull
    public JvmType type() {
        return this.type;
    }

    /**
     * Returns the optional field name.
     *
     * @return the source name, or {@code null} for standalone type input or an omitted field name
     */
    @Nullable
    public String name() {
        return this.name;
    }

    /**
     * Returns the erased JVM field descriptor.
     *
     * @return {@code type().descriptorString()}
     */
    @NotNull
    public String descriptor() {
        return this.type.descriptorString();
    }

    /**
     * Returns the eagerly validated constant descriptor.
     *
     * @return a descriptor equal to {@link #descriptor()}
     */
    @NotNull
    public ClassDesc classDesc() {
        return this.classDesc;
    }

    /**
     * Returns the field Signature attribute payload when generic information is present.
     *
     * @return {@link #genericSignature()}, or {@code null} for a non-generic type
     */
    @Nullable
    public String signatureAttribute() {
        return this.type.isGeneric() ? this.genericSignature() : null;
    }

    /**
     * Returns the complete JVM JavaTypeSignature.
     *
     * @return {@code type().signatureString()}
     */
    @NotNull
    public String genericSignature() {
        return this.type.signatureString();
    }

    /**
     * Compares type and optional field name structurally.
     *
     * @param other the candidate value
     * @return {@code true} when both fields are equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final CompiledType compiled
                && this.type.equals(compiled.type)
                && Objects.equals(this.name, compiled.name));
    }

    /**
     * Returns the structural hash of type and field name.
     *
     * @return a deterministic value hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return Objects.hash(this.type, this.name);
    }

    /**
     * Returns a bounded optional name and descriptor rendering.
     *
     * @return text no longer than 256 UTF-16 code units
     */
    @Override
    @NotNull
    @Contract(pure = true)
    public String toString() {
        final String raw = "CompiledType[" + (this.name == null ? "<type>" : this.name)
                + " " + this.descriptor() + "]";
        return raw.length() <= 256 ? raw : raw.substring(0, 255) + "…";
    }
}
