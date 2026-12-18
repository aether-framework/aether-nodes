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
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.lang.invoke.MethodHandles;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Defines emitted classes either as unloadable hidden classes or in a child-first isolated batch loader.
 *
 * <h2>Usage</h2>
 * <p>The hidden strategy is the default for a generated class that does not refer to another generated class by name:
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
 * <h2>Strategies</h2>
 * <p>{@link Hidden} defines linked, non-strong hidden classes through a validated anchor lookup. Definition never
 * initializes generated code. Hidden batch members have no nominal runtime name and therefore cannot link to each other
 * by name. {@link IsolatedLoader} defines a child-first batch whose members can refer to each other by nominal name. It
 * loads every member eagerly but the VM links them lazily, so verification may fail at method lookup or execution.
 *
 * <p>A definition failure becomes {@link ClassDefinitionException} with {@code AN0729}. Null arguments and strategy
 * misuse remain {@link NullPointerException} or {@link IllegalArgumentException}. The input list is copied and checked
 * completely before the first class is defined. Definitions proceed in ascending binary-name order; if one fails,
 * already defined classes may remain temporarily reachable only through VM internals and can be unloaded.
 *
 * <h2>Performance</h2>
 * <p>{@link #defineAll(List)} is linear in the caller-owned list size apart from name sorting. No cancellation overload
 * is needed because the operation walks only that in-memory list and each VM definition call is indivisible.
 *
 * <h2>Thread safety</h2>
 * <p>Implementations are immutable and safe to share. Independent definition calls may run concurrently.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DefinerAnchor
 */
public sealed interface ClassDefiner permits ClassDefiner.Hidden, ClassDefiner.IsolatedLoader {

    /**
     * Creates a non-strong hidden-class definer without nestmate access.
     *
     * @param anchor the package and loader authority for generated classes
     * @return a new immutable hidden definer
     * @throws NullPointerException if {@code anchor} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static ClassDefiner hidden(@NotNull final DefinerAnchor anchor) {
        return new Hidden(anchor, Set.of());
    }

    /**
     * Creates a hidden-class definer with explicit VM class options.
     *
     * <p>The options are copied. Omitting {@link MethodHandles.Lookup.ClassOption#STRONG} allows the class to unload
     * when no class, lookup or handle remains reachable. {@link MethodHandles.Lookup.ClassOption#NESTMATE} grants
     * access to the otherwise empty anchor nest.
     *
     * @param anchor the package and loader authority for generated classes
     * @param options hidden-class options to copy
     * @return a new immutable hidden definer
     * @throws NullPointerException if {@code anchor}, {@code options} or an option is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    static ClassDefiner hidden(@NotNull final DefinerAnchor anchor,
                               @NotNull final Set<MethodHandles.Lookup.ClassOption> options) {
        return new Hidden(anchor, options);
    }

    /**
     * Creates a definer that owns one new child-first loader per batch.
     *
     * @param parent the loader used for names outside each generated batch
     * @return a new immutable isolated-loader definer
     * @throws NullPointerException if {@code parent} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static ClassDefiner isolatedLoader(@NotNull final ClassLoader parent) {
        return new IsolatedLoader(parent);
    }

    /**
     * Defines one emitted class without running its static initializer.
     *
     * <p>Class data is supported only by a hidden definer. Hidden definition links the class eagerly. Isolated
     * definition loads it eagerly but allows the VM to link it lazily.
     *
     * @param emitted the immutable class bytes and mapping to define
     * @param classData class data for {@code ConstantDescs.BSM_CLASS_DATA}, or {@code null} for none
     * @return the defined class and its lookup
     * @throws NullPointerException if {@code emitted} is {@code null}
     * @throws IllegalArgumentException if the strategy rejects the emitted package or non-null class data
     * @throws ClassDefinitionException if the VM rejects the class during definition or loading
     * @throws IllegalStateException if an isolated batch name is not defined by its generated loader
     */
    @NotNull
    DefinedClass define(@NotNull final EmittedClass emitted, @Nullable final Object classData);

    /**
     * Defines a checked batch in ascending binary-name order without class data.
     *
     * @param classes emitted classes to copy and define
     * @return the loader and definitions in ascending binary-name order
     * @throws NullPointerException if {@code classes} or an element is {@code null}
     * @throws IllegalArgumentException if names are duplicated or the selected strategy rejects a name
     * @throws ClassDefinitionException if the VM rejects a class during definition or loading
     */
    @NotNull
    DefinedBatch defineAll(@NotNull final List<EmittedClass> classes);

    /**
     * Copies, deduplicates and sorts one batch before a strategy acquires VM resources.
     *
     * @param classes caller-owned emitted classes
     * @return an owned list in ascending binary-name order
     * @throws NullPointerException if {@code classes} or an element is {@code null}
     * @throws IllegalArgumentException if two elements have the same nominal descriptor
     */
    @NotNull
    private static List<EmittedClass> sortedUnique(@NotNull final List<EmittedClass> classes) {
        final List<EmittedClass> copy = new ArrayList<>(List.copyOf(Objects.requireNonNull(classes, "classes")));
        copy.sort(Comparator.comparing(emitted -> ClassFileFailures.binaryName(emitted.name())));
        String previous = null;
        for (final EmittedClass emitted : copy) {
            final String descriptor = emitted.name().descriptorString();
            if (descriptor.equals(previous)) {
                throw new IllegalArgumentException(
                        "duplicate class " + ClassFileFailures.binaryName(emitted.name()));
            }
            previous = descriptor;
        }
        return copy;
    }

    /**
     * Defines classes through a full-privilege anchor lookup as non-strong hidden classes by default.
     *
     * <p>Each emitted package must exactly equal {@link DefinerAnchor#packageName()}. The VM links a hidden class
     * during definition but does not initialize it. Call
     * {@code defined.lookup().ensureInitialized(defined.type())} when eager initialization is required. Batch members
     * cannot refer to each other by name because hidden classes have no nominal runtime names.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see ClassDefiner#hidden(DefinerAnchor, Set)
     */
    final class Hidden implements ClassDefiner {

        /**
         * Validated lookup authority.
         */
        @NotNull
        private final DefinerAnchor anchor;

        /**
         * Owned unmodifiable hidden-class options.
         */
        @NotNull
        private final @Unmodifiable Set<MethodHandles.Lookup.ClassOption> options;

        /**
         * Stores one hidden-class definition policy.
         *
         * @param anchor the validated anchor
         * @param options options to copy
         * @throws NullPointerException if an argument or option is {@code null}
         */
        private Hidden(@NotNull final DefinerAnchor anchor,
                       @NotNull final Set<MethodHandles.Lookup.ClassOption> options) {
            this.anchor = Objects.requireNonNull(anchor, "anchor");
            this.options = Set.copyOf(Objects.requireNonNull(options, "options"));
        }

        /**
         * Returns the authority used for every definition.
         *
         * @return the validated immutable anchor
         */
        @NotNull
        @Contract(pure = true)
        public DefinerAnchor anchor() {
            return this.anchor;
        }

        /**
         * Returns the hidden-class options supplied at construction.
         *
         * @return an unmodifiable defensive copy, possibly empty
         */
        @NotNull
        @Unmodifiable
        @Contract(pure = true)
        public Set<MethodHandles.Lookup.ClassOption> options() {
            return this.options;
        }

        /**
         * Defines and links one hidden class without initializing it.
         *
         * @param emitted the immutable class bytes and mapping
         * @param classData optional non-null class data
         * @return the hidden class and its full-privilege original lookup
         * @throws NullPointerException if {@code emitted} is {@code null}
         * @throws IllegalArgumentException if the emitted package differs from the anchor package
         * @throws ClassDefinitionException if the VM rejects the class
         */
        @NotNull
        @Override
        public DefinedClass define(@NotNull final EmittedClass emitted, @Nullable final Object classData) {
            Objects.requireNonNull(emitted, "emitted");
            this.requireAnchorPackage(emitted);
            final byte[] bytes = emitted.bytes();
            final MethodHandles.Lookup.ClassOption[] optionArray = this.options.stream()
                    .sorted(Comparator.comparing(MethodHandles.Lookup.ClassOption::name))
                    .toArray(MethodHandles.Lookup.ClassOption[]::new);
            final MethodHandles.Lookup definedLookup;
            try {
                definedLookup = classData == null
                        ? this.anchor.lookup().defineHiddenClass(bytes, false, optionArray)
                        : this.anchor.lookup().defineHiddenClassWithClassData(bytes, classData, false, optionArray);
            } catch (final LinkageError | IllegalAccessException | IllegalArgumentException exception) {
                throw new ClassDefinitionException(emitted.name(), exception);
            }
            return new DefinedClass(definedLookup.lookupClass(), definedLookup, emitted);
        }

        /**
         * Defines package-checked hidden classes in ascending binary-name order.
         *
         * @param classes emitted classes to copy and define
         * @return the hidden definitions and anchor loader
         * @throws NullPointerException if {@code classes} or an element is {@code null}
         * @throws IllegalArgumentException if names are duplicated or a package differs from the anchor package
         * @throws ClassDefinitionException if the VM rejects a class
         */
        @NotNull
        @Override
        public DefinedBatch defineAll(@NotNull final List<EmittedClass> classes) {
            final List<EmittedClass> ordered = ClassDefiner.sortedUnique(classes);
            for (final EmittedClass emitted : ordered) {
                this.requireAnchorPackage(emitted);
            }
            final List<DefinedClass> defined = new ArrayList<>(ordered.size());
            for (final EmittedClass emitted : ordered) {
                defined.add(this.define(emitted, null));
            }
            final ClassLoader loader = Objects.requireNonNull(
                    this.anchor.anchorClass().getClassLoader(), "anchor loader");
            return new DefinedBatch(loader, defined);
        }

        /**
         * Enforces the VM rule that a hidden class shares its lookup class's package.
         *
         * @param emitted the class to check before any VM definition call
         * @throws IllegalArgumentException if the packages differ
         */
        private void requireAnchorPackage(@NotNull final EmittedClass emitted) {
            final String actual = emitted.name().packageName();
            final String required = this.anchor.packageName();
            if (!actual.equals(required)) {
                throw new IllegalArgumentException(
                        "class " + ClassFileFailures.binaryName(emitted.name()) + " must be in package "
                                + displayPackage(required) + " of the anchor "
                                + this.anchor.anchorClass().getName() + " to be defined as a hidden class");
            }
        }

        /**
         * Returns a stable anchor and option summary.
         *
         * @return the anchor class followed by option names in ascending order
         */
        @NotNull
        @Override
        public String toString() {
            final List<String> optionNames = this.options.stream()
                    .map(MethodHandles.Lookup.ClassOption::name)
                    .sorted()
                    .toList();
            return "ClassDefiner.Hidden[" + this.anchor.anchorClass().getName() + ", " + optionNames + "]";
        }
    }

    /**
     * Defines each batch in a fresh named loader that is child-first only for the batch's own names.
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
     * <p>Batch classes may refer to one another by nominal name. They form runtime packages owned by the new loader and
     * receive no package-private access to parent-loader classes with equal package names. Classes are loaded eagerly
     * with initialization disabled and linked lazily by the VM.
     * {@link DefinedClass#findStatic(String, java.lang.constant.MethodTypeDesc)} therefore exposes a verification
     * failure as {@link ClassDefinitionException}; execution can still expose a
     * {@link LinkageError}. Public lookup permits public static methods of public generated classes only.
     *
     * <p>Throwable traces retain generated frames in the form
     * {@code aether-generated-N//p.C.m(<generated>:17)}. The loader and all batch classes can unload together after no
     * class, batch, lookup or handle remains reachable. Instances are immutable and thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see ClassDefiner#isolatedLoader(ClassLoader)
     */
    final class IsolatedLoader implements ClassDefiner {

        /**
         * Parent used for names outside a generated batch.
         */
        @NotNull
        private final ClassLoader parent;

        /**
         * Stores one isolated-loader policy.
         *
         * @param parent the loader used for dependencies
         * @throws NullPointerException if {@code parent} is {@code null}
         */
        private IsolatedLoader(@NotNull final ClassLoader parent) {
            this.parent = Objects.requireNonNull(parent, "parent");
        }

        /**
         * Returns the loader used for dependencies outside each generated batch.
         *
         * @return the non-null parent loader
         */
        @NotNull
        @Contract(pure = true)
        public ClassLoader parent() {
            return this.parent;
        }

        /**
         * Defines one class in a fresh isolated loader without class data.
         *
         * @param emitted the immutable class bytes and mapping
         * @param classData must be {@code null}
         * @return the sole loaded definition
         * @throws NullPointerException if {@code emitted} is {@code null}
         * @throws IllegalArgumentException if {@code classData} is non-null or the name is prohibited
         * @throws ClassDefinitionException if loading fails
         * @throws IllegalStateException if the generated loader does not define the emitted name
         */
        @NotNull
        @Override
        public DefinedClass define(@NotNull final EmittedClass emitted, @Nullable final Object classData) {
            Objects.requireNonNull(emitted, "emitted");
            if (classData != null) {
                throw new IllegalArgumentException("class data needs a hidden-class definer");
            }
            return this.defineAll(List.of(emitted)).classes().getFirst();
        }

        /**
         * Loads a checked generated batch through one fresh child-first loader without initialization.
         *
         * @param classes emitted classes to copy and load
         * @return the isolated loader and loaded classes in ascending binary-name order
         * @throws NullPointerException if {@code classes} or an element is {@code null}
         * @throws IllegalArgumentException if names are duplicated or a class is in a {@code java.*} package
         * @throws ClassDefinitionException if loading a batch class fails
         * @throws IllegalStateException if a batch name is not defined by the child-first generated loader
         */
        @NotNull
        @Override
        public DefinedBatch defineAll(@NotNull final List<EmittedClass> classes) {
            final List<EmittedClass> ordered = ClassDefiner.sortedUnique(classes);
            final Map<String, EmittedClass> byName = new LinkedHashMap<>();
            for (final EmittedClass emitted : ordered) {
                final String binaryName = ClassFileFailures.binaryName(emitted.name());
                if (binaryName.startsWith("java.")) {
                    throw new IllegalArgumentException("class " + binaryName + " is in a prohibited package");
                }
                byName.put(binaryName, emitted);
            }
            final GeneratedClassLoader loader = new GeneratedClassLoader(this.parent, byName);
            final List<DefinedClass> defined = new ArrayList<>(ordered.size());
            for (final EmittedClass emitted : ordered) {
                final String binaryName = ClassFileFailures.binaryName(emitted.name());
                final Class<?> type;
                try {
                    type = Class.forName(binaryName, false, loader);
                } catch (final LinkageError | ClassNotFoundException exception) {
                    throw new ClassDefinitionException(emitted.name(), exception);
                }
                if (type.getClassLoader() != loader) {
                    throw new IllegalStateException(
                            "generated class " + binaryName + " was not defined by its batch loader");
                }
                defined.add(new DefinedClass(type, MethodHandles.publicLookup().in(type), emitted));
            }
            return new DefinedBatch(loader, defined);
        }

        /**
         * Returns the configured parent summary without creating a generated loader.
         *
         * @return the parent enclosed in {@code ClassDefiner.IsolatedLoader[...]}
         */
        @NotNull
        @Override
        public String toString() {
            return "ClassDefiner.IsolatedLoader[" + this.parent + "]";
        }
    }

    /**
     * Formats the unnamed package explicitly in validation messages.
     *
     * @param packageName a package name, possibly empty
     * @return the package name or {@code (unnamed package)}
     */
    @NotNull
    private static String displayPackage(@NotNull final String packageName) {
        return packageName.isEmpty() ? "(unnamed package)" : packageName;
    }
}
