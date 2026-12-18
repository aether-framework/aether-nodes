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

import de.splatgames.aether.nodes.jvm.EmittedClass;
import de.splatgames.aether.nodes.jvm.JvmEmitResult;
import de.splatgames.aether.nodes.jvm.JvmEmitter;
import de.splatgames.aether.nodes.jvm.line.LineMapper;
import org.jetbrains.annotations.NotNull;

import java.lang.classfile.ClassFile;
import java.lang.classfile.TypeKind;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.DynamicConstantDesc;
import java.lang.constant.MethodTypeDesc;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Emits and caches the fixed hidden-class implementation used by {@link Trampolines}.
 *
 * <p>The framework-owned cache weakly keys interface classes. Its emitted values contain only emission metadata and
 * class-file data, so they do not retain their keys. Keeping the cache on the framework side, rather than in a
 * {@link ClassValue} attached to a bootstrap interface, allows the complete framework loader to unload.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TrampolineTemplate {

    /**
     * Shared emitter without whole-class verification or hierarchy resolution for branch-free template methods.
     */
    @NotNull
    private static final JvmEmitter EMITTER = JvmEmitter.defaults();

    /**
     * Dynamic constant that obtains the exact target handle from hidden-class data.
     */
    @NotNull
    private static final DynamicConstantDesc<MethodHandle> TARGET = DynamicConstantDesc.ofNamed(
            ConstantDescs.BSM_CLASS_DATA, ConstantDescs.DEFAULT_NAME, ConstantDescs.CD_MethodHandle);

    /**
     * Templates owned by the framework and weakly keyed by interface class.
     *
     * <p>A {@link ClassValue} would attach an {@link EmittedClass} to an interface class that might outlive the
     * framework, such as a bootstrap-loaded interface. This framework-owned weak map instead becomes unreachable with
     * the framework loader, while a collected user interface removes its entry. Access synchronizes the complete
     * lookup and first emission so concurrent callers receive one immutable template for each key.
     */
    @NotNull
    private static final Map<Class<?>, Map<String, EmittedClass>> CACHE = new WeakHashMap<>();

    /**
     * Maximum modified-UTF-8 byte length of a class-file internal name.
     */
    private static final int MAX_INTERNAL_NAME_BYTES = 65_535;

    /**
     * Prevents construction of the template container.
     */
    private TrampolineTemplate() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the immutable template for one interface and anchor package.
     *
     * @param type functional interface implemented by the template
     * @param method selected single abstract method
     * @param packageName anchor package, possibly empty
     * @return the cached immutable emission
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the fixed template is rejected by the emitter
     */
    @NotNull
    static EmittedClass of(@NotNull final Class<?> type, @NotNull final Method method,
                           @NotNull final String packageName) {
        synchronized (CACHE) {
            final Map<String, EmittedClass> byPackage = CACHE.computeIfAbsent(type, ignored -> new HashMap<>());
            return byPackage.computeIfAbsent(packageName, key -> emit(type, method, key));
        }
    }

    /**
     * Chooses the descriptive template simple name when it is representable in a class file.
     *
     * <p>The length check uses class-file modified UTF-8: NUL consumes two bytes, ASCII consumes one, characters
     * through U+07FF consume two, and every other UTF-16 unit consumes three, including each surrogate.
     *
     * @param packageName binary package name, possibly empty
     * @param interfaceSimpleName interface simple name
     * @return {@code Trampoline$<simple-name>} when valid and within the byte limit, otherwise {@code Trampoline}
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static String simpleClassName(@NotNull final String packageName, @NotNull final String interfaceSimpleName) {
        final String candidate = "Trampoline$" + interfaceSimpleName;
        try {
            ClassDesc.of(packageName, candidate);
        } catch (final IllegalArgumentException exception) {
            return "Trampoline";
        }
        final String internalName = packageName.isEmpty()
                ? candidate
                : packageName.replace('.', '/') + '/' + candidate;
        return fitsModifiedUtf8(internalName) ? candidate : "Trampoline";
    }

    /**
     * Emits one immutable branch-free implementation template.
     *
     * @param type functional interface implemented by the class
     * @param method selected interface method
     * @param packageName anchor package, possibly empty
     * @return the complete emitted template
     * @throws IllegalStateException if the emitter rejects the fixed template
     */
    @NotNull
    private static EmittedClass emit(@NotNull final Class<?> type, @NotNull final Method method,
                                     @NotNull final String packageName) {
        final MethodType methodType = MethodType.methodType(method.getReturnType(), method.getParameterTypes());
        final MethodTypeDesc descriptor = MethodTypeDesc.ofDescriptor(methodType.toMethodDescriptorString());
        final ClassDesc name = ClassDesc.of(packageName, simpleClassName(packageName, type.getSimpleName()));
        final JvmEmitResult result = EMITTER.emit(name, LineMapper.none(), classBuilder -> classBuilder
                .withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL | ClassFile.ACC_SUPER | ClassFile.ACC_SYNTHETIC)
                .withInterfaceSymbols(ClassDesc.ofDescriptor(type.descriptorString()))
                .withMethodBody(
                        ConstantDescs.INIT_NAME,
                        ConstantDescs.MTD_void,
                        ClassFile.ACC_PUBLIC,
                        code -> code.aload(0)
                                .invokespecial(
                                        ConstantDescs.CD_Object,
                                        ConstantDescs.INIT_NAME,
                                        ConstantDescs.MTD_void)
                                .return_())
                .withMethodBody(
                        method.getName(),
                        descriptor,
                        ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL,
                        code -> {
                            code.ldc(TARGET);
                            final int[] slot = {1};
                            for (final ClassDesc parameter : descriptor.parameterList()) {
                                final TypeKind kind = TypeKind.from(parameter);
                                code.loadLocal(kind, slot[0]);
                                slot[0] += kind.slotSize();
                            }
                            code.invokevirtual(ConstantDescs.CD_MethodHandle, "invokeExact", descriptor);
                            code.return_(TypeKind.from(descriptor.returnType()));
                        }));
        return switch (result) {
            case JvmEmitResult.Emitted emitted -> emitted.emitted();
            case JvmEmitResult.Failed failed -> throw new IllegalStateException(
                    "trampoline template for " + type.getName() + " was rejected: "
                            + failed.diagnostic().message().toPlainString());
        };
    }

    /**
     * Tests an internal name against the class-file modified-UTF-8 byte limit without allocating encoded bytes.
     *
     * @param value internal name to count
     * @return whether the encoded length is at most 65,535 bytes
     */
    private static boolean fitsModifiedUtf8(@NotNull final String value) {
        int bytes = 0;
        for (int index = 0; index < value.length(); index++) {
            final char character = value.charAt(index);
            if (character >= '\u0001' && character <= '\u007f') {
                bytes++;
            } else if (character <= '߿') {
                bytes += 2;
            } else {
                bytes += 3;
            }
            if (bytes > MAX_INTERNAL_NAME_BYTES) {
                return false;
            }
        }
        return true;
    }
}
