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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.kit.jvmsig.ConstructorShape;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.classfile.ClassSignature;
import java.lang.classfile.MethodSignature;
import java.lang.classfile.Signature;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes model construction and checks JDK descriptor/signature round trips for every accepted value.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JvmTypeFuzzTest {

    /**
     * Maximum generated wrapper depth.
     */
    private static final int MAX_DEPTH = 16;

    /**
     * Maximum generated method parameter count.
     */
    private static final int MAX_PARAMETERS = 8;

    @FuzzTest
    void typesAreValidOrRejected(@NotNull final FuzzedDataProvider data) {
        final JvmType type = tryBuildType(data, true);
        if (type == null) {
            return;
        }

        final String descriptor = type.descriptorString();
        final String signature = type.signatureString();
        assertThat(ClassDesc.ofDescriptor(descriptor)).isEqualTo(type.erasure());
        assertThat(Signature.parseFrom(signature).signatureString()).isEqualTo(signature);
        if (!(type instanceof PrimitiveType)) {
            assertThat(type.hashCode()).isEqualTo(signature.hashCode());
        }
        assertThat(copyType(type)).isEqualTo(type);
        assertThat(type.toString().length()).isLessThanOrEqualTo(541);
    }

    @FuzzTest
    void methodsAreValidOrRejected(@NotNull final FuzzedDataProvider data) {
        final JvmType returnType = tryBuildType(data, true);
        if (returnType == null) {
            return;
        }
        final MethodModel.Builder builder = MethodModel.builder(returnType);
        if (data.consumeBoolean()) {
            final TypeVariable thrown = new TypeVariable("X", ConstantDescs.CD_Exception);
            builder.typeParameter(new TypeParameter("X", ClassType.of(ConstantDescs.CD_Exception), List.of()));
            builder.parameter(thrown, "x");
            builder.exception(thrown);
        }
        final int additionalTypeParameters = data.consumeInt(0, 2);
        for (int index = 0; index < additionalTypeParameters; index++) {
            final String name = "T" + index;
            if (index == 0 && data.consumeBoolean()) {
                builder.typeParameter(new TypeParameter(
                        name,
                        null,
                        List.of(ClassType.of(ClassDesc.of("java.lang.Runnable")))));
            } else if (index > 0 && data.consumeBoolean()) {
                builder.typeParameter(new TypeParameter(
                        name,
                        new TypeVariable("T" + (index - 1), ConstantDescs.CD_Object),
                        List.of()));
            } else {
                builder.typeParameter(TypeParameter.unbounded(name));
            }
        }
        final int parameterCount = data.consumeInt(0, MAX_PARAMETERS);
        for (int index = 0; index < parameterCount; index++) {
            final JvmType parameterType = tryBuildType(data, false);
            if (parameterType == null) {
                return;
            }
            try {
                builder.parameter(parameterType, "p" + index);
            } catch (final IllegalArgumentException exception) {
                return;
            }
        }
        if (data.consumeBoolean()) {
            builder.varargs(data.consumeBoolean());
        }
        if (data.consumeBoolean()) {
            final int shape = data.consumeInt(0, 2);
            final ConstructorShape constructorShape = switch (shape) {
                case 0 -> ConstructorShape.PLAIN;
                case 1 -> ConstructorShape.INNER;
                default -> ConstructorShape.ENUM;
            };
            final ClassDesc outer = constructorShape == ConstructorShape.INNER ? ClassDesc.of("gen.Outer") : null;
            builder.constructor(constructorShape, outer);
        }
        final int exceptionCount = data.consumeInt(0, 2);
        for (int index = 0; index < exceptionCount; index++) {
            builder.exception(ClassType.of(data.consumeBoolean()
                    ? ConstantDescs.CD_Exception
                    : ClassDesc.of("java.io.IOException")));
        }

        final MethodModel method;
        try {
            method = builder.build();
        } catch (final IllegalArgumentException exception) {
            return;
        }
        assertThat(MethodTypeDesc.ofDescriptor(method.descriptorString()).descriptorString())
                .isEqualTo(method.descriptorString());
        assertThat(MethodSignature.parseFrom(method.signatureString()).signatureString())
                .isEqualTo(method.signatureString());
        assertThat(method.signatureAttribute()).isEqualTo(
                needsSignatureAttribute(method) ? method.signatureString() : null);
        assertThat(JvmLimits.parameterSlots(method, true)).isLessThanOrEqualTo(256);
    }

    @FuzzTest
    void typeParametersAreValidOrRejected(@NotNull final FuzzedDataProvider data) {
        final String name = data.consumeString(8);
        final ClassDesc erasure = data.consumeBoolean() ? ConstantDescs.CD_Number : ConstantDescs.CD_Object;
        final TypeParameter parameter;
        try {
            parameter = switch (data.consumeInt(0, 2)) {
                case 0 -> new TypeParameter(
                        name,
                        null,
                        List.of(ClassType.of(ClassDesc.of("java.lang.Runnable"))));
                case 1 -> new TypeParameter(name, new TypeVariable("U", erasure), List.of());
                default -> new TypeParameter(name, ClassType.of(erasure), List.of());
            };
        } catch (final IllegalArgumentException exception) {
            return;
        }
        final String signature = "<" + parameter.signatureString() + ">Ljava/lang/Object;";
        assertThat(ClassSignature.parseFrom(signature).signatureString()).isEqualTo(signature);
    }

    /**
     * Reports whether javac emits a method Signature attribute for a resolved model.
     *
     * @param method the successfully built method model
     * @return whether the attribute must contain the complete generic signature
     */
    private static boolean needsSignatureAttribute(@NotNull final MethodModel method) {
        if (!method.typeParameters().isEmpty() || method.returnType().isGeneric()
                || method.constructorShape() == ConstructorShape.ENUM) {
            return true;
        }
        for (final Parameter parameter : method.parameters()) {
            if (parameter.type().isGeneric()) {
                return true;
            }
        }
        for (final JvmType exceptionType : method.exceptionTypes()) {
            if (exceptionType instanceof TypeVariable) {
                return true;
            }
        }
        return false;
    }

    /**
     * Builds a bounded random type and returns {@code null} when any generated model fragment is invalid.
     *
     * @param data the fuzz byte provider
     * @param allowVoid whether the initial primitive may be void
     * @return an accepted type, or {@code null} for an intentionally rejected construction
     */
    @Nullable
    private static JvmType tryBuildType(@NotNull final FuzzedDataProvider data,
            final boolean allowVoid) {
        JvmType current;
        try {
            final int base = data.consumeInt(0, 3);
            if (base == 0) {
                final PrimitiveType[] primitives = PrimitiveType.values();
                final int upper = allowVoid ? primitives.length - 1 : primitives.length - 2;
                current = primitives[data.consumeInt(0, upper)];
            } else if (base == 1) {
                final String descriptor = "L" + data.consumeString(16) + ";";
                current = ClassType.of(ClassDesc.ofDescriptor(descriptor));
            } else if (base == 2) {
                final ClassDesc erasure = data.consumeBoolean() ? ConstantDescs.CD_Object : ConstantDescs.CD_Number;
                current = new TypeVariable(data.consumeString(8), erasure);
            } else {
                final ClassType outer = ClassType.parameterized(
                        ClassDesc.of("gen.Outer"), TypeArgument.exact(ClassType.of(ConstantDescs.CD_String)));
                current = ClassType.member(outer, "In", TypeArgument.exact(ClassType.of(ConstantDescs.CD_Integer)));
            }
        } catch (final IllegalArgumentException exception) {
            return null;
        }

        final int depth = data.consumeInt(0, MAX_DEPTH);
        for (int index = 0; index < depth; index++) {
            try {
                final int wrapper = data.consumeInt(0, 4);
                if (wrapper == 0) {
                    current = ArrayType.of(current, data.consumeInt(-1, 256));
                } else if (wrapper == 1) {
                    current = ClassType.parameterized(ConstantDescs.CD_List, TypeArgument.exact(current));
                } else if (wrapper == 2) {
                    current = ClassType.parameterized(
                            ConstantDescs.CD_List, TypeArgument.extendsBound(current));
                } else if (wrapper == 3) {
                    current = ClassType.parameterized(
                            ConstantDescs.CD_List, TypeArgument.superBound(current));
                } else {
                    final ClassType outer = ClassType.parameterized(
                            ClassDesc.of("gen.Outer"), TypeArgument.exact(ClassType.of(ConstantDescs.CD_String)));
                    current = current instanceof PrimitiveType
                            ? ClassType.member(outer, "In")
                            : ClassType.member(outer, "In", TypeArgument.exact(current));
                }
            } catch (final IllegalArgumentException exception) {
                return null;
            }
        }
        return current;
    }

    /**
     * Rebuilds a model iteratively so fuzz equality does not compare an object with itself.
     *
     * @param root the model to copy
     * @return an independently allocated structural copy, except immutable primitive constants
     */
    @NotNull
    private static JvmType copyType(@NotNull final JvmType root) {
        final IdentityHashMap<Object, Object> copies = new IdentityHashMap<>();
        final ArrayDeque<Work> work = new ArrayDeque<>();
        work.push(new Work(root, false));
        while (!work.isEmpty()) {
            final Work item = work.pop();
            final Object node = item.node();
            if (copies.containsKey(node)) {
                continue;
            }
            if (node instanceof PrimitiveType) {
                copies.put(node, node);
            } else if (!item.expanded()) {
                work.push(new Work(node, true));
                pushChildren(work, node);
            } else if (node instanceof final TypeVariable variable) {
                copies.put(node, new TypeVariable(variable.name(), variable.erasure()));
            } else if (node instanceof final ArrayType array) {
                copies.put(node, new ArrayType((JvmType) copies.get(array.component()), array.dimensions()));
            } else if (node instanceof final TypeArgument.Exact exact) {
                copies.put(node, TypeArgument.exact((JvmType) copies.get(exact.type())));
            } else if (node instanceof final TypeArgument.Wildcard wildcard) {
                final JvmType bound = wildcard.bound() == null ? null : (JvmType) copies.get(wildcard.bound());
                copies.put(node, new TypeArgument.Wildcard(wildcard.kind(), bound));
            } else if (node instanceof final ClassType classType) {
                final List<TypeArgument> arguments = new ArrayList<>();
                for (final TypeArgument argument : classType.arguments()) {
                    arguments.add((TypeArgument) copies.get(argument));
                }
                final ClassType outer = classType.outer() == null ? null : (ClassType) copies.get(classType.outer());
                copies.put(node, new ClassType(outer, classType.desc(), arguments));
            }
        }
        return (JvmType) copies.get(root);
    }

    /**
     * Pushes child nodes in reverse dependency order for post-order reconstruction.
     *
     * @param work the reconstruction stack
     * @param node the parent node
     */
    private static void pushChildren(@NotNull final ArrayDeque<Work> work, @NotNull final Object node) {
        if (node instanceof final ArrayType array) {
            work.push(new Work(array.component(), false));
        } else if (node instanceof final TypeArgument.Exact exact) {
            work.push(new Work(exact.type(), false));
        } else if (node instanceof final TypeArgument.Wildcard wildcard && wildcard.bound() != null) {
            work.push(new Work(wildcard.bound(), false));
        } else if (node instanceof final ClassType classType) {
            if (classType.outer() != null) {
                work.push(new Work(classType.outer(), false));
            }
            for (final TypeArgument argument : classType.arguments()) {
                work.push(new Work(argument, false));
            }
        }
    }

    /**
     * Marks a model node before and after its children are copied.
     *
     * @param node the model node
     * @param expanded whether all child copies are available
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Work(@NotNull Object node, boolean expanded) {
    }
}
