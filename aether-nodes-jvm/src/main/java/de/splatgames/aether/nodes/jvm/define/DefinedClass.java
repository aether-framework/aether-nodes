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

package de.splatgames.aether.nodes.jvm.define;

import de.splatgames.aether.nodes.jvm.EmittedClass;
import de.splatgames.aether.nodes.jvm.internal.ClassFileFailures;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.lang.constant.MethodTypeDesc;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Objects;

/**
 * Retains one VM-defined class together with its lookup and immutable emission metadata.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=defineHidden :
 * final DefinerAnchor anchor = DefinerAnchor.framework();
 * final EmittedClass emitted = JvmEmitter.defaults().emit(
 *         ClassDesc.of(anchor.packageName(), "Answer"), classBuilder -> classBuilder.withMethodBody(
 *                 "next", MethodTypeDesc.of(ConstantDescs.CD_long, ConstantDescs.CD_long),
 *                 ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
 *                 code -> code.lload(0).lconst_1().ladd().lreturn())).emittedOrThrow();
 * final DefinedClass defined = ClassDefiner.hidden(anchor).define(emitted, null);
 * return (long) defined.findStatic(
 *         "next", MethodTypeDesc.of(ConstantDescs.CD_long, ConstantDescs.CD_long)).invokeExact(41L);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * <p>A hidden definition retains the full-privilege original lookup returned by the VM. An isolated-loader definition
 * retains {@link MethodHandles#publicLookup()} narrowed to the defined class, so only public static methods of public
 * classes are accessible. {@link #findStatic(String, MethodTypeDesc)} resolves descriptor classes through the defined
 * class's loader and does not initialize the class; invoking the returned handle performs active use.
 *
 * <p>Never expose {@link #lookup()}, {@link #type()} or a full-privilege handle to untrusted guest values. Retaining
 * this value or a handle obtained from it keeps the class and its defining loader reachable. A non-strong hidden class
 * can be unloaded after those references are released.
 *
 * <h2>Thread safety</h2>
 * <p>Instances are immutable and safe to share between threads. Equality is identity-based.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ClassDefiner
 */
public final class DefinedClass {

    /**
     * VM class retained strongly for the value's lifetime.
     */
    @NotNull
    private final Class<?> type;

    /**
     * Lookup with the access level established by the selected definer.
     */
    @NotNull
    private final MethodHandles.Lookup lookup;

    /**
     * Stable nominal bytes and source mapping used for definition.
     */
    @NotNull
    private final EmittedClass emitted;

    /**
     * Creates one package-owned definition value.
     *
     * @param type the VM-defined class
     * @param lookup the lookup associated with that class
     * @param emitted the immutable emission used to define it
     * @throws NullPointerException if an argument is {@code null}
     */
    DefinedClass(@NotNull final Class<?> type, @NotNull final MethodHandles.Lookup lookup,
                 @NotNull final EmittedClass emitted) {
        this.type = Objects.requireNonNull(type, "type");
        this.lookup = Objects.requireNonNull(lookup, "lookup");
        this.emitted = Objects.requireNonNull(emitted, "emitted");
    }

    /**
     * Returns the VM class, including hidden-class identity when applicable.
     *
     * @return the strongly retained defined class
     */
    @NotNull
    @Contract(pure = true)
    public Class<?> type() {
        return this.type;
    }

    /**
     * Returns the lookup established by the selected definition strategy.
     *
     * <p>Hidden classes have the full-privilege original lookup returned by the VM. Isolated classes have a public
     * lookup narrowed to their type; its modes are unconditional for a public class and empty for a non-public class.
     *
     * @return the immutable lookup associated with the defined class
     */
    @NotNull
    @Contract(pure = true)
    public MethodHandles.Lookup lookup() {
        return this.lookup;
    }

    /**
     * Returns the immutable bytes and source mapping supplied to the VM.
     *
     * @return the retained emission
     */
    @NotNull
    @Contract(pure = true)
    public EmittedClass emitted() {
        return this.emitted;
    }

    /**
     * Finds an accessible static method using a descriptor resolved through the defined class's loader.
     *
     * <p>The returned handle has exactly the resolved method type. A lazy verification or dependency-linkage failure in
     * an isolated class becomes {@link ClassDefinitionException} with {@code AN0729}. A missing or inaccessible method,
     * and a descriptor whose types cannot be resolved, indicate caller misuse and become
     * {@link IllegalArgumentException}. The lookup alone does not initialize the class.
     *
     * @param name the JVM method name
     * @param type the nominal method descriptor
     * @return a handle whose type is the resolved descriptor
     * @throws NullPointerException if {@code name} or {@code type} is {@code null}
     * @throws IllegalArgumentException if the descriptor cannot be resolved or no accessible static method has that
     *         name and type
     * @throws ClassDefinitionException if linking the defined class fails
     */
    @NotNull
    public MethodHandle findStatic(@NotNull final String name, @NotNull final MethodTypeDesc type) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(type, "type");
        final String descriptor = type.descriptorString();
        final String binaryName = ClassFileFailures.binaryName(this.emitted.name());
        final MethodType resolved;
        try {
            resolved = MethodType.fromMethodDescriptorString(descriptor, this.type.getClassLoader());
        } catch (final TypeNotPresentException | IllegalArgumentException exception) {
            throw new IllegalArgumentException(
                    "cannot resolve " + descriptor + " from the loader of " + binaryName + ": "
                            + ClassFileFailures.message(exception), exception);
        }
        try {
            return this.lookup.findStatic(this.type, name, resolved);
        } catch (final NoSuchMethodException | IllegalAccessException exception) {
            if (exception.getCause() instanceof LinkageError linkage
                    && !(linkage instanceof IncompatibleClassChangeError)) {
                throw new ClassDefinitionException(this.emitted.name(), linkage);
            }
            throw new IllegalArgumentException(
                    binaryName + " has no accessible static method " + name + descriptor, exception);
        } catch (final LinkageError linkage) {
            throw new ClassDefinitionException(this.emitted.name(), linkage);
        }
    }

    /**
     * Returns a stable nominal summary that omits hidden-class VM addresses.
     *
     * @return the emitted binary name and definition strategy
     */
    @NotNull
    @Override
    public String toString() {
        final String binaryName = ClassFileFailures.binaryName(this.emitted.name());
        return "DefinedClass[" + binaryName + (this.type.isHidden() ? ", hidden]" : ", isolated]");
    }
}
