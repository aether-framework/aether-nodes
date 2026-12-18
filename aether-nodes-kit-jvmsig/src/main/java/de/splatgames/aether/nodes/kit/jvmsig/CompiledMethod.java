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
import de.splatgames.aether.nodes.kit.jvmsig.model.MethodModel;
import de.splatgames.aether.nodes.kit.jvmsig.model.Parameter;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.lang.classfile.MethodSignature;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Exposes a resolved method model through descriptor and ClassFile API views.
 *
 * <p>The descriptor and {@link MethodTypeDesc} include synthetic constructor parameters. The generic signature and
 * nullable Signature-attribute text describe source-level parameters. Parameter names preserve source order, exclude a
 * receiver parameter, and may contain {@code null} for unnamed parameters.
 *
 * <h2>Thread safety</h2>
 * <p>Instances are immutable and thread-safe. {@link #methodSignature()} parses a fresh immutable JDK value on each
 * call rather than publishing a lazily initialized cache.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SignatureCompiler#method(String)
 */
public final class CompiledMethod {

    /**
     * Resolved method model.
     */
    @NotNull
    private final MethodModel model;

    /**
     * Eager validated descriptor view.
     */
    @NotNull
    private final MethodTypeDesc methodTypeDesc;

    /**
     * Erased declared exceptions in source order.
     */
    @NotNull
    private final List<ClassDesc> exceptionTypes;

    /**
     * Nullable source parameter names in source order.
     */
    @NotNull
    private final List<@Nullable String> parameterNames;

    /**
     * Descriptor parameter-slot count, including synthetic parameters.
     */
    private final int parameterSlots;

    /**
     * Derives immutable views from a validated method model.
     *
     * @param model resolved method model
     * @throws NullPointerException if {@code model} is {@code null}
     */
    CompiledMethod(@NotNull final MethodModel model) {
        this.model = Objects.requireNonNull(model, "model");
        this.methodTypeDesc = MethodTypeDesc.ofDescriptor(model.descriptorString());
        final List<ClassDesc> exceptions = new ArrayList<>();
        for (final JvmType exceptionType : model.exceptionTypes()) {
            exceptions.add(exceptionType.erasure());
        }
        this.exceptionTypes = List.copyOf(exceptions);
        final List<String> names = new ArrayList<>();
        for (final Parameter parameter : model.parameters()) {
            names.add(parameter.name());
        }
        this.parameterNames = Collections.unmodifiableList(names);
        int slots = 0;
        for (final ClassDesc parameterType : this.methodTypeDesc.parameterList()) {
            final String descriptor = parameterType.descriptorString();
            slots += descriptor.equals("J") || descriptor.equals("D") ? 2 : 1;
        }
        this.parameterSlots = slots;
    }

    /**
     * Returns the complete resolved model.
     *
     * @return the immutable method model
     */
    @NotNull
    public MethodModel model() {
        return this.model;
    }

    /**
     * Returns the optional source-level method or constructor name.
     *
     * @return the name, or {@code null} when omitted
     */
    @Nullable
    public String name() {
        return this.model.name();
    }

    /**
     * Reports whether the model describes a constructor.
     *
     * @return {@code true} for a constructor model
     */
    public boolean isConstructor() {
        return this.model.isConstructor();
    }

    /**
     * Reports whether the final source parameter is variable arity.
     *
     * @return the model's varargs flag
     */
    public boolean isVarargs() {
        return this.model.isVarargs();
    }

    /**
     * Returns the erased JVM method descriptor.
     *
     * @return {@code model().descriptorString()}
     */
    @NotNull
    public String descriptor() {
        return this.model.descriptorString();
    }

    /**
     * Returns the eagerly validated constant-descriptor view.
     *
     * @return a method type descriptor equal to {@link #descriptor()}
     */
    @NotNull
    public MethodTypeDesc methodTypeDesc() {
        return this.methodTypeDesc;
    }

    /**
     * Returns the generic Signature attribute payload when javac would require one.
     *
     * @return the payload, or {@code null} for an erased-only declaration
     */
    @Nullable
    public String signatureAttribute() {
        return this.model.signatureAttribute();
    }

    /**
     * Returns the complete method signature whether or not an attribute is needed.
     *
     * @return {@code model().signatureString()}
     */
    @NotNull
    public String genericSignature() {
        return this.model.signatureString();
    }

    /**
     * Parses the complete generic signature with the JDK ClassFile API.
     *
     * @return a fresh parsed signature
     */
    @NotNull
    @Contract("-> new")
    public MethodSignature methodSignature() {
        return MethodSignature.parseFrom(this.genericSignature());
    }

    /**
     * Returns erased declared exception classes in source order.
     *
     * @return an unmodifiable list
     */
    @NotNull
    public @Unmodifiable List<ClassDesc> exceptionTypes() {
        return this.exceptionTypes;
    }

    /**
     * Returns nullable source parameter names in source order.
     *
     * @return an unmodifiable list that may contain {@code null}
     */
    @NotNull
    public @Unmodifiable List<@Nullable String> parameterNames() {
        return this.parameterNames;
    }

    /**
     * Returns descriptor parameter slots including constructor synthetic parameters and excluding {@code this}.
     *
     * @return a value from zero through 255
     */
    @Range(from = 0, to = 255)
    public int parameterSlots() {
        return this.parameterSlots;
    }

    /**
     * Compares compiled methods through their complete models.
     *
     * @param other the candidate value
     * @return {@code true} when both models are equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final CompiledMethod method && this.model.equals(method.model));
    }

    /**
     * Returns the model's signature-sensitive hash.
     *
     * @return {@code model().hashCode()}
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return this.model.hashCode();
    }

    /**
     * Returns a bounded name and descriptor rendering.
     *
     * @return text no longer than 256 UTF-16 code units
     */
    @Override
    @NotNull
    @Contract(pure = true)
    public String toString() {
        final String raw = "CompiledMethod[" + (this.name() == null ? "<unnamed>" : this.name())
                + " " + this.descriptor() + "]";
        return raw.length() <= 256 ? raw : raw.substring(0, 255) + "…";
    }
}
