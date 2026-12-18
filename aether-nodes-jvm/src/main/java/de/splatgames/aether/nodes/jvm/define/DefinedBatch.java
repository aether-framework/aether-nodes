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

import de.splatgames.aether.nodes.jvm.internal.ClassFileFailures;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.lang.constant.ClassDesc;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Groups classes produced by one definition operation in ascending binary-name order.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=isolatedBatch :
 * final ClassDesc mainName = ClassDesc.of("example.gen.Main");
 * final ClassDesc helperName = ClassDesc.of("example.gen.Helper");
 * final EmittedClass helper = JvmEmitter.defaults().emit(
 *         helperName, classBuilder -> classBuilder
 *                 .withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL)
 *                 .withMethodBody(
 *                         "value", MethodTypeDesc.of(ConstantDescs.CD_int),
 *                         ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
 *                         code -> code.bipush(7).ireturn())).emittedOrThrow();
 * final EmittedClass main = JvmEmitter.defaults().emit(
 *         mainName, classBuilder -> classBuilder
 *                 .withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL)
 *                 .withMethodBody(
 *                         "run", MethodTypeDesc.of(ConstantDescs.CD_int),
 *                         ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
 *                         code -> code.invokestatic(
 *                                 helperName, "value", MethodTypeDesc.of(ConstantDescs.CD_int)).ireturn()))
 *         .emittedOrThrow();
 * final DefinedBatch batch = ClassDefiner.isolatedLoader(JvmDefineSnippets.class.getClassLoader())
 *         .defineAll(List.of(main, helper));
 * return (int) batch.get(mainName)
 *         .findStatic("run", MethodTypeDesc.of(ConstantDescs.CD_int)).invokeExact();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * <p>{@link #classes()} preserves ascending binary-name order and is unmodifiable. {@link #get(ClassDesc)} indexes the
 * stable nominal descriptor, never a hidden class's VM-specific name. An empty batch retains the loader that would have
 * defined its classes.
 *
 * <p>For hidden classes, {@link #loader()} is the anchor class's loader. For isolated classes, it is the newly created
 * batch loader and keeps all classes in the batch reachable. Hidden classes cannot refer to other hidden classes in the
 * batch by nominal name; use {@link ClassDefiner#isolatedLoader(ClassLoader)} for cross-referencing generated classes.
 *
 * <h2>Thread safety</h2>
 * <p>Instances are immutable and safe to share between threads. Equality is identity-based.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ClassDefiner#defineAll(List)
 */
public final class DefinedBatch {

    /**
     * Loader that owns, or can see, every defined class in the batch.
     */
    @NotNull
    private final ClassLoader loader;

    /**
     * Definitions in ascending binary-name order.
     */
    @NotNull
    private final @Unmodifiable List<DefinedClass> classes;

    /**
     * Definitions indexed by nominal descriptor text.
     */
    @NotNull
    private final Map<String, DefinedClass> byDescriptor;

    /**
     * Stores one package-owned completed batch.
     *
     * @param loader the non-bootstrap loader associated with the batch
     * @param classesInNameOrder definitions in ascending binary-name order
     * @throws NullPointerException if an argument or class element is {@code null}
     */
    DefinedBatch(@NotNull final ClassLoader loader, @NotNull final List<DefinedClass> classesInNameOrder) {
        this.loader = Objects.requireNonNull(loader, "loader");
        this.classes = List.copyOf(Objects.requireNonNull(classesInNameOrder, "classesInNameOrder"));
        final Map<String, DefinedClass> index = new LinkedHashMap<>();
        for (final DefinedClass defined : this.classes) {
            index.put(defined.emitted().name().descriptorString(), defined);
        }
        this.byDescriptor = Map.copyOf(index);
    }

    /**
     * Returns the loader associated with every definition in the batch.
     *
     * @return the isolated batch loader or the hidden anchor's loader
     */
    @NotNull
    @Contract(pure = true)
    public ClassLoader loader() {
        return this.loader;
    }

    /**
     * Returns the class with the requested nominal descriptor.
     *
     * @param name the emitted class-or-interface descriptor
     * @return the matching definition
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if the nominal class is absent
     */
    @NotNull
    @Contract(pure = true)
    public DefinedClass get(@NotNull final ClassDesc name) {
        Objects.requireNonNull(name, "name");
        final DefinedClass defined = this.byDescriptor.get(name.descriptorString());
        if (defined == null) {
            throw new IllegalArgumentException(
                    "class " + ClassFileFailures.binaryName(name) + " is not in this batch");
        }
        return defined;
    }

    /**
     * Returns all definitions in ascending binary-name order.
     *
     * @return an unmodifiable list, possibly empty
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<DefinedClass> classes() {
        return this.classes;
    }

    /**
     * Returns a bounded loader and class-count summary.
     *
     * @return the loader name or loader class followed by the batch size
     */
    @NotNull
    @Override
    public String toString() {
        final String loaderName = this.loader.getName();
        final String display = loaderName == null ? this.loader.getClass().getName() : loaderName;
        return "DefinedBatch[" + display + ", " + this.classes.size() + " classes]";
    }
}
