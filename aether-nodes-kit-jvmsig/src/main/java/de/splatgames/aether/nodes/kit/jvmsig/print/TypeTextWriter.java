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
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Writes models with explicit pending-item stacks so generic depth never consumes the Java call stack.
 *
 * <p>One instance owns one output buffer and is confined to one public printer call.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TypeTextWriter {

    /**
     * Destination for the current declaration.
     */
    @NotNull
    private final StringBuilder text = new StringBuilder();

    /**
     * Class-name policy precomputed for this declaration.
     */
    @NotNull
    private final ClassNameRenderer names;

    /**
     * Creates a writer with its complete ambiguity shadow set.
     *
     * @param options immutable rendering options
     * @param shadows type-variable names that make shorter class heads ambiguous
     * @throws NullPointerException if {@code options} or {@code shadows} is {@code null}
     */
    TypeTextWriter(@NotNull final SignaturePrintOptions options,
            @NotNull final Set<String> shadows) {
        this.names = new ClassNameRenderer(
                Objects.requireNonNull(options, "options"),
                Objects.requireNonNull(shadows, "shadows"));
    }

    /**
     * Writes one constant type descriptor.
     *
     * @param descriptor primitive, void, array, class, or interface descriptor
     * @return Java-like type text
     * @throws NullPointerException if {@code descriptor} is {@code null}
     */
    @NotNull
    String type(@NotNull final ClassDesc descriptor) {
        this.appendType(fromDescriptor(Objects.requireNonNull(descriptor, "descriptor")));
        return this.text.toString();
    }

    /**
     * Writes one resolved JVM type.
     *
     * @param type resolved type model
     * @return Java-like type text
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @NotNull
    String type(@NotNull final JvmType type) {
        this.appendType(Objects.requireNonNull(type, "type"));
        return this.text.toString();
    }

    /**
     * Writes a method descriptor with optional name and option-supplied variable arity.
     *
     * @param descriptor method descriptor
     * @param name optional unvalidated name
     * @param varargs whether the last array parameter prints as variable arity
     * @return Java-like method text
     */
    @NotNull
    String method(@NotNull final MethodTypeDesc descriptor,
            @Nullable final String name,
            final boolean varargs) {
        this.appendType(fromDescriptor(descriptor.returnType()));
        this.text.append(' ');
        if (name != null && !name.isEmpty()) {
            this.text.append(name);
        }
        this.text.append('(');
        final List<ClassDesc> parameters = descriptor.parameterList();
        for (int index = 0; index < parameters.size(); index++) {
            if (index > 0) {
                this.text.append(", ");
            }
            final JvmType type = fromDescriptor(parameters.get(index));
            if (varargs && index == parameters.size() - 1 && type instanceof final ArrayType array) {
                this.appendVarargs(array);
            } else {
                this.appendType(type);
            }
        }
        return this.text.append(')').toString();
    }

    /**
     * Writes a resolved method or constructor model.
     *
     * @param method immutable resolved model
     * @return Java-like declaration text
     */
    @NotNull
    String method(@NotNull final MethodModel method) {
        this.appendTypeParameters(method.typeParameters());
        if (!method.typeParameters().isEmpty()) {
            this.text.append(' ');
        }
        if (!method.isConstructor()) {
            this.appendType(method.returnType());
            this.text.append(' ');
        }
        if (method.name() != null && !method.name().isEmpty()) {
            this.text.append(method.name());
        }
        this.text.append('(');
        for (int index = 0; index < method.parameters().size(); index++) {
            if (index > 0) {
                this.text.append(", ");
            }
            final Parameter parameter = method.parameters().get(index);
            if (method.isVarargs() && index == method.parameters().size() - 1
                    && parameter.type() instanceof final ArrayType array) {
                this.appendVarargs(array);
            } else {
                this.appendType(parameter.type());
            }
            if (parameter.name() != null) {
                this.text.append(' ').append(parameter.name());
            }
        }
        this.text.append(')');
        this.appendExceptions(method.exceptionTypes());
        return this.text.toString();
    }

    /**
     * Writes a method parsed directly from a JVM signature string.
     *
     * @param method reader model preserving grammar-admitted bounds
     * @param name optional unvalidated method name
     * @param varargs whether the final array parameter prints as variable arity
     * @return Java-like method text
     */
    @NotNull
    String method(@NotNull final ReadMethod method,
            @Nullable final String name,
            final boolean varargs) {
        this.appendReadTypeParameters(method.typeParameters());
        if (!method.typeParameters().isEmpty()) {
            this.text.append(' ');
        }
        this.appendType(method.result());
        this.text.append(' ');
        if (name != null && !name.isEmpty()) {
            this.text.append(name);
        }
        this.text.append('(');
        for (int index = 0; index < method.parameters().size(); index++) {
            if (index > 0) {
                this.text.append(", ");
            }
            final JvmType parameter = method.parameters().get(index);
            if (varargs && index == method.parameters().size() - 1
                    && parameter instanceof final ArrayType array) {
                this.appendVarargs(array);
            } else {
                this.appendType(parameter);
            }
        }
        this.text.append(')');
        this.appendExceptions(method.exceptions());
        return this.text.toString();
    }

    /**
     * Writes a resolved class or interface header.
     *
     * @param header immutable resolved header
     * @return Java-like header text
     */
    @NotNull
    String classHeader(@NotNull final ClassHeaderModel header) {
        this.text.append(header.kind() == ClassHeaderModel.Kind.CLASS ? "class" : "interface");
        if (header.name() != null) {
            this.text.append(' ').append(header.name());
        }
        if (!header.typeParameters().isEmpty()) {
            if (header.name() == null) {
                this.text.append(' ');
            }
            this.appendTypeParameters(header.typeParameters());
        }
        if (header.kind() == ClassHeaderModel.Kind.CLASS && !isRawObject(header.superclass())) {
            this.text.append(" extends ");
            this.appendType(header.superclass());
        }
        if (!header.interfaces().isEmpty()) {
            this.text.append(header.kind() == ClassHeaderModel.Kind.CLASS ? " implements " : " extends ");
            for (int index = 0; index < header.interfaces().size(); index++) {
                if (index > 0) {
                    this.text.append(", ");
                }
                this.appendType(header.interfaces().get(index));
            }
        }
        return this.text.toString();
    }

    /**
     * Appends one type through an explicit LIFO work list.
     *
     * @param root root model
     * @throws IllegalStateException if the model contains an unsupported type node
     */
    private void appendType(@NotNull final JvmType root) {
        final Deque<Object> pending = new ArrayDeque<>();
        pending.push(root);
        while (!pending.isEmpty()) {
            final Object item = pending.pop();
            switch (item) {
                case final String literal -> this.text.append(literal);
                case final PrimitiveType primitive -> this.text.append(primitive.keyword());
                case final TypeVariable variable -> this.text.append(variable.name());
                case final ArrayType array -> {
                    pending.push("[]".repeat(array.dimensions()));
                    pending.push(array.component());
                }
                case final ClassType classType -> this.pushClass(classType, pending);
                case final TypeArgument.Exact exact -> pending.push(exact.type());
                case final TypeArgument.Wildcard wildcard -> this.pushWildcard(wildcard, pending);
                default -> throw new IllegalStateException("unsupported JVM type printer item: " + item.getClass());
            }
        }
    }

    /**
     * Pushes one class chain and all argument punctuation in reverse output order.
     *
     * @param leaf final class segment
     * @param pending destination work stack
     */
    private void pushClass(@NotNull final ClassType leaf, @NotNull final Deque<Object> pending) {
        final List<ClassType> reverse = new ArrayList<>();
        ClassType current = leaf;
        while (current != null) {
            reverse.add(current);
            current = current.outer();
        }
        final List<Object> ordered = new ArrayList<>();
        for (int reverseIndex = reverse.size() - 1; reverseIndex >= 0; reverseIndex--) {
            final ClassType segment = reverse.get(reverseIndex);
            if (reverseIndex == reverse.size() - 1) {
                ordered.add(this.names.render(segment.desc()));
            } else {
                ordered.add("." + segment.simpleName());
            }
            if (!segment.arguments().isEmpty()) {
                ordered.add("<");
                for (int argumentIndex = 0; argumentIndex < segment.arguments().size(); argumentIndex++) {
                    if (argumentIndex > 0) {
                        ordered.add(", ");
                    }
                    ordered.add(segment.arguments().get(argumentIndex));
                }
                ordered.add(">");
            }
        }
        for (int index = ordered.size() - 1; index >= 0; index--) {
            pending.push(ordered.get(index));
        }
    }

    /**
     * Pushes one wildcard in reverse output order.
     *
     * @param wildcard wildcard argument
     * @param pending destination work stack
     */
    private void pushWildcard(@NotNull final TypeArgument.Wildcard wildcard,
            @NotNull final Deque<Object> pending) {
        if (wildcard.kind() == WildcardKind.UNBOUNDED) {
            pending.push("?");
            return;
        }
        pending.push(Objects.requireNonNull(wildcard.bound(), "wildcard bound"));
        pending.push(wildcard.kind() == WildcardKind.EXTENDS ? "? extends " : "? super ");
    }

    /**
     * Appends model formal parameters in declaration order.
     *
     * @param parameters formal parameters
     */
    private void appendTypeParameters(@NotNull final List<TypeParameter> parameters) {
        if (parameters.isEmpty()) {
            return;
        }
        this.text.append('<');
        for (int index = 0; index < parameters.size(); index++) {
            if (index > 0) {
                this.text.append(", ");
            }
            final TypeParameter parameter = parameters.get(index);
            this.text.append(parameter.name());
            this.appendBounds(parameter.classBound(), List.copyOf(parameter.interfaceBounds()));
        }
        this.text.append('>');
    }

    /**
     * Appends reader formal parameters whose bounds may be arrays or type variables in interface slots.
     *
     * @param parameters reader parameters
     */
    private void appendReadTypeParameters(@NotNull final List<ReadTypeParameter> parameters) {
        if (parameters.isEmpty()) {
            return;
        }
        this.text.append('<');
        for (int index = 0; index < parameters.size(); index++) {
            if (index > 0) {
                this.text.append(", ");
            }
            final ReadTypeParameter parameter = parameters.get(index);
            this.text.append(parameter.name());
            this.appendBounds(parameter.classBound(), parameter.interfaceBounds());
        }
        this.text.append('>');
    }

    /**
     * Appends a Java-like extends clause while suppressing only a lone raw Object bound.
     *
     * @param classBound optional first bound
     * @param interfaceBounds remaining bounds
     */
    private void appendBounds(@Nullable final JvmType classBound,
            @NotNull final List<? extends JvmType> interfaceBounds) {
        final boolean omitObject = classBound instanceof final ClassType classType
                && isRawObject(classType) && interfaceBounds.isEmpty();
        if (omitObject || (classBound == null && interfaceBounds.isEmpty())) {
            return;
        }
        this.text.append(" extends ");
        boolean wrote = false;
        if (classBound != null) {
            this.appendType(classBound);
            wrote = true;
        }
        for (final JvmType interfaceBound : interfaceBounds) {
            if (wrote) {
                this.text.append(" & ");
            }
            this.appendType(interfaceBound);
            wrote = true;
        }
    }

    /**
     * Appends an array as a variable-arity type by replacing only its last dimension.
     *
     * @param array final parameter type
     */
    private void appendVarargs(@NotNull final ArrayType array) {
        this.appendType(array.component());
        if (array.dimensions() > 1) {
            this.text.append("[]".repeat(array.dimensions() - 1));
        }
        this.text.append("...");
    }

    /**
     * Appends declared exception types in their existing order.
     *
     * @param exceptions exception models
     */
    private void appendExceptions(@NotNull final List<? extends JvmType> exceptions) {
        if (exceptions.isEmpty()) {
            return;
        }
        this.text.append(" throws ");
        for (int index = 0; index < exceptions.size(); index++) {
            if (index > 0) {
                this.text.append(", ");
            }
            this.appendType(exceptions.get(index));
        }
    }

    /**
     * Converts a validated constant descriptor to the kit's resolved type shape.
     *
     * @param descriptor primitive, void, array, class, or interface descriptor
     * @return equivalent immutable JVM type
     * @throws IllegalStateException if the descriptor has an unsupported form
     */
    @NotNull
    private static JvmType fromDescriptor(@NotNull final ClassDesc descriptor) {
        final String value = descriptor.descriptorString();
        int dimensions = 0;
        while (value.charAt(dimensions) == '[') {
            dimensions++;
        }
        final JvmType component = switch (value.charAt(dimensions)) {
            case 'Z' -> PrimitiveType.BOOLEAN;
            case 'B' -> PrimitiveType.BYTE;
            case 'C' -> PrimitiveType.CHAR;
            case 'S' -> PrimitiveType.SHORT;
            case 'I' -> PrimitiveType.INT;
            case 'J' -> PrimitiveType.LONG;
            case 'F' -> PrimitiveType.FLOAT;
            case 'D' -> PrimitiveType.DOUBLE;
            case 'V' -> PrimitiveType.VOID;
            case 'L' -> ClassType.of(ClassDesc.ofDescriptor(value.substring(dimensions)));
            default -> throw new IllegalStateException("unsupported constant descriptor: " + value);
        };
        return dimensions == 0 ? component : ArrayType.of(component, dimensions);
    }

    /**
     * Reports whether a class type is exactly raw java.lang.Object.
     *
     * @param type candidate type
     * @return whether the type is the raw Object class
     */
    private static boolean isRawObject(@NotNull final ClassType type) {
        return type.outer() == null && type.arguments().isEmpty()
                && type.desc().descriptorString().equals("Ljava/lang/Object;");
    }

    /**
     * Collects every type-variable spelling reachable from one or more roots without recursion.
     *
     * @param roots root types
     * @return a mutable membership set for further declaration names
     * @throws IllegalStateException if a model contains an unsupported type node
     */
    @NotNull
    static Set<String> shadows(@NotNull final Iterable<? extends JvmType> roots) {
        final Set<String> names = new HashSet<>();
        final Deque<Object> pending = new ArrayDeque<>();
        for (final JvmType root : roots) {
            pending.push(root);
        }
        while (!pending.isEmpty()) {
            final Object item = pending.pop();
            switch (item) {
                case final TypeVariable variable -> names.add(variable.name());
                case final ArrayType array -> pending.push(array.component());
                case final ClassType classType -> {
                    if (classType.outer() != null) {
                        pending.push(classType.outer());
                    }
                    for (final TypeArgument argument : classType.arguments()) {
                        pending.push(argument);
                    }
                }
                case final TypeArgument.Exact exact -> pending.push(exact.type());
                case final TypeArgument.Wildcard wildcard -> {
                    if (wildcard.bound() != null) {
                        pending.push(wildcard.bound());
                    }
                }
                case final PrimitiveType _ -> {
                    // Primitive leaves carry no names.
                }
                default -> throw new IllegalStateException("unsupported shadow-collector item: " + item.getClass());
            }
        }
        return names;
    }

    /**
     * Adds formal names and bound occurrences to a shadow set.
     *
     * @param shadows mutable destination
     * @param parameters model formal parameters
     */
    static void addTypeParameterShadows(@NotNull final Set<String> shadows,
            @NotNull final List<TypeParameter> parameters) {
        final List<JvmType> roots = new ArrayList<>();
        for (final TypeParameter parameter : parameters) {
            shadows.add(parameter.name());
            if (parameter.classBound() != null) {
                roots.add(parameter.classBound());
            }
            roots.addAll(parameter.interfaceBounds());
        }
        shadows.addAll(shadows(roots));
    }

    /**
     * Adds reader formal names and bound occurrences to a shadow set.
     *
     * @param shadows mutable destination
     * @param parameters reader formal parameters
     */
    static void addReadTypeParameterShadows(@NotNull final Set<String> shadows,
            @NotNull final List<ReadTypeParameter> parameters) {
        final List<JvmType> roots = new ArrayList<>();
        for (final ReadTypeParameter parameter : parameters) {
            shadows.add(parameter.name());
            if (parameter.classBound() != null) {
                roots.add(parameter.classBound());
            }
            roots.addAll(parameter.interfaceBounds());
        }
        shadows.addAll(shadows(roots));
    }
}
