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
import de.splatgames.aether.nodes.jvm.JvmEmitter;
import de.splatgames.aether.nodes.jvm.define.ClassDefiner;
import de.splatgames.aether.nodes.jvm.define.DefinedBatch;
import de.splatgames.aether.nodes.jvm.define.DefinedClass;
import de.splatgames.aether.nodes.jvm.define.DefinerAnchor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.Serializable;
import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.util.ArrayList;
import java.util.List;

/**
 * Supplies source and generated functional-interface shapes for trampoline tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TrampolineFixtures {

    /**
     * Descriptor of {@link MethodHandles.Lookup}.
     */
    @NotNull
    private static final ClassDesc LOOKUP_TYPE = ClassDesc.of("java.lang.invoke.MethodHandles$Lookup");

    /**
     * Descriptor of {@link MethodHandles}.
     */
    @NotNull
    private static final ClassDesc METHOD_HANDLES = ClassDesc.of("java.lang.invoke.MethodHandles");

    /**
     * Prevents construction of the fixture container.
     */
    private TrampolineFixtures() {
        throw new AssertionError("no instances");
    }

    /**
     * Defines one generated anchor and companion classes in a fresh isolated loader.
     *
     * @param anchor nominal anchor descriptor
     * @param others companion emissions whose names may refer to the anchor or each other
     * @return validated anchor authority and the complete defined batch
     * @throws Throwable if lookup retrieval from the generated anchor fails
     */
    @NotNull
    static GeneratedBatch generatedBatch(@NotNull final ClassDesc anchor,
                                         @NotNull final List<EmittedClass> others) throws Throwable {
        final EmittedClass anchorClass = JvmEmitter.defaults().emit(anchor, classBuilder -> classBuilder
                .withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL)
                .withField("LOOKUP", LOOKUP_TYPE,
                        ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC | ClassFile.ACC_FINAL)
                .withMethodBody(
                        ConstantDescs.CLASS_INIT_NAME,
                        ConstantDescs.MTD_void,
                        ClassFile.ACC_STATIC,
                        code -> code.invokestatic(
                                        METHOD_HANDLES, "lookup", MethodTypeDesc.of(LOOKUP_TYPE))
                                .putstatic(anchor, "LOOKUP", LOOKUP_TYPE)
                                .return_()))
                .emittedOrThrow();
        final List<EmittedClass> classes = new ArrayList<>(others.size() + 1);
        classes.add(anchorClass);
        classes.addAll(others);
        final DefinedBatch batch = ClassDefiner.isolatedLoader(TrampolineFixtures.class.getClassLoader())
                .defineAll(classes);
        final DefinedClass definition = batch.get(anchor);
        final MethodHandle getter = MethodHandles.publicLookup().findStaticGetter(
                definition.type(), "LOOKUP", MethodHandles.Lookup.class);
        final MethodHandles.Lookup lookup = (MethodHandles.Lookup) getter.invoke();
        return new GeneratedBatch(DefinerAnchor.of(lookup), batch);
    }

    /**
     * Carries a generated anchor and all classes defined with it.
     *
     * @param anchor validated generated authority
     * @param batch isolated-loader batch that owns the anchor class
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record GeneratedBatch(@NotNull DefinerAnchor anchor, @NotNull DefinedBatch batch) {
    }

    /**
     * Declares two independent abstract descriptors.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface Two {

        /**
         * Performs the first action.
         */
        void a();

        /**
         * Performs the second action.
         */
        void b();
    }

    /**
     * Declares nine independent abstract descriptors for bounded-message tests.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface Nine {

        /**
         * Performs action a.
         */
        void a();

        /**
         * Performs action b.
         */
        void b();

        /**
         * Performs action c.
         */
        void c();

        /**
         * Performs action d.
         */
        void d();

        /**
         * Performs action e.
         */
        void e();

        /**
         * Performs action f.
         */
        void f();

        /**
         * Performs action g.
         */
        void g();

        /**
         * Performs action h.
         */
        void h();

        /**
         * Performs action i.
         */
        void i();
    }

    /**
     * Declares a covariant object result.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface CX {

        /**
         * Returns an object.
         *
         * @return object result
         */
        @NotNull
        Object m();
    }

    /**
     * Declares a covariant string result.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface CY {

        /**
         * Returns a string.
         *
         * @return string result
         */
        @NotNull
        String m();
    }

    /**
     * Inherits an unchanged covariant descriptor pair.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface CZ extends CX, CY {
    }

    /**
     * Redeclares a covariant method so javac supplies an object-returning bridge default.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface CZ2 extends CX, CY {

        /**
         * Returns the narrowed string result.
         *
         * @return string result
         */
        @NotNull
        @Override
        String m();
    }

    /**
     * Declares one generic consumer method.
     *
     * @param <T> consumed value type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface A<T> {

        /**
         * Consumes one value.
         *
         * @param value consumed value
         */
        void m(@NotNull final T value);
    }

    /**
     * Redeclares a specialized generic method so javac supplies an object bridge default.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface B extends A<String> {

        /**
         * Consumes one string.
         *
         * @param value consumed string
         */
        @Override
        void m(@NotNull final String value);
    }

    /**
     * Supplies a default method to be re-abstracted.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface D {

        /**
         * Performs the default action.
         */
        default void m() {
        }
    }

    /**
     * Re-abstracts an inherited default method.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface E extends D {

        /**
         * Performs the required action.
         */
        @Override
        void m();
    }

    /**
     * Declares one abstract method for a default-method diamond.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface F {

        /**
         * Performs the action.
         */
        void m();
    }

    /**
     * Supplies a default implementation of the diamond method.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface G extends F {

        /**
         * Performs the default action.
         */
        @Override
        default void m() {
        }
    }

    /**
     * Inherits a default that wins over the duplicate abstract declaration.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface H extends F, G {
    }

    /**
     * Declares one duplicated inherited method.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface X {

        /**
         * Performs the action.
         */
        void m();
    }

    /**
     * Declares the same inherited method independently.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface Y {

        /**
         * Performs the action.
         */
        void m();
    }

    /**
     * Inherits two declarations with one exact descriptor.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface Z extends X, Y {
    }

    /**
     * Redeclares all overridable Object methods alongside one functional method.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface ObjectMethods {

        /**
         * Computes one integer result.
         *
         * @param value input value
         * @return output value
         */
        int apply(final int value);

        /**
         * Compares object identity through the generated object's inherited implementation.
         *
         * @param other comparison object
         * @return identity comparison result
         */
        @Override
        boolean equals(@NotNull final Object other);

        /**
         * Returns the inherited identity hash.
         *
         * @return identity hash
         */
        @Override
        int hashCode();

        /**
         * Returns the inherited hidden-class identity text.
         *
         * @return identity text
         */
        @NotNull
        @Override
        String toString();
    }

    /**
     * Exercises every JVM local-variable kind in one descriptor.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface Kinds {

        /**
         * Receives values of every primitive and reference local kind.
         *
         * @param integer integer value
         * @param longValue long value
         * @param floatValue float value
         * @param doubleValue double value
         * @param booleanValue boolean value
         * @param byteValue byte value
         * @param character character value
         * @param shortValue short value
         * @param object object value
         * @param array integer array
         */
        void accept(final int integer, final long longValue, final float floatValue, final double doubleValue,
                    final boolean booleanValue, final byte byteValue, final char character, final short shortValue,
                    @NotNull final Object object, @NotNull final int[] array);
    }

    /**
     * Declares the widest valid instance-method descriptor of two-slot parameters.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface Wide127 {
        /**
         * Forwards the widest valid sequence of long parameters.
         *
         * @param p0 long value 0
         * @param p1 long value 1
         * @param p2 long value 2
         * @param p3 long value 3
         * @param p4 long value 4
         * @param p5 long value 5
         * @param p6 long value 6
         * @param p7 long value 7
         * @param p8 long value 8
         * @param p9 long value 9
         * @param p10 long value 10
         * @param p11 long value 11
         * @param p12 long value 12
         * @param p13 long value 13
         * @param p14 long value 14
         * @param p15 long value 15
         * @param p16 long value 16
         * @param p17 long value 17
         * @param p18 long value 18
         * @param p19 long value 19
         * @param p20 long value 20
         * @param p21 long value 21
         * @param p22 long value 22
         * @param p23 long value 23
         * @param p24 long value 24
         * @param p25 long value 25
         * @param p26 long value 26
         * @param p27 long value 27
         * @param p28 long value 28
         * @param p29 long value 29
         * @param p30 long value 30
         * @param p31 long value 31
         * @param p32 long value 32
         * @param p33 long value 33
         * @param p34 long value 34
         * @param p35 long value 35
         * @param p36 long value 36
         * @param p37 long value 37
         * @param p38 long value 38
         * @param p39 long value 39
         * @param p40 long value 40
         * @param p41 long value 41
         * @param p42 long value 42
         * @param p43 long value 43
         * @param p44 long value 44
         * @param p45 long value 45
         * @param p46 long value 46
         * @param p47 long value 47
         * @param p48 long value 48
         * @param p49 long value 49
         * @param p50 long value 50
         * @param p51 long value 51
         * @param p52 long value 52
         * @param p53 long value 53
         * @param p54 long value 54
         * @param p55 long value 55
         * @param p56 long value 56
         * @param p57 long value 57
         * @param p58 long value 58
         * @param p59 long value 59
         * @param p60 long value 60
         * @param p61 long value 61
         * @param p62 long value 62
         * @param p63 long value 63
         * @param p64 long value 64
         * @param p65 long value 65
         * @param p66 long value 66
         * @param p67 long value 67
         * @param p68 long value 68
         * @param p69 long value 69
         * @param p70 long value 70
         * @param p71 long value 71
         * @param p72 long value 72
         * @param p73 long value 73
         * @param p74 long value 74
         * @param p75 long value 75
         * @param p76 long value 76
         * @param p77 long value 77
         * @param p78 long value 78
         * @param p79 long value 79
         * @param p80 long value 80
         * @param p81 long value 81
         * @param p82 long value 82
         * @param p83 long value 83
         * @param p84 long value 84
         * @param p85 long value 85
         * @param p86 long value 86
         * @param p87 long value 87
         * @param p88 long value 88
         * @param p89 long value 89
         * @param p90 long value 90
         * @param p91 long value 91
         * @param p92 long value 92
         * @param p93 long value 93
         * @param p94 long value 94
         * @param p95 long value 95
         * @param p96 long value 96
         * @param p97 long value 97
         * @param p98 long value 98
         * @param p99 long value 99
         * @param p100 long value 100
         * @param p101 long value 101
         * @param p102 long value 102
         * @param p103 long value 103
         * @param p104 long value 104
         * @param p105 long value 105
         * @param p106 long value 106
         * @param p107 long value 107
         * @param p108 long value 108
         * @param p109 long value 109
         * @param p110 long value 110
         * @param p111 long value 111
         * @param p112 long value 112
         * @param p113 long value 113
         * @param p114 long value 114
         * @param p115 long value 115
         * @param p116 long value 116
         * @param p117 long value 117
         * @param p118 long value 118
         * @param p119 long value 119
         * @param p120 long value 120
         * @param p121 long value 121
         * @param p122 long value 122
         * @param p123 long value 123
         * @param p124 long value 124
         * @param p125 long value 125
         * @param p126 long value 126
         * @return target result
         */
        long apply(final long p0, final long p1, final long p2,
                final long p3, final long p4, final long p5,
                final long p6, final long p7, final long p8,
                final long p9, final long p10, final long p11,
                final long p12, final long p13, final long p14,
                final long p15, final long p16, final long p17,
                final long p18, final long p19, final long p20,
                final long p21, final long p22, final long p23,
                final long p24, final long p25, final long p26,
                final long p27, final long p28, final long p29,
                final long p30, final long p31, final long p32,
                final long p33, final long p34, final long p35,
                final long p36, final long p37, final long p38,
                final long p39, final long p40, final long p41,
                final long p42, final long p43, final long p44,
                final long p45, final long p46, final long p47,
                final long p48, final long p49, final long p50,
                final long p51, final long p52, final long p53,
                final long p54, final long p55, final long p56,
                final long p57, final long p58, final long p59,
                final long p60, final long p61, final long p62,
                final long p63, final long p64, final long p65,
                final long p66, final long p67, final long p68,
                final long p69, final long p70, final long p71,
                final long p72, final long p73, final long p74,
                final long p75, final long p76, final long p77,
                final long p78, final long p79, final long p80,
                final long p81, final long p82, final long p83,
                final long p84, final long p85, final long p86,
                final long p87, final long p88, final long p89,
                final long p90, final long p91, final long p92,
                final long p93, final long p94, final long p95,
                final long p96, final long p97, final long p98,
                final long p99, final long p100, final long p101,
                final long p102, final long p103, final long p104,
                final long p105, final long p106, final long p107,
                final long p108, final long p109, final long p110,
                final long p111, final long p112, final long p113,
                final long p114, final long p115, final long p116,
                final long p117, final long p118, final long p119,
                final long p120, final long p121, final long p122,
                final long p123, final long p124, final long p125,
                final long p126);
    }

    /**
     * Marks an interface with no abstract methods.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface Marker {
    }

    /**
     * Supplies one default method over an implemented operation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface DefaultFunction {

        /**
         * Applies the required operation.
         *
         * @param value input value
         * @return operation result
         */
        int apply(final int value);

        /**
         * Applies the operation twice.
         *
         * @param value input value
         * @return twice-applied result
         */
        default int twice(final int value) {
            return this.apply(value) + this.apply(value);
        }
    }

    /**
     * Declares a void-returning action.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface VoidAction {

        /**
         * Performs one action.
         */
        void run();
    }

    /**
     * Declares a reference operation used to verify null forwarding.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface NullableFunction {

        /**
         * Forwards a possibly null value.
         *
         * @param value input value, possibly {@code null}
         * @return the target result, possibly {@code null}
         */
        @Nullable
        Object apply(@Nullable final Object value);
    }

    /**
     * Declares an array parameter using Java varargs syntax.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface VarargsFunction {

        /**
         * Counts supplied array elements.
         *
         * @param values array passed to the target without collection
         * @return array length
         */
        int count(@NotNull final Object... values);
    }

    /**
     * Is untouched by earlier tests so concurrent first-use caching remains observable.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface CacheFunction {

        /**
         * Applies the cached-template test operation.
         *
         * @param value input value
         * @return target result
         */
        int apply(final int value);
    }

    /**
     * Directly marks a functional interface serializable.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface SerialFunction extends Serializable {

        /**
         * Applies the serializable operation.
         *
         * @param value input value
         * @return operation result
         */
        int apply(final int value);
    }

    /**
     * Inherits serializability through a functional superinterface.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface InheritedSerialFunction extends SerialFunction {
    }

    /**
     * Combines sealed and serializable shapes to pin validation order.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public sealed interface SealedSerialFunction extends Serializable permits SealedSerialImplementation {

        /**
         * Applies the combined-shape fixture operation.
         *
         * @param value input value
         * @return target result
         */
        int apply(final int value);
    }

    /**
     * Provides the sole permitted combined-shape implementation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class SealedSerialImplementation implements SealedSerialFunction {

        /**
         * Creates the permitted combined-shape implementation.
         */
        SealedSerialImplementation() {
        }

        /**
         * Returns the input unchanged.
         *
         * @param value input value
         * @return unchanged value
         */
        @Override
        public int apply(final int value) {
            return value;
        }
    }

    /**
     * Prevents unlisted generated implementations.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public sealed interface SealedFunction permits SealedImplementation {

        /**
         * Applies the sealed operation.
         *
         * @param value input value
         * @return operation result
         */
        int apply(final int value);
    }

    /**
     * Provides the sole permitted implementation of {@link SealedFunction}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class SealedImplementation implements SealedFunction {

        /**
         * Creates the permitted fixture implementation.
         */
        SealedImplementation() {
        }

        /**
         * Returns the input unchanged.
         *
         * @param value input value
         * @return unchanged value
         */
        @Override
        public int apply(final int value) {
            return value;
        }
    }
}
