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

import de.splatgames.aether.nodes.kit.jvmsig.internal.JvmNames;
import de.splatgames.aether.nodes.kit.jvmsig.internal.SignatureWriter;
import de.splatgames.aether.nodes.kit.jvmsig.internal.TypeEquality;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.lang.constant.ClassDesc;
import java.util.List;
import java.util.Objects;

/**
 * Represents a resolved class or interface type with optional generic arguments and an enclosing generic chain.
 *
 * <p>An outer type is retained only when that enclosing chain carries type arguments. This canonical form distinguishes
 * JVM signature syntax correctly: {@code E<String>.Inner} is written with a dot after the parameterized outer, while a
 * raw {@code java.util.Map$Entry} uses its flat internal name. Without an outer, {@link #simpleName()} cannot
 * distinguish
 * a nested-class separator from a literal dollar sign and therefore returns {@code Map$Entry} for
 * {@code java/util/Map$Entry}.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=memberType :
 * final ClassType entry = ClassType.parameterized(
 *         ClassDesc.of("java.util.Map$Entry"),
 *         TypeArgument.exact(ClassType.of(ConstantDescs.CD_String)),
 *         TypeArgument.exact(ClassType.of(ConstantDescs.CD_Integer)));
 * final ClassType e = ClassType.parameterized(
 *         ClassDesc.of("com.example.E"), TypeArgument.exact(ClassType.of(ConstantDescs.CD_String)));
 * final ClassType inner = ClassType.member(e, "Inner");
 * // entry.signatureString() -> Ljava/util/Map$Entry<Ljava/lang/String;Ljava/lang/Integer;>;
 * // inner.signatureString() -> Lcom/example/E<Ljava/lang/String;>.Inner;
 * }
 * <!-- @formatter:on -->
 *
 * <p>The value is immutable and thread-safe. Operations over nested type arguments and enclosing chains are iterative.
 *
 * @param outer the enclosing generic class chain, or {@code null} when no enclosing type carries arguments
 * @param desc the erased class or interface descriptor
 * @param arguments the type arguments of the segment, in declaration order
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TypeArgument
 */
