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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.emit.literal.JavaLiterals;
import de.splatgames.aether.nodes.jvm.EmittedClass;
import de.splatgames.aether.nodes.jvm.JvmEmitter;
import de.splatgames.aether.nodes.jvm.define.ClassDefiner;
import de.splatgames.aether.nodes.jvm.define.DefinerAnchor;
import de.splatgames.aether.nodes.jvm.trampoline.TrampolineFixtures.A;
import de.splatgames.aether.nodes.jvm.trampoline.TrampolineFixtures.B;
import de.splatgames.aether.nodes.jvm.trampoline.TrampolineFixtures.CacheFunction;
import de.splatgames.aether.nodes.jvm.trampoline.TrampolineFixtures.CX;
import de.splatgames.aether.nodes.jvm.trampoline.TrampolineFixtures.CZ;
import de.splatgames.aether.nodes.jvm.trampoline.TrampolineFixtures.CZ2;
import de.splatgames.aether.nodes.jvm.trampoline.TrampolineFixtures.DefaultFunction;
import de.splatgames.aether.nodes.jvm.trampoline.TrampolineFixtures.E;
import de.splatgames.aether.nodes.jvm.trampoline.TrampolineFixtures.H;
import de.splatgames.aether.nodes.jvm.trampoline.TrampolineFixtures.InheritedSerialFunction;
import de.splatgames.aether.nodes.jvm.trampoline.TrampolineFixtures.Kinds;
import de.splatgames.aether.nodes.jvm.trampoline.TrampolineFixtures.Marker;
import de.splatgames.aether.nodes.jvm.trampoline.TrampolineFixtures.Nine;
import de.splatgames.aether.nodes.jvm.trampoline.TrampolineFixtures.NullableFunction;
import de.splatgames.aether.nodes.jvm.trampoline.TrampolineFixtures.ObjectMethods;
import de.splatgames.aether.nodes.jvm.trampoline.TrampolineFixtures.SealedFunction;
import de.splatgames.aether.nodes.jvm.trampoline.TrampolineFixtures.SealedSerialFunction;
import de.splatgames.aether.nodes.jvm.trampoline.TrampolineFixtures.SerialFunction;
import de.splatgames.aether.nodes.jvm.trampoline.TrampolineFixtures.Two;
import de.splatgames.aether.nodes.jvm.trampoline.TrampolineFixtures.VarargsFunction;
import de.splatgames.aether.nodes.jvm.trampoline.TrampolineFixtures.VoidAction;
import de.splatgames.aether.nodes.jvm.trampoline.TrampolineFixtures.Wide127;
import de.splatgames.aether.nodes.jvm.trampoline.TrampolineFixtures.X;
import de.splatgames.aether.nodes.jvm.trampoline.TrampolineFixtures.Y;
import de.splatgames.aether.nodes.jvm.trampoline.TrampolineFixtures.Z;
import de.splatgames.aether.nodes.jvm.trampoline.fixture.Token;
import de.splatgames.aether.nodes.jvm.trampoline.fixture.TokenFunction;
import de.splatgames.aether.nodes.jvm.trampoline.fixture.TrampolineAnchor;
import de.splatgames.aether.nodes.jvm.trampoline.secret.SecretTypes;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.ref.WeakReference;
import java.net.URL;
import java.net.URLClassLoader;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.IntBinaryOperator;
import java.util.function.IntUnaryOperator;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies functional-interface validation, access checks, forwarding and hidden-class lifecycle.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TrampolinesTest {

    /**
     * Values observed by the every-kind target.
     */
    @NotNull
    private static final AtomicReference<List<Object>> RECORDED_KINDS = new AtomicReference<>();

    @Test
    @DisplayName("an IntBinaryOperator invokes its exact target and preserves arithmetic failures")
    void implementsIntBinaryOperator() throws Throwable {
        final MethodHandle add = MethodHandles.lookup().findStatic(
                Math.class, "addExact", MethodType.methodType(int.class, int.class, int.class));
        final IntBinaryOperator operator = Trampolines.implement(
                DefinerAnchor.framework(), IntBinaryOperator.class, add);

        assertAll(
                () -> assertThat(operator.applyAsInt(40, 2)).isEqualTo(42),
                () -> assertThatThrownBy(() -> operator.applyAsInt(Integer.MAX_VALUE, 1))
                        .isInstanceOf(ArithmeticException.class)
                        .hasMessage("integer overflow"));
    }

    @Test
    @DisplayName("a target with a different method type is rejected before definition")
    void rejectsWrongTargetType() {
        final MethodHandle target = MethodHandles.dropArguments(
                MethodHandles.identity(long.class), 1, long.class);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> Trampolines.implement(
                        DefinerAnchor.framework(), IntBinaryOperator.class, target))
                .withMessageContaining("(long,long)long")
                .withMessageContaining("(int,int)int")
                .withMessageContaining("asType");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("nonInterfaces")
    @DisplayName("classes, primitives, arrays, enums and records are not interfaces")
    void rejectsNonInterfaces(@NotNull final Class<?> type) {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> implementRaw(
                        DefinerAnchor.framework(), type, MethodHandles.empty(MethodType.methodType(void.class))))
                .withMessage(type.getTypeName() + " is not an interface");
    }

    @Test
    @DisplayName("hidden interfaces are rejected before abstract-method selection")
    void rejectsHiddenInterface() {
        final DefinerAnchor anchor = DefinerAnchor.framework();
        final ClassDesc name = ClassDesc.of(anchor.packageName(), "HiddenMarker");
        final EmittedClass emitted = emitInterface(name, List.of());
        final Class<?> hidden = ClassDefiner.hidden(anchor).define(emitted, null).type();

        assertThatIllegalArgumentException()
                .isThrownBy(() -> implementRaw(
                        anchor, hidden, MethodHandles.empty(MethodType.methodType(void.class))))
                .withMessageContaining("hidden");
    }

    @Test
    @DisplayName("sealed interfaces are rejected before VM definition")
    void rejectsSealedInterface() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Trampolines.implement(
                        DefinerAnchor.framework(), SealedFunction.class, MethodHandles.identity(int.class)))
                .withMessageContaining("sealed");
    }

    @Test
    @DisplayName("sealed validation precedes serializable validation")
    void rejectsSealedSerializableInterfaceBeforeSerializability() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Trampolines.implement(
                        DefinerAnchor.framework(), SealedSerialFunction.class, MethodHandles.identity(int.class)))
                .withMessageContaining("sealed")
                .withMessageNotContaining("Serializable");
    }

    @Test
    @DisplayName("directly and indirectly serializable interfaces are rejected")
    void rejectsSerializableInterface() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> Trampolines.implement(
                                DefinerAnchor.framework(), SerialFunction.class,
                                MethodHandles.identity(int.class)))
                        .withMessageContaining("java.io.Serializable"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> Trampolines.implement(
                                DefinerAnchor.framework(), InheritedSerialFunction.class,
                                MethodHandles.identity(int.class)))
                        .withMessageContaining("java.io.Serializable"));
    }

    @Test
    @DisplayName("marker and default-winning interfaces have no abstract method")
    void rejectsNoAbstractMethod() {
        final MethodHandle empty = MethodHandles.empty(MethodType.methodType(void.class));

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> Trampolines.implement(
                                DefinerAnchor.framework(), Marker.class, empty))
                        .withMessageContaining("has no abstract method"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> Trampolines.implement(
                                DefinerAnchor.framework(), H.class, empty))
                        .withMessageContaining("has no abstract method"));
    }

    @Test
    @DisplayName("two abstract methods are listed in deterministic order")
    void rejectsTwoAbstractMethods() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Trampolines.implement(
                        DefinerAnchor.framework(), Two.class,
                        MethodHandles.empty(MethodType.methodType(void.class))))
                .withMessageContaining("2 abstract methods")
                .withMessageContaining("a()void, b()void");
    }

    @Test
    @DisplayName("ambiguity messages list no more than eight sorted methods")
    void listsAtMostEightMethods() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Trampolines.implement(
                        DefinerAnchor.framework(), Nine.class,
                        MethodHandles.empty(MethodType.methodType(void.class))))
                .withMessageEndingWith("a()void, b()void, c()void, d()void, e()void, f()void, g()void, h()void, ...");
    }

    @Test
    @DisplayName("an unchanged covariant pair is rejected with both sorted descriptors")
    void rejectsCovariantPair() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Trampolines.implement(
                        DefinerAnchor.framework(), CZ.class,
                        MethodHandles.constant(String.class, "value")))
                .withMessageContaining("m()Object, m()String");
    }

    @Test
    @DisplayName("an abstract Object method name with a non-Object descriptor still counts")
    void rejectsCraftedObjectNameMethod() throws Throwable {
        final ClassDesc anchorName = ClassDesc.of("crafted", "Anchor");
        final ClassDesc interfaceName = ClassDesc.of("crafted", "OddObjectMethod");
        final EmittedClass interfaceClass = emitInterface(interfaceName, List.of(
                new AbstractMethod("toString", MethodTypeDesc.of(ConstantDescs.CD_int)),
                new AbstractMethod("m", MethodTypeDesc.of(ConstantDescs.CD_void))));
        final TrampolineFixtures.GeneratedBatch fixture = TrampolineFixtures.generatedBatch(
                anchorName, List.of(interfaceClass));
        final Class<?> type = fixture.batch().get(interfaceName).type();

        assertThatIllegalArgumentException()
                .isThrownBy(() -> implementRaw(
                        fixture.anchor(), type, MethodHandles.empty(MethodType.methodType(void.class))))
                .withMessageContaining("2 abstract methods");
    }

    @Test
    @DisplayName("Comparator ignores its abstract equals redeclaration")
    void acceptsComparator() {
        final MethodHandle target = MethodHandles.dropArguments(
                MethodHandles.constant(int.class, -1), 0, Object.class, Object.class);
        final Comparator<Object> comparator = Trampolines.implement(
                DefinerAnchor.framework(), Comparator.class, target);

        assertAll(
                () -> assertThat(comparator.compare("a", "b")).isEqualTo(-1),
                () -> assertThat(comparator.equals(comparator)).isTrue(),
                () -> assertThat(comparator.equals(new Object())).isFalse());
    }

    @Test
    @DisplayName("redeclared Object methods retain inherited identity implementations")
    void ignoresRedeclaredObjectMethods() {
        final ObjectMethods function = Trampolines.implement(
                DefinerAnchor.framework(), ObjectMethods.class, MethodHandles.identity(int.class));

        assertAll(
                () -> assertThat(function.apply(42)).isEqualTo(42),
                () -> assertThat(function.equals(function)).isTrue(),
                () -> assertThat(function.equals(new Object())).isFalse(),
                () -> assertThat(function.hashCode()).isEqualTo(System.identityHashCode(function)),
                () -> assertThat(function.toString()).contains(function.getClass().getName()));
    }

    @Test
    @DisplayName("duplicate inherited declarations with the same descriptor count once")
    void acceptsDuplicateInheritedMethod() {
        final Z function = Trampolines.implement(
                DefinerAnchor.framework(), Z.class, MethodHandles.empty(MethodType.methodType(void.class)));

        ((X) function).m();
        ((Y) function).m();
        assertThat(function).isInstanceOf(X.class).isInstanceOf(Y.class);
    }

    @Test
    @DisplayName("javac bridge defaults support generic and covariant redeclarations")
    void acceptsBridgedGenericAndCovariantRedeclarations() {
        final B generic = Trampolines.implement(
                DefinerAnchor.framework(), B.class,
                MethodHandles.empty(MethodType.methodType(void.class, String.class)));
        final CZ2 covariant = Trampolines.implement(
                DefinerAnchor.framework(), CZ2.class,
                MethodHandles.constant(String.class, "value"));

        ((A<String>) generic).m("text");
        assertThat(((CX) covariant).m()).isEqualTo("value");
    }

    @Test
    @DisplayName("a re-abstracted default method is implemented")
    void acceptsReabstractedDefault() throws ReflectiveOperationException {
        final AtomicInteger calls = new AtomicInteger();
        final MethodHandle target = MethodHandles.lookup().findVirtual(
                        AtomicInteger.class, "incrementAndGet", MethodType.methodType(int.class))
                .bindTo(calls)
                .asType(MethodType.methodType(void.class));
        final E action = Trampolines.implement(DefinerAnchor.framework(), E.class, target);

        action.m();
        assertThat(calls.get()).isEqualTo(1);
    }

    @Test
    @DisplayName("interface default methods run over the generated implementation")
    void keepsDefaultMethods() {
        final DefaultFunction function = Trampolines.implement(
                DefinerAnchor.framework(), DefaultFunction.class, MethodHandles.identity(int.class));

        assertThat(function.twice(5)).isEqualTo(10);
    }

    @Test
    @DisplayName("a package-private interface outside the anchor package is inaccessible")
    void rejectsInaccessibleInterface() throws Exception {
        final Class<?> type = Class.forName(
                "de.splatgames.aether.nodes.jvm.trampoline.secret.PackageFunction", false,
                TrampolinesTest.class.getClassLoader());

        assertThatIllegalArgumentException()
                .isThrownBy(() -> implementRaw(
                        DefinerAnchor.framework(), type, MethodHandles.identity(int.class)))
                .withMessageContaining("is not accessible");
    }

    @Test
    @DisplayName("target validation precedes interface access validation")
    void rejectsWrongTargetTypeBeforeInaccessibleInterface() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> implementRaw(
                        DefinerAnchor.framework(), SecretTypes.packageFunction(), MethodHandles.identity(long.class)))
                .withMessageContaining("does not match")
                .withMessageNotContaining("is not accessible");
    }

    @Test
    @DisplayName("a package-private interface in the anchor run-time package is accepted")
    void acceptsPackagePrivateInterfaceOfAnchorPackage() throws Throwable {
        final Class<?> type = Class.forName(
                "de.splatgames.aether.nodes.jvm.trampoline.fixture.PackageOperator", false,
                TrampolinesTest.class.getClassLoader());
        final DefinerAnchor anchor = DefinerAnchor.of(TrampolineAnchor.LOOKUP);
        final Object function = implementRaw(anchor, type, MethodHandles.identity(int.class));
        final MethodHandle apply = MethodHandles.lookup().findVirtual(
                function.getClass(), "apply", MethodType.methodType(int.class, int.class));

        assertThat((int) apply.invoke(function, 42)).isEqualTo(42);
    }

    @Test
    @DisplayName("a protected member interface with public class-file access is accepted")
    void acceptsProtectedMemberInterface() throws Throwable {
        final Class<?> type = SecretTypes.protectedFunction();
        final Object function = implementRaw(
                DefinerAnchor.framework(), type, MethodHandles.identity(int.class));
        final MethodHandle apply = MethodHandles.lookup().findVirtual(
                function.getClass(), "apply", MethodType.methodType(int.class, int.class));

        assertThat((int) apply.invoke(function, 42)).isEqualTo(42);
    }

    @Test
    @DisplayName("a private member interface outside the anchor package is inaccessible")
    void rejectsPrivateMemberInterface() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> implementRaw(
                        DefinerAnchor.framework(), SecretTypes.privateFunction(),
                        MethodHandles.identity(int.class)))
                .withMessageContaining("is not accessible");
    }

    @Test
    @DisplayName("an inaccessible parameter type is rejected before definition")
    void rejectsInaccessibleParameterType() {
        assertInaccessibleDescriptor(SecretTypes.SecretConsumer.class);
    }

    @Test
    @DisplayName("an inaccessible return type is rejected before definition")
    void rejectsInaccessibleReturnType() {
        assertInaccessibleDescriptor(SecretTypes.SecretSupplier.class);
    }

    @Test
    @DisplayName("an inaccessible array element type is rejected before definition")
    void rejectsInaccessibleArrayElementType() {
        assertInaccessibleDescriptor(SecretTypes.SecretArrayConsumer.class);
    }

    @Test
    @DisplayName("a public interface in a non-exported JDK package is inaccessible")
    void rejectsNonExportedInterface() throws Exception {
        final Class<?> type;
        try {
            type = Class.forName("jdk.internal.misc.Signal$Handler", false, null);
        } catch (final ClassNotFoundException exception) {
            Assumptions.abort("running JDK has no jdk.internal.misc.Signal$Handler");
            return;
        }
        final Method method = abstractMethods(type).getFirst();
        final MethodHandle target = MethodHandles.empty(MethodType.methodType(
                method.getReturnType(), method.getParameterTypes()));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> implementRaw(DefinerAnchor.framework(), type, target))
                .withMessageContaining("is not accessible");
    }

    @Test
    @DisplayName("an interface visible only from a child loader is rejected by the framework anchor")
    void rejectsInterfaceInvisibleFromAnchor() {
        final ClassDesc name = ClassDesc.of("child", "Function");
        final EmittedClass emitted = emitInterface(
                name, List.of(new AbstractMethod("apply", MethodTypeDesc.of(
                        ConstantDescs.CD_int, ConstantDescs.CD_int))));
        final Class<?> type = ClassDefiner.isolatedLoader(TrampolinesTest.class.getClassLoader())
                .define(emitted, null)
                .type();

        assertThatIllegalArgumentException()
                .isThrownBy(() -> implementRaw(
                        DefinerAnchor.framework(), type, MethodHandles.identity(int.class)))
                .withMessageContaining("is not visible");
    }

    @Test
    @DisplayName("a descriptor class resolving to a child-loader shadow is rejected")
    void rejectsDescriptorTypeResolvingDifferently() throws Throwable {
        final ClassDesc anchorName = ClassDesc.of("loader", "Anchor");
        final ClassDesc shadowName = ClassDesc.of(Token.class.getName());
        final EmittedClass shadow = JvmEmitter.defaults().emit(
                shadowName,
                classBuilder -> classBuilder.withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL))
                .emittedOrThrow();
        final TrampolineFixtures.GeneratedBatch fixture = TrampolineFixtures.generatedBatch(
                anchorName, List.of(shadow));
        final MethodHandle target = MethodHandles.empty(
                MethodType.methodType(int.class, Token.class));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> Trampolines.implement(
                        fixture.anchor(), TokenFunction.class, target))
                .withMessageContaining(Token.class.getTypeName())
                .withMessageContaining("same class");
    }

    @Test
    @DisplayName("arguments of every JVM type kind reach the target unchanged")
    void forwardsEveryTypeKind() throws Throwable {
        final MethodHandle target = MethodHandles.lookup().findStatic(
                TrampolinesTest.class,
                "recordKinds",
                MethodType.methodType(
                        void.class,
                        int.class,
                        long.class,
                        float.class,
                        double.class,
                        boolean.class,
                        byte.class,
                        char.class,
                        short.class,
                        Object.class,
                        int[].class));
        final Kinds function = Trampolines.implement(DefinerAnchor.framework(), Kinds.class, target);
        final int[] array = {1};

        function.accept(7, -3L, 1.5f, -0.0, true, (byte) -1, 'é', (short) 300, "x", array);
        final List<Object> values = RECORDED_KINDS.get();
        assertAll(
                () -> assertThat(values.subList(0, 3)).containsExactly(7, -3L, 1.5f),
                () -> assertThat(Double.compare((double) values.get(3), -0.0)).isZero(),
                () -> assertThat(values.subList(4, 9))
                        .containsExactly(true, (byte) -1, 'é', (short) 300, "x"),
                () -> assertThat(values.get(9)).isSameAs(array));
    }

    @Test
    @DisplayName("the widest valid descriptor forwards its first long parameter")
    void forwardsWidestDescriptor() throws Throwable {
        final List<Class<?>> trailing = java.util.Collections.nCopies(126, long.class);
        final MethodHandle target = MethodHandles.dropArguments(
                MethodHandles.identity(long.class), 1, trailing);
        final Wide127 function = Trampolines.implement(
                DefinerAnchor.framework(), Wide127.class, target);
        final long result = function.apply(
                7L, 0L, 0L, 0L, 0L, 0L, 0L, 0L,
                0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L,
                0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L,
                0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L,
                0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L,
                0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L,
                0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L,
                0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L,
                0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L,
                0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L,
                0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L,
                0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L,
                0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L,
                0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L,
                0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L,
                0L, 0L, 0L, 0L, 0L, 0L, 0L);

        assertThat(result).isEqualTo(7L);
    }

    @Test
    @DisplayName("void targets return normally after running")
    void returnsFromVoidMethod() throws Throwable {
        final AtomicInteger calls = new AtomicInteger();
        final MethodHandle target = MethodHandles.lookup().findVirtual(
                AtomicInteger.class, "incrementAndGet", MethodType.methodType(int.class))
                .bindTo(calls)
                .asType(MethodType.methodType(void.class));
        final VoidAction action = Trampolines.implement(
                DefinerAnchor.framework(), VoidAction.class, target);

        action.run();
        assertThat(calls.get()).isEqualTo(1);
    }

    @Test
    @DisplayName("null reference arguments reach the target unchanged")
    void passesNullArguments() {
        final NullableFunction function = Trampolines.implement(
                DefinerAnchor.framework(), NullableFunction.class, MethodHandles.identity(Object.class));

        assertThat(function.apply(null)).isNull();
    }

    @Test
    @DisplayName("an exact varargs-collector target receives the array without collecting")
    void passesArraysToVarargsCollector() throws Throwable {
        final MethodHandle target = MethodHandles.lookup().findStatic(
                        TrampolinesTest.class,
                        "arrayLength",
                        MethodType.methodType(int.class, Object[].class))
                .asVarargsCollector(Object[].class);
        final VarargsFunction function = Trampolines.implement(
                DefinerAnchor.framework(), VarargsFunction.class, target);

        assertThat(function.count("a", "b", "c")).isEqualTo(3);
    }

    @Test
    @DisplayName("a checked target exception escapes with the same identity")
    void propagatesCheckedExceptionIdentity() {
        final Exception expected = new Exception("checked");
        final MethodHandle target = MethodHandles.throwException(void.class, Exception.class).bindTo(expected);
        final VoidAction action = Trampolines.implement(
                DefinerAnchor.framework(), VoidAction.class, target);

        assertThatThrownBy(action::run).isSameAs(expected);
    }

    @Test
    @DisplayName("the generated object is hidden, final and in the anchor package")
    void definesHiddenFinalClassInAnchorPackage() {
        final DefinerAnchor anchor = DefinerAnchor.framework();
        final IntUnaryOperator function = Trampolines.implement(
                anchor, IntUnaryOperator.class, MethodHandles.identity(int.class));
        final Class<?> type = function.getClass();

        assertAll(
                () -> assertThat(type.isHidden()).isTrue(),
                () -> assertThat(type.getPackageName()).isEqualTo(anchor.packageName()),
                () -> assertThat(type.getName()).startsWith(
                        anchor.packageName() + ".Trampoline$IntUnaryOperator/"),
                () -> assertThat(Modifier.isFinal(type.getModifiers())).isTrue(),
                () -> assertThat(type.isSynthetic()).isTrue());
    }

    @Test
    @DisplayName("calls in one package share template bytes but define distinct hidden classes")
    void sharesTemplateButNotClass() throws Exception {
        final DefinerAnchor anchor = DefinerAnchor.framework();
        final IntUnaryOperator first = Trampolines.implement(
                anchor, IntUnaryOperator.class, MethodHandles.identity(int.class));
        final IntUnaryOperator second = Trampolines.implement(
                anchor, IntUnaryOperator.class, MethodHandles.identity(int.class));
        final Method method = IntUnaryOperator.class.getMethod("applyAsInt", int.class);

        assertAll(
                () -> assertThat(first.getClass()).isNotSameAs(second.getClass()),
                () -> assertThat(TrampolineTemplate.of(IntUnaryOperator.class, method, anchor.packageName()))
                        .isSameAs(TrampolineTemplate.of(
                                IntUnaryOperator.class, method, anchor.packageName())));
    }

    @Test
    @DisplayName("different anchor packages define differently named trampoline classes")
    void definesPerAnchorPackage() {
        final DefinerAnchor framework = DefinerAnchor.framework();
        final DefinerAnchor fixture = DefinerAnchor.of(TrampolineAnchor.LOOKUP);
        final IntUnaryOperator first = Trampolines.implement(
                framework, IntUnaryOperator.class, MethodHandles.identity(int.class));
        final IntUnaryOperator second = Trampolines.implement(
                fixture, IntUnaryOperator.class, MethodHandles.identity(int.class));

        assertAll(
                () -> assertThat(first.getClass().getPackageName()).isEqualTo(framework.packageName()),
                () -> assertThat(second.getClass().getPackageName()).isEqualTo(fixture.packageName()),
                () -> assertThat(first.getClass().getName()).isNotEqualTo(second.getClass().getName()));
    }

    @Test
    @DisplayName("an unnamed-package generated anchor defines and invokes a trampoline")
    void supportsUnnamedPackageAnchor() throws Throwable {
        final ClassDesc anchorName = ClassDesc.of("", "Anchor");
        final ClassDesc interfaceName = ClassDesc.of("", "Fn");
        final EmittedClass interfaceClass = emitInterface(interfaceName, List.of(
                new AbstractMethod("apply", MethodTypeDesc.of(
                        ConstantDescs.CD_int, ConstantDescs.CD_int))));
        final TrampolineFixtures.GeneratedBatch fixture = TrampolineFixtures.generatedBatch(
                anchorName, List.of(interfaceClass));
        final Class<?> type = fixture.batch().get(interfaceName).type();
        final Object function = implementRaw(fixture.anchor(), type, MethodHandles.identity(int.class));
        final MethodHandle apply = MethodHandles.publicLookup().findVirtual(
                type, "apply", MethodType.methodType(int.class, int.class));

        assertAll(
                () -> assertThat((int) apply.invoke(function, 42)).isEqualTo(42),
                () -> assertThat(function.getClass().getPackageName()).isEmpty(),
                () -> assertThat(function.getClass().getName()).startsWith("Trampoline$Fn/"));
    }

    @Test
    @DisplayName("a non-strong trampoline class becomes collectable with its instance")
    void trampolineClassIsCollectable() {
        final WeakReference<Class<?>> reference = unreachableTrampolineClass();
        for (int attempt = 0; attempt < 10 && reference.get() != null; attempt++) {
            System.gc();
        }
        assertThat(reference.get()).isNull();
    }

    @Test
    @DisplayName("a cached bootstrap interface does not retain an unloadable framework loader")
    void cachedBootstrapInterfaceDoesNotRetainFrameworkLoader() throws Exception {
        final WeakReference<ClassLoader> reference = frameworkLoaderAfterImplementingBootstrapInterface();
        for (int attempt = 0; attempt < 20 && reference.get() != null; attempt++) {
            System.gc();
        }
        assertThat(reference.get()).isNull();
    }

    @Test
    @DisplayName("null arguments are rejected in declaration order and named")
    void rejectsNullArguments() {
        final MethodHandle target = MethodHandles.empty(MethodType.methodType(void.class));

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Trampolines.implement(null, null, null))
                        .withMessage("anchor"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Trampolines.implement(
                                DefinerAnchor.framework(), null, null))
                        .withMessage("type"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Trampolines.implement(
                                DefinerAnchor.framework(), VoidAction.class, null))
                        .withMessage("target"),
                () -> assertThat(target.type()).isEqualTo(MethodType.methodType(void.class)));
    }

    @Test
    @Timeout(60)
    @DisplayName("concurrent implementations share one template and define distinct classes")
    void implementsConcurrently() throws Exception {
        final int threadCount = 4;
        final int callsPerThread = 8;
        final CountDownLatch start = new CountDownLatch(1);
        final Queue<Throwable> failures = new ConcurrentLinkedQueue<>();
        final Set<Class<?>> classes = ConcurrentHashMap.newKeySet();
        final List<Thread> threads = new ArrayList<>();
        for (int threadIndex = 0; threadIndex < threadCount; threadIndex++) {
            final Thread thread = Thread.ofPlatform().unstarted(() -> {
                try {
                    if (!start.await(60, TimeUnit.SECONDS)) {
                        throw new AssertionError("concurrent implementation start timed out");
                    }
                    for (int call = 0; call < callsPerThread; call++) {
                        final CacheFunction function = Trampolines.implement(
                                DefinerAnchor.framework(), CacheFunction.class,
                                MethodHandles.identity(int.class));
                        if (function.apply(42) != 42) {
                            throw new AssertionError("trampoline returned a non-literal result");
                        }
                        classes.add(function.getClass());
                    }
                } catch (final Throwable failure) {
                    failures.add(failure);
                }
            });
            threads.add(thread);
            thread.start();
        }
        start.countDown();
        for (final Thread thread : threads) {
            thread.join(60_000);
            assertThat(thread.isAlive()).as("worker ended within its bound").isFalse();
        }
        final Method method = CacheFunction.class.getMethod("apply", int.class);
        final EmittedClass template = TrampolineTemplate.of(
                CacheFunction.class, method, DefinerAnchor.framework().packageName());

        assertAll(
                () -> assertThat(failures).isEmpty(),
                () -> assertThat(classes).hasSize(threadCount * callsPerThread),
                () -> assertThat(classes).allSatisfy(type -> assertThat(type.getName()).startsWith(
                        DefinerAnchor.framework().packageName() + ".Trampoline$CacheFunction/")),
                () -> assertThat(TrampolineTemplate.of(
                        CacheFunction.class, method, DefinerAnchor.framework().packageName()))
                        .isSameAs(template));
    }

    /**
     * Returns non-interface classes covering the five class-file shapes rejected by the facade.
     *
     * @return classes, a primitive, an array, an enum and a record
     */
    @NotNull
    private static Stream<Class<?>> nonInterfaces() {
        return Stream.of(Object.class, int.class, Runnable[].class, Thread.State.class, RecordFixture.class);
    }

    /**
     * Calls the generic API for a class available only at run time.
     *
     * @param anchor hidden definition authority
     * @param type run-time interface class
     * @param target exact target handle
     * @return generated instance
     */
    @NotNull
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static Object implementRaw(@NotNull final DefinerAnchor anchor, @NotNull final Class<?> type,
                                       @NotNull final MethodHandle target) {
        return Trampolines.implement(anchor, (Class) type, target);
    }

    /**
     * Emits one public abstract interface with the supplied methods in list order.
     *
     * @param name nominal interface descriptor
     * @param methods abstract methods to emit
     * @return complete emitted interface
     */
    @NotNull
    private static EmittedClass emitInterface(@NotNull final ClassDesc name,
                                              @NotNull final List<AbstractMethod> methods) {
        return JvmEmitter.defaults().emit(name, classBuilder -> {
            classBuilder.withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_INTERFACE | ClassFile.ACC_ABSTRACT);
            for (final AbstractMethod method : methods) {
                classBuilder.withMethod(
                        method.name(), method.type(), ClassFile.ACC_PUBLIC | ClassFile.ACC_ABSTRACT,
                        methodBuilder -> {
                        });
            }
        }).emittedOrThrow();
    }

    /**
     * Finds all distinct non-Object abstract methods in reflection order for one-purpose fixtures.
     *
     * @param type interface to inspect
     * @return mutable list of abstract methods
     */
    @NotNull
    private static List<Method> abstractMethods(@NotNull final Class<?> type) {
        final List<Method> methods = new ArrayList<>();
        for (final Method method : type.getMethods()) {
            if (Modifier.isAbstract(method.getModifiers()) && method.getDeclaringClass() != Object.class) {
                methods.add(method);
            }
        }
        return methods;
    }

    /**
     * Asserts that a functional interface's inaccessible descriptor class is named by validation.
     *
     * @param type interface with an inaccessible parameter, return or array element class
     */
    private static void assertInaccessibleDescriptor(@NotNull final Class<?> type) {
        final Method method = abstractMethods(type).getFirst();
        final MethodHandle target = MethodHandles.empty(MethodType.methodType(
                method.getReturnType(), method.getParameterTypes()));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> implementRaw(DefinerAnchor.framework(), type, target))
                .withMessageContaining("is not accessible")
                .withMessageContaining("Secret");
    }

    /**
     * Records every forwarded type-kind value for identity and literal assertions.
     *
     * @param integer integer value
     * @param longValue long value
     * @param floatValue float value
     * @param doubleValue double value
     * @param booleanValue boolean value
     * @param byteValue byte value
     * @param character character value
     * @param shortValue short value
     * @param object reference value
     * @param array array value
     */
    private static void recordKinds(final int integer,
            final long longValue,
            final float floatValue,
            final double doubleValue,
            final boolean booleanValue,
            final byte byteValue,
            final char character,
            final short shortValue,
            @NotNull final Object object,
            @NotNull final int[] array) {
        RECORDED_KINDS.set(List.of(
                integer, longValue, floatValue, doubleValue, booleanValue, byteValue, character, shortValue,
                object, array));
    }

    /**
     * Returns the exact length of one varargs array.
     *
     * @param values array supplied by the interface call site
     * @return array length
     */
    private static int arrayLength(@NotNull final Object[] values) {
        return values.length;
    }

    /**
     * Runs a trampoline from a disposable copy of the framework over a bootstrap interface.
     *
     * <p>The copy uses a platform parent so its framework classes cannot be resolved from this test's loader. The
     * returned reference is the only connection from this test to the disposable loader after the helper returns.
     *
     * @return weak reference to the closed framework loader
     * @throws IOException if the disposable class loader cannot close
     * @throws ReflectiveOperationException if the isolated public API invocation fails
     */
    @NotNull
    private static WeakReference<ClassLoader> frameworkLoaderAfterImplementingBootstrapInterface()
            throws IOException, ReflectiveOperationException {
        final URL[] classPath = {
                codeSource(Trampolines.class),
                codeSource(Diagnostic.class),
                codeSource(JavaLiterals.class)
        };
        final WeakReference<ClassLoader> reference;
        try (final URLClassLoader loader = new URLClassLoader(classPath, ClassLoader.getPlatformClassLoader())) {
            final Class<?> anchorType = Class.forName(DefinerAnchor.class.getName(), true, loader);
            final Class<?> trampolineType = Class.forName(Trampolines.class.getName(), true, loader);
            final Object anchor = anchorType.getMethod("framework").invoke(null);
            final MethodHandle add = MethodHandles.lookup().findStatic(
                    Math.class, "addExact", MethodType.methodType(int.class, int.class, int.class));
            final Method implement = trampolineType.getMethod(
                    "implement", anchorType, Class.class, MethodHandle.class);
            final IntBinaryOperator function = (IntBinaryOperator) implement.invoke(
                    null, anchor, IntBinaryOperator.class, add);

            assertThat(function.applyAsInt(40, 2)).isEqualTo(42);
            reference = new WeakReference<>(loader);
        }
        return reference;
    }

    /**
     * Returns the class-path root that defines one framework class.
     *
     * @param type framework class whose root is required by the disposable loader
     * @return the directory or archive containing {@code type}
     */
    @NotNull
    private static URL codeSource(@NotNull final Class<?> type) {
        return type.getProtectionDomain().getCodeSource().getLocation();
    }

    /**
     * Creates a class weak reference without retaining the generated instance in the caller frame.
     *
     * @return weak reference to a non-strong hidden class
     */
    @NotNull
    private static WeakReference<Class<?>> unreachableTrampolineClass() {
        final IntUnaryOperator function = Trampolines.implement(
                DefinerAnchor.framework(), IntUnaryOperator.class, MethodHandles.identity(int.class));
        return new WeakReference<>(function.getClass());
    }

    /**
     * Describes one abstract method to emit in a generated interface fixture.
     *
     * @param name method name
     * @param type method descriptor
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record AbstractMethod(@NotNull String name, @NotNull MethodTypeDesc type) {
    }

    /**
     * Provides a record-shaped non-interface class.
     *
     * @param value fixture value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record RecordFixture(int value) {
    }
}
