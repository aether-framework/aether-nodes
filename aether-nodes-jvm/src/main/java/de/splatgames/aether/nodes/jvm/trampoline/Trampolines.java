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
import de.splatgames.aether.nodes.jvm.define.ClassDefiner;
import de.splatgames.aether.nodes.jvm.define.ClassDefinitionException;
import de.splatgames.aether.nodes.jvm.define.DefinedClass;
import de.splatgames.aether.nodes.jvm.define.DefinerAnchor;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.io.Serializable;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.StringJoiner;
import java.util.TreeMap;

/**
 * Implements a functional interface by invoking an exactly typed method handle through a hidden-class template.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=implementTrampoline :
 * final MethodHandle add = MethodHandles.lookup().findStatic(
 *         Math.class, "addExact", MethodType.methodType(int.class, int.class, int.class));
 * final IntBinaryOperator operator = Trampolines.implement(
 *         DefinerAnchor.framework(), IntBinaryOperator.class, add);
 * return operator.applyAsInt(40, 2);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Adapting the target</h2>
 * <p>The target must already have the erased type of the interface method. Callers adapt a more specific handle before
 * implementation:
 * <!-- @formatter:off -->
 * {@snippet lang=java id=adaptTrampolineTarget :
 * final MethodHandle parse = MethodHandles.lookup().findStatic(
 *         Integer.class, "parseInt", MethodType.methodType(int.class, String.class));
 * @SuppressWarnings("unchecked")
 * final ToIntFunction<String> parser = Trampolines.implement(
 *         DefinerAnchor.framework(), ToIntFunction.class,
 *         parse.asType(MethodType.methodType(int.class, Object.class)));
 * return parser.applyAsInt("42");
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * <p>The requested type must be a visible and accessible non-hidden, non-sealed interface that does not extend
 * {@link Serializable}. Its public methods must contain exactly one distinct abstract name and descriptor after the
 * exact public {@link Object} descriptors {@code equals(Object)}, {@code hashCode()} and {@code toString()} are
 * removed.
 * Duplicate inherited declarations of the same descriptor count once. A covariant pair with distinct descriptors is
 * rejected; redeclaring the method in the sub-interface lets javac supply the bridge when appropriate.
 *
 * <p>The interface, each non-primitive parameter or array element type, and the non-primitive return or array element
 * type must resolve to the same {@link Class} through the anchor loader. Each must also share the anchor's run-time
 * package or be public in its class file and exported from a module readable by the anchor module. Validation walks the
 * interface's public methods linearly and reports at most eight method descriptors in an ambiguity message.
 *
 * <p>Every call to {@link #implement(DefinerAnchor, Class, MethodHandle)} returns a new immutable object of a new
 * public, final, synthetic, non-strong hidden class in the anchor package. Its single emitted method passes every
 * argument to {@link MethodHandle#invokeExact(Object...)} unchanged and returns the target result. Target exceptions
 * propagate unchanged, including checked exceptions absent from the interface declaration. Interface default methods
 * work normally. The three overridable {@link Object} methods keep identity semantics even when the interface
 * redeclares them; {@code toString()} includes the hidden class name.
 *
 * <p>The hidden class retains the target strongly as class data while the class or an instance remains reachable. The
 * class can unload afterwards. Hidden frames are omitted from throwable stack traces. Serializable interfaces are
 * rejected because no class loader can resolve a hidden class name during deserialization.
 *
 * <h2>Thread safety</h2>
 * <p>Static operations and the template cache are thread-safe. A returned instance is immutable and has the same thread
 * safety as its target handle and the state reached by that handle.
 *
 * <h2>Performance</h2>
 * <p>Each implementation call defines one hidden class; callers reuse the returned instance rather than implementing
 * per invocation. Template bytes are built once per interface and anchor package. The dynamic constant exposes the
 * target as a JIT constant in the generated method.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DefinerAnchor
 * @see ClassDefiner#hidden(DefinerAnchor)
 */
@ApiStatus.Experimental
public final class Trampolines {

    /**
     * Exact key of the overridable public {@code Object.equals(Object)} method.
     */
    @NotNull
    private static final String OBJECT_EQUALS = "equals(Ljava/lang/Object;)Z";

    /**
     * Exact key of the overridable public {@code Object.hashCode()} method.
     */
    @NotNull
    private static final String OBJECT_HASH_CODE = "hashCode()I";

    /**
     * Exact key of the overridable public {@code Object.toString()} method.
     */
    @NotNull
    private static final String OBJECT_TO_STRING = "toString()Ljava/lang/String;";

    /**
     * Maximum distinct methods rendered in an ambiguity message.
     */
    private static final int MAX_REPORTED_METHODS = 8;

    /**
     * Prevents construction of the static facade.
     */
    private Trampolines() {
        throw new AssertionError("no instances");
    }

