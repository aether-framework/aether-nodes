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

import de.splatgames.aether.nodes.kit.jvmsig.model.ArrayType;
import de.splatgames.aether.nodes.kit.jvmsig.model.ClassHeaderModel;
import de.splatgames.aether.nodes.kit.jvmsig.model.ClassType;
import de.splatgames.aether.nodes.kit.jvmsig.model.JvmType;
import de.splatgames.aether.nodes.kit.jvmsig.model.MethodModel;
import de.splatgames.aether.nodes.kit.jvmsig.model.Parameter;
import de.splatgames.aether.nodes.kit.jvmsig.model.PrimitiveType;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeArgument;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeParameter;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeVariable;
import de.splatgames.aether.nodes.kit.jvmsig.model.WildcardKind;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Writes JVM generic signatures, their hashes, and bounded prefixes with one iterative traversal.
 *
 * <p>The work stack contains only model nodes and literal tokens. Hash mode applies the exact
 * {@link String#hashCode()} recurrence without allocating a signature; bounded mode stops after 257 UTF-16 code units,
 * enough to decide and perform the common 256-unit truncation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class SignatureWriter {

    /**
     * Selects complete text output.
     */
    private static final int BUILD = 0;

    /**
     * Selects allocation-free string hashing.
     */
    private static final int HASH = 1;

    /**
     * Selects prefix output capped one unit beyond the rendering limit.
     */
    private static final int BOUNDED = 2;

    /**
     * The number of units retained in bounded mode before final truncation.
     */
    private static final int BOUNDED_CAPTURE = JvmNames.TO_STRING_LIMIT + 1;

    /**
     * Prevents instantiation of the stateless writer.
     */
    private SignatureWriter() {
    }

    /**
     * Appends a complete JavaTypeSignature to an existing builder.
     *
     * @param target the destination builder
     * @param type the type to write
     * @throws NullPointerException if {@code target} or {@code type} is {@code null}
     */
    public static void appendType(@NotNull final StringBuilder target, @NotNull final JvmType type) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(type, "type");
        emit(type, Sink.build(target));
    }

    /**
     * Appends a complete TypeArgument signature to an existing builder.
     *
     * @param target the destination builder
     * @param argument the argument to write
     * @throws NullPointerException if {@code target} or {@code argument} is {@code null}
     */
    public static void appendArgument(@NotNull final StringBuilder target, @NotNull final TypeArgument argument) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(argument, "argument");
        emit(argument, Sink.build(target));
    }

    /**
     * Appends formal type parameters in angle brackets, or nothing for an empty list.
     *
     * @param target the destination builder
     * @param typeParameters the formal parameters in declaration order
     * @throws NullPointerException if {@code target}, {@code typeParameters}, or an element is {@code null}
     */
    public static void appendTypeParameters(@NotNull final StringBuilder target,
            @NotNull final List<TypeParameter> typeParameters) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(typeParameters, "typeParameters");
        if (typeParameters.isEmpty()) {
            return;
        }
        target.append('<');
        for (int index = 0; index < typeParameters.size(); index++) {
            final TypeParameter parameter = Objects.requireNonNull(
                    typeParameters.get(index), "typeParameters[" + index + "]");
            emit(parameter, Sink.build(target));
        }
        target.append('>');
    }

    /**
     * Builds the generic method signature without synthetic constructor parameters.
     *
     * <p>When any declared exception is a type variable, every exception is written in declaration order, matching
     * javac's erased-thrown-type test.
     *
     * @param method the validated method model
     * @return the complete method signature
     * @throws NullPointerException if {@code method} is {@code null}
     */
    @Contract(pure = true)
    @NotNull
    public static String methodSignature(@NotNull final MethodModel method) {
        Objects.requireNonNull(method, "method");
        final StringBuilder signature = new StringBuilder();
        emitMethodSignature(method, Sink.build(signature));
        return signature.toString();
    }

    /**
     * Builds a bounded prefix of a method signature without materializing its complete text.
     *
     * @param method the validated method model
     * @return a signature of at most 256 units followed by {@code ...} when truncation was needed
     * @throws NullPointerException if {@code method} is {@code null}
     */
    @Contract(pure = true)
    @NotNull
    public static String boundedMethodSignature(@NotNull final MethodModel method) {
        Objects.requireNonNull(method, "method");
        final Sink sink = Sink.bounded();
        emitMethodSignature(method, sink);
        return JvmNames.bounded(sink.textValue());
    }

    /**
     * Builds the generic class signature from its formal parameters and ordered supertypes.
     *
     * @param header the validated class header
     * @return the complete class signature
     * @throws NullPointerException if {@code header} is {@code null}
     */
    @Contract(pure = true)
    @NotNull
    public static String classSignature(@NotNull final ClassHeaderModel header) {
        Objects.requireNonNull(header, "header");
        final StringBuilder signature = new StringBuilder();
        emitClassSignature(header, Sink.build(signature));
        return signature.toString();
    }

    /**
     * Builds a bounded prefix of a class signature without materializing its complete text.
     *
     * @param header the validated class-header model
     * @return a signature of at most 256 units followed by {@code ...} when truncation was needed
     * @throws NullPointerException if {@code header} is {@code null}
     */
    @Contract(pure = true)
    @NotNull
    public static String boundedClassSignature(@NotNull final ClassHeaderModel header) {
        Objects.requireNonNull(header, "header");
        final Sink sink = Sink.bounded();
        emitClassSignature(header, sink);
        return JvmNames.bounded(sink.textValue());
    }

    /**
     * Computes the exact string hash of a type, type argument, or formal type parameter signature.
     *
     * @param typeOrArgument a {@link JvmType}, {@link TypeArgument}, or {@link TypeParameter}
     * @return the value that the complete signature's {@link String#hashCode()} would return
     * @throws NullPointerException if {@code typeOrArgument} is {@code null}
     * @throws IllegalArgumentException if the object is not a supported model node
     */
    @Contract(pure = true)
    public static int hash(@NotNull final Object typeOrArgument) {
        Objects.requireNonNull(typeOrArgument, "typeOrArgument");
        requireRoot(typeOrArgument);
        final Sink sink = Sink.hash();
        emit(typeOrArgument, sink);
        return sink.hashValue();
    }

    /**
     * Builds at most the first 257 units of a model signature and applies surrogate-safe truncation.
     *
     * @param typeOrArgument a {@link JvmType}, {@link TypeArgument}, or {@link TypeParameter}
     * @return a signature of at most 256 units followed by {@code ...} when truncation was needed
     * @throws NullPointerException if {@code typeOrArgument} is {@code null}
     * @throws IllegalArgumentException if the object is not a supported model node
     */
    @Contract(pure = true)
    @NotNull
    public static String bounded(@NotNull final Object typeOrArgument) {
        Objects.requireNonNull(typeOrArgument, "typeOrArgument");
        requireRoot(typeOrArgument);
        final Sink sink = Sink.bounded();
        emit(typeOrArgument, sink);
        return JvmNames.bounded(sink.textValue());
    }

    /**
     * Emits a method signature into a complete or bounded sink.
     *
     * @param method the validated method model
     * @param sink the destination sink
     */
    private static void emitMethodSignature(@NotNull final MethodModel method, @NotNull final Sink sink) {
        if (!method.typeParameters().isEmpty()) {
            sink.append("<");
            for (final TypeParameter typeParameter : method.typeParameters()) {
                emit(typeParameter, sink);
                if (sink.full()) {
                    return;
                }
            }
            sink.append(">");
            if (sink.full()) {
                return;
            }
        }
        sink.append("(");
        for (final Parameter parameter : method.parameters()) {
            emit(parameter.type(), sink);
            if (sink.full()) {
                return;
            }
        }
        sink.append(")");
        if (sink.full()) {
            return;
        }
        emit(method.returnType(), sink);
        if (sink.full()) {
            return;
        }
        boolean hasThrownVariable = false;
        for (final JvmType exceptionType : method.exceptionTypes()) {
            if (exceptionType instanceof TypeVariable) {
                hasThrownVariable = true;
                break;
            }
        }
        if (hasThrownVariable) {
            for (final JvmType exceptionType : method.exceptionTypes()) {
                sink.append("^");
                if (sink.full()) {
                    return;
                }
                emit(exceptionType, sink);
                if (sink.full()) {
                    return;
                }
            }
        }
    }

    /**
     * Emits a class signature into a complete or bounded sink.
     *
     * @param header the validated class-header model
     * @param sink the destination sink
     */
    private static void emitClassSignature(@NotNull final ClassHeaderModel header, @NotNull final Sink sink) {
        if (!header.typeParameters().isEmpty()) {
            sink.append("<");
            for (final TypeParameter typeParameter : header.typeParameters()) {
                emit(typeParameter, sink);
                if (sink.full()) {
                    return;
                }
            }
            sink.append(">");
            if (sink.full()) {
                return;
            }
        }
        emit(header.superclass(), sink);
        if (sink.full()) {
            return;
        }
        for (final ClassType superinterface : header.interfaces()) {
            emit(superinterface, sink);
            if (sink.full()) {
                return;
            }
        }
    }

    /**
     * Emits one model root into a configured sink using an explicit LIFO work stack.
     *
     * @param root the type, argument, or formal parameter root
     * @param sink the output sink
     * @throws IllegalStateException if {@code root} contains an unsupported signature node
     */
    private static void emit(@NotNull final Object root, @NotNull final Sink sink) {
        final ArrayDeque<Object> work = new ArrayDeque<>();
        work.push(root);
        while (!work.isEmpty()) {
            final Object item = work.pop();
            if (item instanceof final String token) {
                sink.append(token);
            } else if (item instanceof final PrimitiveType primitive) {
                sink.append(String.valueOf(primitive.descriptorChar()));
            } else if (item instanceof final TypeVariable variable) {
                sink.append("T");
                sink.append(variable.name());
                sink.append(";");
            } else if (item instanceof final ArrayType array) {
                sink.append("[".repeat(array.dimensions()));
                work.push(array.component());
            } else if (item instanceof final ClassType classType) {
                pushClass(work, classType);
            } else if (item instanceof final TypeArgument.Exact exact) {
                work.push(exact.type());
            } else if (item instanceof final TypeArgument.Wildcard wildcard) {
                if (wildcard.kind() == WildcardKind.UNBOUNDED) {
                    sink.append("*");
                } else {
                    sink.append(wildcard.kind() == WildcardKind.EXTENDS ? "+" : "-");
                    work.push(wildcard.bound());
                }
            } else if (item instanceof final TypeParameter typeParameter) {
                pushTypeParameter(work, typeParameter);
            } else {
                throw new IllegalStateException("unsupported signature node: " + item.getClass().getName());
            }
            if (sink.full()) {
                break;
            }
        }
    }

    /**
     * Pushes a class signature in reverse emission order.
     *
     * @param work the destination work stack
     * @param leaf the innermost class segment
     */
    private static void pushClass(@NotNull final ArrayDeque<Object> work, @NotNull final ClassType leaf) {
        final List<ClassType> chain = new ArrayList<>();
        ClassType current = leaf;
        while (current != null) {
            chain.add(current);
            current = current.outer();
        }
        work.push(";");
        for (int index = 0; index < chain.size(); index++) {
            final ClassType segment = chain.get(index);
            pushArguments(work, segment.arguments());
            if (index == chain.size() - 1) {
                work.push("L" + segment.internalName());
            } else {
                work.push(segment.simpleName());
                work.push(".");
            }
        }
    }

    /**
     * Pushes optional type arguments in reverse emission order.
     *
     * @param work the destination work stack
     * @param arguments the arguments in declaration order
     */
    private static void pushArguments(@NotNull final ArrayDeque<Object> work,
            @NotNull final List<TypeArgument> arguments) {
        if (arguments.isEmpty()) {
            return;
        }
        work.push(">");
        for (int index = arguments.size() - 1; index >= 0; index--) {
            work.push(arguments.get(index));
        }
        work.push("<");
    }

    /**
     * Pushes one formal type parameter in reverse emission order.
     *
     * @param work the destination work stack
     * @param parameter the formal parameter to encode
     */
    private static void pushTypeParameter(@NotNull final ArrayDeque<Object> work,
            @NotNull final TypeParameter parameter) {
        for (int index = parameter.interfaceBounds().size() - 1; index >= 0; index--) {
            work.push(parameter.interfaceBounds().get(index));
            work.push(":");
        }
        if (parameter.classBound() != null) {
            work.push(parameter.classBound());
        }
        work.push(":");
        work.push(parameter.name());
    }

    /**
     * Rejects objects outside the three supported signature-root categories.
     *
     * @param root the candidate root
     * @throws IllegalArgumentException if {@code root} is unsupported
     */
    private static void requireRoot(@NotNull final Object root) {
        if (!(root instanceof JvmType || root instanceof TypeArgument || root instanceof TypeParameter)) {
            throw new IllegalArgumentException("unsupported signature root: " + root.getClass().getName());
        }
    }

    /**
     * Receives emitted UTF-16 units as text, a string hash, or a bounded prefix.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Sink {

        /**
         * The selected sink mode.
         */
        private final int mode;

        /**
         * The destination for build and bounded modes.
         */
        @Nullable
        private final StringBuilder text;

        /**
         * The running String-compatible hash in hash mode.
         */
        private int hash;

        /**
         * Creates a sink for one output mode.
         *
         * @param mode the mode constant
         * @param text the destination when the mode retains text
         */
        private Sink(final int mode, @Nullable final StringBuilder text) {
            this.mode = mode;
            this.text = text;
        }

        /**
         * Creates a complete-text sink over an existing builder.
         *
         * @param target the destination builder
         * @return a new build sink
         */
        @Contract(value = "_ -> new", pure = true)
        @NotNull
        private static Sink build(@NotNull final StringBuilder target) {
            return new Sink(BUILD, target);
        }

        /**
         * Creates a hash-only sink.
         *
         * @return a new hash sink
         */
        @Contract(value = "-> new", pure = true)
        @NotNull
        private static Sink hash() {
            return new Sink(HASH, null);
        }

        /**
         * Creates a bounded-prefix sink.
         *
         * @return a new bounded sink
         */
        @Contract(value = "-> new", pure = true)
        @NotNull
        private static Sink bounded() {
            return new Sink(BOUNDED, new StringBuilder(BOUNDED_CAPTURE));
        }

        /**
         * Consumes a literal token according to the selected mode.
         *
         * @param value the token to consume
         */
        private void append(@NotNull final String value) {
            if (this.mode == BUILD) {
                this.text.append(value);
            } else if (this.mode == HASH) {
                for (int index = 0; index < value.length(); index++) {
                    this.hash = 31 * this.hash + value.charAt(index);
                }
            } else {
                final int remaining = BOUNDED_CAPTURE - this.text.length();
                if (remaining > 0) {
                    this.text.append(value, 0, Math.min(value.length(), remaining));
                }
            }
        }

        /**
         * Reports whether bounded mode has captured enough units to stop traversal.
         *
         * @return {@code true} once bounded mode has captured 257 units
         */
        @Contract(pure = true)
        private boolean full() {
            return this.mode == BOUNDED && this.text.length() >= BOUNDED_CAPTURE;
        }

        /**
         * Returns the running hash.
         *
         * @return the accumulated String-compatible hash
         */
        @Contract(pure = true)
        private int hashValue() {
            return this.hash;
        }

        /**
         * Returns retained text from build or bounded mode.
         *
         * @return the retained text
         * @throws IllegalStateException if called for hash mode
         */
        @Contract(pure = true)
        @NotNull
        private String textValue() {
            if (this.text == null) {
                throw new IllegalStateException("hash sink does not retain text");
            }
            return this.text.toString();
        }
    }
}