public record ClassType(@Nullable ClassType outer,
        @NotNull ClassDesc desc,
        @NotNull @Unmodifiable List<TypeArgument> arguments) implements JvmType {

    /**
     * Creates a class type in canonical signature form.
     *
     * @param outer the enclosing generic class chain, or {@code null}
     * @param desc the erased class or interface descriptor
     * @param arguments the type arguments of the segment
     * @throws NullPointerException if {@code desc}, {@code arguments}, or an element of {@code arguments} is
     *         {@code null}
     * @throws IllegalArgumentException if {@code desc} is not a usable class or interface descriptor, {@code outer} is
     *         non-generic, or {@code desc} is not an immediate member of {@code outer}
     */
    public ClassType(@Nullable final ClassType outer,
            @NotNull final ClassDesc desc,
            @NotNull final List<TypeArgument> arguments) {
        JvmNames.requireClassOrInterface(desc, "class type");
        if (outer != null && !outer.isGeneric()) {
            throw new IllegalArgumentException(
                    "outer type must be omitted unless it is parameterized: " + outer.internalName());
        }
        if (outer != null) {
            final String internalName = JvmNames.internalName(desc);
            final String outerName = outer.internalName();
            final int separator = outerName.length();
            final boolean immediateMember = internalName.length() > separator + 1
                    && internalName.startsWith(outerName)
                    && internalName.charAt(separator) == '$'
                    && internalName.indexOf('/', separator) < 0;
            if (!immediateMember) {
                throw new IllegalArgumentException("class " + internalName + " is not a member of " + outerName);
            }
        }
        Objects.requireNonNull(arguments, "arguments");
        for (int index = 0; index < arguments.size(); index++) {
            Objects.requireNonNull(arguments.get(index), "arguments[" + index + "]");
        }
        this.outer = outer;
        this.desc = desc;
        this.arguments = List.copyOf(arguments);
    }

    /**
     * Creates a raw or non-generic class type without an enclosing generic chain.
     *
     * @param desc the class or interface descriptor
     * @return a new class type with no arguments
     * @throws NullPointerException if {@code desc} is {@code null}
     * @throws IllegalArgumentException if {@code desc} is not a usable class or interface descriptor
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    public static ClassType of(@NotNull final ClassDesc desc) {
        return new ClassType(null, desc, List.of());
    }

    /**
     * Creates a top-level, static nested, or flat binary-name class type with type arguments.
     *
     * @param desc the class or interface descriptor
     * @param arguments the type arguments in declaration order
     * @return a new class type with the supplied arguments
     * @throws NullPointerException if {@code desc}, {@code arguments}, or an argument is {@code null}
     * @throws IllegalArgumentException if {@code desc} is not a usable class or interface descriptor
     */
    @Contract(value = "_, _ -> new", pure = true)
    @NotNull
    public static ClassType parameterized(@NotNull final ClassDesc desc,
            @NotNull final TypeArgument... arguments) {
        return new ClassType(null, desc, argumentList(arguments));
    }

    /**
     * Creates a member type, retaining its outer chain only when the outer type is generic.
     *
     * <p>The descriptor always uses {@code $}. The signature uses {@code .simpleName} only when the retained outer
     * chain
     * carries generic information.
     *
     * @param outer the resolved enclosing type
     * @param simpleName the unqualified member name, which may contain {@code $}
     * @param arguments the member's type arguments
     * @return a new member class type
     * @throws NullPointerException if {@code outer}, {@code simpleName}, {@code arguments}, or an argument is
     *         {@code null}
     * @throws IllegalArgumentException if {@code simpleName} is empty or contains a forbidden signature character
     */
    @Contract(value = "_, _, _ -> new", pure = true)
    @NotNull
    public static ClassType member(@NotNull final ClassType outer,
            @NotNull final String simpleName,
            @NotNull final TypeArgument... arguments) {
        Objects.requireNonNull(outer, "outer");
        JvmNames.requireIdentifier(simpleName, "member type name");
        final List<TypeArgument> copiedArguments = argumentList(arguments);
        final String descriptor = "L" + outer.internalName() + "$" + simpleName + ";";
        final ClassDesc memberDesc = ClassDesc.ofDescriptor(descriptor);
        return new ClassType(outer.isGeneric() ? outer : null, memberDesc, copiedArguments);
    }

    /**
     * Returns the slash-separated binary name of the erased class.
     *
     * @return the descriptor text without its leading {@code L} and trailing semicolon
     */
    @Contract(pure = true)
    @NotNull
    public String internalName() {
        return JvmNames.internalName(this.desc);
    }

    /**
     * Returns the signature segment name represented by this value.
     *
     * <p>With a retained outer, the result is the text following {@code outer.internalName() + "$"}. Without one, the
     * result is everything after the last package separator, including any dollar signs.
     *
     * @return the member segment or package-unqualified binary name
     */
    @Contract(pure = true)
    @NotNull
    public String simpleName() {
        final String internalName = this.internalName();
        if (this.outer != null) {
            return internalName.substring(this.outer.internalName().length() + 1);
        }
        final int separator = internalName.lastIndexOf('/');
        return internalName.substring(separator + 1);
    }

    /**
     * Returns the erased class descriptor.
     *
     * @return {@code desc.descriptorString()}
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String descriptorString() {
        return this.desc.descriptorString();
    }

    /**
     * Returns the erased class descriptor value.
     *
     * @return the {@link #desc()} component
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public ClassDesc erasure() {
        return this.desc;
    }

    /**
     * Returns the complete JVMS class type signature.
     *
     * @return the outer chain, segment arguments, and terminating semicolon in signature form
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String signatureString() {
        final StringBuilder signature = new StringBuilder();
        SignatureWriter.appendType(signature, this);
        return signature.toString();
    }

    /**
     * Reports whether this segment has arguments or retains a generic enclosing chain.
     *
     * @return {@code true} when the type carries generic signature information
     */
    @Override
    @Contract(pure = true)
    public boolean isGeneric() {
        return !this.arguments.isEmpty() || this.outer != null;
    }

    /**
     * Compares class types structurally without recursion.
     *
     * @param other the candidate value
     * @return {@code true} when descriptors, enclosing chains, and arguments are equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final ClassType classType && TypeEquality.types(this, classType));
    }

    /**
     * Returns the deterministic hash of the complete signature string.
     *
     * @return {@code signatureString().hashCode()} without constructing the signature
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return SignatureWriter.hash(this);
    }

    /**
     * Returns a bounded rendering of the class signature.
     *
     * @return {@code ClassType[signature]} with the signature limited to 256 UTF-16 code units
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String toString() {
        return "ClassType[" + SignatureWriter.bounded(this) + "]";
    }

    /**
     * Copies a varargs array while preserving element-specific null messages.
     *
     * @param arguments the source argument array
     * @return an unmodifiable argument list
     * @throws NullPointerException if the array or an element is {@code null}
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    private static List<TypeArgument> argumentList(@NotNull final TypeArgument... arguments) {
        Objects.requireNonNull(arguments, "arguments");
        for (int index = 0; index < arguments.length; index++) {
            Objects.requireNonNull(arguments[index], "arguments[" + index + "]");
        }
        return List.of(arguments);
    }
}