    /**
     * Creates a hidden implementation of one functional interface over an exact method-handle target.
     *
     * <p>Validation order is stable: nulls in parameter order; interface, hidden, sealed and serializable shape;
     * abstract-method count; exact target type; then visibility and access for the interface, parameters and return
     * type.
     * A class rejected by the VM after these predictable checks becomes {@link ClassDefinitionException} with
     * {@code AN0729}.
     *
     * @param <I> implemented interface type
     * @param anchor package, loader and module authority for the hidden class
     * @param type functional interface to implement
     * @param target handle whose type exactly equals the erased interface method type
     * @return a new immutable hidden-class instance
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code type} is not an eligible functional interface, the target type
     *         differs, or the interface or a descriptor type is not visible and accessible from the anchor
     * @throws ClassDefinitionException if the VM rejects a class that passed validation, including a loader-constraint
     *         violation
     * @throws IllegalStateException if the fixed emitted template lacks its public no-argument constructor
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static <I> I implement(@NotNull final DefinerAnchor anchor, @NotNull final Class<I> type,
                                  @NotNull final MethodHandle target) {
        Objects.requireNonNull(anchor, "anchor");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(target, "target");

        if (!type.isInterface()) {
            throw new IllegalArgumentException(type.getTypeName() + " is not an interface");
        }
        if (type.isHidden()) {
            throw new IllegalArgumentException(
                    "interface " + type.getName() + " is hidden and cannot be named by a trampoline");
        }
        if (type.isSealed()) {
            throw new IllegalArgumentException(
                    "interface " + type.getName() + " is sealed and does not permit a trampoline");
        }
        if (Serializable.class.isAssignableFrom(type)) {
            throw new IllegalArgumentException(
                    "interface " + type.getName()
                            + " extends java.io.Serializable, but a trampoline instance can never be deserialized");
        }

        final Method method = abstractMethod(type);
        final MethodType expected = MethodType.methodType(method.getReturnType(), method.getParameterTypes());
        if (!target.type().equals(expected)) {
            throw new IllegalArgumentException(
                    "target type " + target.type() + " does not match " + expected + " of " + type.getName() + '.'
                            + method.getName() + "; adapt the target with asType");
        }

        requireAccessibleTypes(anchor, type, method);
        final EmittedClass template = TrampolineTemplate.of(type, method, anchor.packageName());
        final DefinedClass defined = ClassDefiner.hidden(anchor).define(template, target);
        try {
            final MethodHandle constructor = defined.lookup().findConstructor(
                    defined.type(), MethodType.methodType(void.class));
            try {
                final Object instance = constructor.invoke();
                return type.cast(instance);
            } catch (final RuntimeException | Error exception) {
                throw exception;
            } catch (final Throwable exception) {
                throw missingConstructor(template, exception);
            }
        } catch (final NoSuchMethodException | IllegalAccessException exception) {
            throw missingConstructor(template, exception);
        }
    }

    /**
     * Selects the sole distinct abstract method after exact {@code Object} descriptor filtering.
     *
     * @param type interface whose inherited public methods are inspected
     * @return the selected representative declaration
     * @throws IllegalArgumentException if no abstract method or more than one distinct descriptor remains
     */
    @NotNull
    private static Method abstractMethod(@NotNull final Class<?> type) {
        final Map<String, Method> methods = new TreeMap<>();
        for (final Method method : type.getMethods()) {
            if (Modifier.isAbstract(method.getModifiers())) {
                final String key = methodKey(method);
                if (!isObjectMethod(key)) {
                    methods.putIfAbsent(key, method);
                }
            }
        }
        if (methods.isEmpty()) {
            throw new IllegalArgumentException("interface " + type.getName() + " has no abstract method");
        }
        if (methods.size() > 1) {
            final StringJoiner listed = new StringJoiner(", ");
            int count = 0;
            for (final Method method : methods.values()) {
                if (count == MAX_REPORTED_METHODS) {
                    break;
                }
                listed.add(method.getName() + MethodType.methodType(
                        method.getReturnType(), method.getParameterTypes()));
                count++;
            }
            final String suffix = methods.size() > MAX_REPORTED_METHODS ? ", ..." : "";
            throw new IllegalArgumentException(
                    "interface " + type.getName() + " has " + methods.size()
                            + " abstract methods, expected exactly one: " + listed + suffix);
        }
        return methods.values().iterator().next();
    }

    /**
     * Returns the deterministic abstract-method key consisting of name and JVM descriptor.
     *
     * @param method reflected public interface method
     * @return method name immediately followed by its descriptor
     */
    @NotNull
    private static String methodKey(@NotNull final Method method) {
        return method.getName() + MethodType.methodType(
                method.getReturnType(), method.getParameterTypes()).toMethodDescriptorString();
    }

