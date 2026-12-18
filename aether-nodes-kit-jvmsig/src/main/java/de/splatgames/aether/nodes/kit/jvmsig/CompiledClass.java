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

import de.splatgames.aether.nodes.kit.jvmsig.model.ClassHeaderModel;
import de.splatgames.aether.nodes.kit.jvmsig.model.ClassType;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.lang.classfile.ClassSignature;
import java.lang.constant.ClassDesc;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Exposes a resolved class-header model through signature and erased-supertype views.
 *
 * <p>The complete generic signature is always available. The nullable Signature-attribute value follows javac's rule:
 * formal type parameters or a generic direct supertype require the attribute; a wholly erased header does not.
 * Superinterface erasures retain declaration order.
 *
 * <h2>Class-file output</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=compiledClassClassFile :
 * final CompiledClass box = SignatureCompiler.defaults()
 *         .classHeader("class Box<T extends Comparable<T>> implements Comparable<Box<T>>")
 *         .valueOrThrow();
 * final byte[] bytes = ClassFile.of().build(ClassDesc.of("Box"), builder -> builder
 *         .withSuperclass(box.superclass())
 *         .withInterfaceSymbols(box.interfaces())
 *         .with(SignatureAttribute.of(box.classSignature())));
 * // ClassFile.of().parse(bytes).interfaces().getFirst().asInternalName() -> java/lang/Comparable
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * <p>Instances are immutable and thread-safe. {@link #classSignature()} parses a fresh JDK value on every call rather
 * than publishing a lazily initialized cache.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SignatureCompiler#classHeader(String)
 */
public final class CompiledClass {

    /**
     * Complete immutable resolved header.
     */
    @NotNull
    private final ClassHeaderModel model;

    /**
     * Eager superinterface erasures in declaration order.
     */
    @NotNull
    private final List<ClassDesc> interfaces;

    /**
     * Derives immutable views from a validated class-header model.
     *
     * @param model resolved class-header model
     * @throws NullPointerException if {@code model} is {@code null}
     */
    CompiledClass(@NotNull final ClassHeaderModel model) {
        this.model = Objects.requireNonNull(model, "model");
        final List<ClassDesc> erased = new ArrayList<>();
        for (final ClassType superinterface : model.interfaces()) {
            erased.add(superinterface.desc());
        }
        this.interfaces = List.copyOf(erased);
    }

    /**
     * Returns the complete resolved model.
     *
     * @return immutable class-header model
     */
    @NotNull
    public ClassHeaderModel model() {
        return this.model;
    }

    /**
     * Returns the optional source declaration name.
     *
     * @return the model name, or {@code null} when omitted
     */
    @Nullable
    public String name() {
        return this.model.name();
    }

    /**
     * Returns the generic Signature attribute payload when javac would require one.
     *
     * @return the complete signature, or {@code null} for an erased-only header
     */
    @Nullable
    public String signatureAttribute() {
        return this.model.signatureAttribute();
    }

    /**
     * Returns the complete class signature whether or not an attribute is needed.
     *
     * @return formal parameters, superclass, and interfaces in JVMS order
     */
    @NotNull
    public String genericSignature() {
        return this.model.signatureString();
    }

    /**
     * Parses the complete generic signature with the JDK ClassFile API.
     *
     * <p>The first call by application code loads the JDK class-file signature API; ordinary compilation, descriptor
     * access, and printing do not. The JDK parser is recursive. On the measured JDK 25 runtime it accepted at most
     * 1,511
     * nested class arguments on a 1 MiB platform-thread stack and 671 on a 512 KiB stack. Compiler-produced signatures
     * are bounded by the configured {@link SignatureCompiler#maxTypeNesting()} value, which is at most 1,024.
     *
     * @return a fresh parsed class signature
     */
    @Contract("-> new")
    @NotNull
    public ClassSignature classSignature() {
        return ClassSignature.parseFrom(this.genericSignature());
    }

    /**
     * Returns the erased superclass descriptor.
     *
     * @return raw {@code java.lang.Object} for interfaces, otherwise the resolved superclass erasure
     */
    @NotNull
    public ClassDesc superclass() {
        return this.model.superclass().desc();
    }

    /**
     * Returns direct superinterface erasures in declaration order.
     *
     * @return an unmodifiable eagerly copied list
     */
    @NotNull
    public @Unmodifiable List<ClassDesc> interfaces() {
        return this.interfaces;
    }

    /**
     * Compares compiled class headers through their complete models.
     *
     * @param other candidate value
     * @return {@code true} when both models are equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final CompiledClass compiled && this.model.equals(compiled.model));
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
     * Returns a bounded kind, name, and generic-signature rendering.
     *
     * @return text no longer than 256 UTF-16 code units
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String toString() {
        final String raw = "CompiledClass[" + this.model.kind() + " "
                + (this.name() == null ? "<unnamed>" : this.name()) + " " + this.genericSignature() + "]";
        return raw.length() <= 256 ? raw : raw.substring(0, 255) + "…";
    }
}
