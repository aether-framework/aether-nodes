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

package de.splatgames.aether.nodes.jvm.trampoline;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.jvm.EmittedClass;
import de.splatgames.aether.nodes.jvm.JvmEmitter;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Exercises arbitrary bounded forwarding descriptors through generated interfaces and anchors.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TrampolinesFuzzTest {

    /**
     * Parameter kinds available to generated descriptors.
     */
    @NotNull
    private static final Class<?>[] PARAMETER_TYPES = {
            int.class,
            long.class,
            float.class,
            double.class,
            boolean.class,
            byte.class,
            char.class,
            short.class,
            Object.class,
            int[].class
    };

    /**
     * Return kinds, including void.
     */
    @NotNull
    private static final Class<?>[] RETURN_TYPES = {
            int.class,
            long.class,
            float.class,
            double.class,
            boolean.class,
            byte.class,
            char.class,
            short.class,
            Object.class,
            int[].class,
            void.class
    };

    /**
     * Stable array-valued return constant.
     */
    @NotNull
    private static final int[] ARRAY_RESULT = {7};

    /**
     * Last arguments observed by the adapted recording handle.
     */
    @NotNull
    private static final AtomicReference<Object[]> RECORDED = new AtomicReference<>();

    @FuzzTest
    void forwardsArguments(@NotNull final byte[] data) throws Throwable {
        final Class<?> returnType = RETURN_TYPES[byteAt(data, 0) % RETURN_TYPES.length];
        final int requested = data.length < 2 ? 0 : byteAt(data, 1) % 61;
        final List<Class<?>> parameterTypes = new ArrayList<>(requested);
        final int[] slots = {0};
        for (int index = 0; index < requested; index++) {
            final Class<?> parameter = PARAMETER_TYPES[byteAt(data, index + 2) % PARAMETER_TYPES.length];
            final int width = parameter == long.class || parameter == double.class ? 2 : 1;
            if (slots[0] + width > 250) {
                break;
            }
            parameterTypes.add(parameter);
            slots[0] += width;
        }
        final MethodType methodType = MethodType.methodType(returnType, parameterTypes);
        final ClassDesc interfaceName = ClassDesc.of("fz", "Fn");
        final EmittedClass interfaceClass = emitInterface(interfaceName, methodType);
        final TrampolineFixtures.GeneratedBatch fixture = TrampolineFixtures.generatedBatch(
                ClassDesc.of("fz", "Anchor"), List.of(interfaceClass));
        final Class<?> type = fixture.batch().get(interfaceName).type();
        final MethodHandle target = recordingTarget(methodType);
        final Object function = implementRaw(fixture.anchor(), type, target);
        final MethodHandle call = MethodHandles.publicLookup().findVirtual(type, "m", methodType);
        final List<Object> arguments = new ArrayList<>(parameterTypes.size() + 1);
        arguments.add(function);
        final Object[] expectedArguments = new Object[parameterTypes.size()];
        for (int index = 0; index < parameterTypes.size(); index++) {
            final Object value = value(parameterTypes.get(index), byteAt(data, index + 67));
            arguments.add(value);
            expectedArguments[index] = value;
        }

        RECORDED.set(null);
        final Object result = call.invokeWithArguments(arguments);
        final Object[] recorded = RECORDED.get();
        assertThat(recorded).hasSize(expectedArguments.length);
        for (int index = 0; index < expectedArguments.length; index++) {
            if (expectedArguments[index] instanceof int[]) {
                assertThat(recorded[index]).isSameAs(expectedArguments[index]);
            } else if (expectedArguments[index] instanceof Double expected) {
                assertThat(Double.compare((double) recorded[index], expected)).isZero();
            } else if (expectedArguments[index] instanceof Float expected) {
                assertThat(Float.compare((float) recorded[index], expected)).isZero();
            } else {
                assertThat(recorded[index]).isEqualTo(expectedArguments[index]);
            }
        }
        final Object expectedResult = constant(returnType);
        if (expectedResult instanceof int[]) {
            assertThat(result).isSameAs(expectedResult);
        } else {
            assertThat(result).isEqualTo(expectedResult);
        }
    }

    /**
     * Emits one public generated functional interface.
     *
     * @param name nominal interface name
     * @param type reflected method type
     * @return complete emitted interface
     */
    @NotNull
    private static EmittedClass emitInterface(@NotNull final ClassDesc name, @NotNull final MethodType type) {
        final ClassDesc returnType = descriptor(type.returnType());
        final ClassDesc[] parameters = type.parameterList().stream()
                .map(TrampolinesFuzzTest::descriptor)
                .toArray(ClassDesc[]::new);
        final MethodTypeDesc methodType = MethodTypeDesc.of(returnType, parameters);
        return JvmEmitter.defaults().emit(name, classBuilder -> classBuilder
                .withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_INTERFACE | ClassFile.ACC_ABSTRACT)
                .withMethod(
                        "m", methodType, ClassFile.ACC_PUBLIC | ClassFile.ACC_ABSTRACT,
                        methodBuilder -> {
                        }))
                .emittedOrThrow();
    }

    /**
     * Builds an exact target that records all arguments before returning a fixed literal.
     *
     * @param type generated interface method type
     * @return exact recording target
     * @throws NoSuchMethodException if the local recorder method is unexpectedly absent
     * @throws IllegalAccessException if the local recorder method is unexpectedly inaccessible
     */
    @NotNull
    private static MethodHandle recordingTarget(@NotNull final MethodType type)
            throws NoSuchMethodException, IllegalAccessException {
        final MethodHandle recorder = MethodHandles.lookup().findStatic(
                        TrampolinesFuzzTest.class,
                        "record",
                        MethodType.methodType(void.class, Object[].class))
                .asCollector(Object[].class, type.parameterCount())
                .asType(MethodType.methodType(void.class, type.parameterList()));
        final MethodHandle result = type.returnType() == void.class
                ? MethodHandles.empty(MethodType.methodType(void.class))
                : MethodHandles.constant(type.returnType(), constant(type.returnType()));
        final MethodHandle withArguments = MethodHandles.dropArguments(result, 0, type.parameterList());
        return MethodHandles.foldArguments(withArguments, recorder);
    }

    /**
     * Stores one invocation's boxed arguments.
     *
     * @param values invocation arguments in descriptor order
     */
    private static void record(@NotNull final Object[] values) {
        RECORDED.set(values);
    }

    /**
     * Converts a reflected class to the matching nominal or primitive descriptor.
     *
     * @param type reflected method component
     * @return constant descriptor
     */
    @NotNull
    private static ClassDesc descriptor(@NotNull final Class<?> type) {
        if (type == void.class) {
            return ConstantDescs.CD_void;
        }
        if (type == int.class) {
            return ConstantDescs.CD_int;
        }
        if (type == long.class) {
            return ConstantDescs.CD_long;
        }
        if (type == float.class) {
            return ConstantDescs.CD_float;
        }
        if (type == double.class) {
            return ConstantDescs.CD_double;
        }
        if (type == boolean.class) {
            return ConstantDescs.CD_boolean;
        }
        if (type == byte.class) {
            return ConstantDescs.CD_byte;
        }
        if (type == char.class) {
            return ConstantDescs.CD_char;
        }
        if (type == short.class) {
            return ConstantDescs.CD_short;
        }
        return ClassDesc.ofDescriptor(type.descriptorString());
    }

    /**
     * Produces one deterministic boxed value of a requested parameter kind.
     *
     * @param type requested parameter class
     * @param bits fuzz-derived unsigned byte
     * @return boxed primitive or reference value
     */
    @NotNull
    private static Object value(@NotNull final Class<?> type, final int bits) {
        if (type == int.class) {
            return bits - 128;
        }
        if (type == long.class) {
            return (long) bits - 128L;
        }
        if (type == float.class) {
            return (bits - 128) / 4.0f;
        }
        if (type == double.class) {
            return (bits - 128) / 8.0;
        }
        if (type == boolean.class) {
            return (bits & 1) != 0;
        }
        if (type == byte.class) {
            return (byte) bits;
        }
        if (type == char.class) {
            return (char) bits;
        }
        if (type == short.class) {
            return (short) (bits * 17);
        }
        if (type == Object.class) {
            return "v" + bits;
        }
        return new int[] {bits};
    }

    /**
     * Returns the fixed result value for one return class.
     *
     * @param type return class
     * @return boxed primitive, reference constant or {@code null} for void
     */
    @Nullable
    private static Object constant(@NotNull final Class<?> type) {
        if (type == void.class) {
            return null;
        }
        if (type == int.class) {
            return 99;
        }
        if (type == long.class) {
            return 99L;
        }
        if (type == float.class) {
            return 9.5f;
        }
        if (type == double.class) {
            return -0.0;
        }
        if (type == boolean.class) {
            return true;
        }
        if (type == byte.class) {
            return (byte) -7;
        }
        if (type == char.class) {
            return 'é';
        }
        if (type == short.class) {
            return (short) 300;
        }
        if (type == Object.class) {
            return "result";
        }
        return ARRAY_RESULT;
    }

    /**
     * Reads an unsigned byte cyclically, or zero from empty input.
     *
     * @param data fuzz input
     * @param index requested logical index
     * @return unsigned byte value in {@code 0..255}
     */
    private static int byteAt(@NotNull final byte[] data, final int index) {
        return data.length == 0 ? 0 : Byte.toUnsignedInt(data[index % data.length]);
    }

    /**
     * Calls the generic API for a generated interface known only at run time.
     *
     * @param anchor generated definition authority
     * @param type generated interface
     * @param target exact forwarding target
     * @return hidden implementation instance
     */
    @NotNull
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static Object implementRaw(@NotNull final de.splatgames.aether.nodes.jvm.define.DefinerAnchor anchor,
            @NotNull final Class<?> type,
            @NotNull final MethodHandle target) {
        return Trampolines.implement(anchor, (Class) type, target);
    }
}