    /**
     * Tests whether a key is one of the three overridable public {@code Object} methods.
     *
     * @param key method name and descriptor
     * @return whether the declaration receives the inherited identity implementation
     */
    private static boolean isObjectMethod(@NotNull final String key) {
        return OBJECT_EQUALS.equals(key) || OBJECT_HASH_CODE.equals(key) || OBJECT_TO_STRING.equals(key);
    }

    /**
     * Validates interface and descriptor classes in their specified deterministic order.
     *
     * @param anchor authority from which the generated class is defined
     * @param type implemented interface
     * @param method selected abstract method
     * @throws IllegalArgumentException if a checked class is not visible as the same class or is inaccessible
     */
    private static void requireAccessibleTypes(@NotNull final DefinerAnchor anchor, @NotNull final Class<?> type,
                                               @NotNull final Method method) {
        final Set<Class<?>> checked = Collections.newSetFromMap(new IdentityHashMap<>());
        requireAccessible(anchor, type, "interface", checked);
        for (final Class<?> parameter : method.getParameterTypes()) {
            requireAccessible(anchor, parameter, "type", checked);
        }
        requireAccessible(anchor, method.getReturnType(), "type", checked);
    }

    /**
     * Checks one array-reduced reference class once against loader visibility and JVMS accessibility.
     *
     * @param anchor authority from which the generated class is defined
     * @param candidate interface or descriptor type, possibly primitive or array
     * @param what message prefix, either {@code interface} or {@code type}
     * @param checked identity set of classes already validated
     * @throws IllegalArgumentException if the reduced reference class is not visible as itself or is inaccessible
     */
    private static void requireAccessible(@NotNull final DefinerAnchor anchor, @NotNull final Class<?> candidate,
                                          @NotNull final String what, @NotNull final Set<Class<?>> checked) {
        final Class<?> value = elementType(candidate);
        if (value.isPrimitive() || !checked.add(value)) {
            return;
        }
        final Class<?> anchorClass = anchor.anchorClass();
        final ClassLoader anchorLoader = Objects.requireNonNull(anchorClass.getClassLoader(), "anchor loader");
        boolean visible = false;
        try {
            visible = Class.forName(value.getName(), false, anchorLoader) == value;
        } catch (final ClassNotFoundException | LinkageError ignored) {
            // The deterministic API error below describes both absence and linkage failure as invisibility.
        }
        if (!visible) {
            throw new IllegalArgumentException(
                    what + ' ' + value.getTypeName() + " is not visible as the same class from the loader of anchor "
                            + anchorClass.getName());
        }

        final boolean sameRuntimePackage = value.getClassLoader() == anchorLoader
                && value.getPackageName().equals(anchor.packageName());
        final boolean publicInClassFile = (value.getModifiers() & (Modifier.PUBLIC | Modifier.PROTECTED)) != 0;
        final Module anchorModule = anchorClass.getModule();
        final Module valueModule = value.getModule();
        final boolean moduleAccessible = anchorModule.canRead(valueModule)
                && valueModule.isExported(value.getPackageName(), anchorModule);
        if (!sameRuntimePackage && !(publicInClassFile && moduleAccessible)) {
            throw new IllegalArgumentException(
                    what + ' ' + value.getTypeName() + " is not accessible from package "
                            + displayPackage(anchor.packageName()) + " of anchor " + anchorClass.getName());
        }
    }

    /**
     * Reduces nested arrays to their element class.
     *
     * @param type reflected descriptor class
     * @return innermost component type, or {@code type} when it is not an array
     */
    @NotNull
    private static Class<?> elementType(@NotNull final Class<?> type) {
        Class<?> value = type;
        while (value.isArray()) {
            value = value.getComponentType();
        }
        return value;
    }

    /**
     * Creates the invariant-failure exception for a missing template constructor.
     *
     * @param template emitted template whose constructor lookup failed
     * @param cause lookup or invocation failure
     * @return an internal-contract exception retaining the cause
     */
    @NotNull
    private static IllegalStateException missingConstructor(@NotNull final EmittedClass template,
                                                            @NotNull final Throwable cause) {
        return new IllegalStateException(
                "trampoline template " + binaryName(template) + " has no public no-argument constructor", cause);
    }

    /**
     * Converts a nominal class descriptor to its binary name.
     *
     * @param emitted template carrying the nominal descriptor
     * @return binary name with dots between package segments
     */
    @NotNull
    private static String binaryName(@NotNull final EmittedClass emitted) {
        final String descriptor = emitted.name().descriptorString();
        return descriptor.substring(1, descriptor.length() - 1).replace('/', '.');
    }

    /**
     * Renders the unnamed package explicitly for validation messages.
     *
     * @param packageName anchor package, possibly empty
     * @return package name or {@code (unnamed package)}
     */
    @NotNull
    private static String displayPackage(@NotNull final String packageName) {
        return packageName.isEmpty() ? "(unnamed package)" : packageName;
    }
}
