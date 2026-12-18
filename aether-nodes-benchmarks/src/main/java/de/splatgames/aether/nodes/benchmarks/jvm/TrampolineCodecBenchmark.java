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

package de.splatgames.aether.nodes.benchmarks.jvm;

import de.splatgames.aether.nodes.jvm.EmittedClass;
import de.splatgames.aether.nodes.jvm.JvmEmitter;
import de.splatgames.aether.nodes.jvm.define.ClassDefiner;
import de.splatgames.aether.nodes.jvm.define.DefinedClass;
import de.splatgames.aether.nodes.jvm.define.DefinerAnchor;
import de.splatgames.aether.nodes.jvm.trampoline.Trampolines;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.invoke.VarHandle;
import java.nio.ByteOrder;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Compares handwritten, method-handle-tree, trampoline and hidden-class packet decoding shapes.
 *
 * <p>The wire layout is a big-endian integer at byte 0, short at 4, long at 6, integer at 14, double at 18 and one
 * byte at 26 split into high three and low five bits. Invocation benchmarks reuse their decoder for the trial. The
 * implementation benchmark creates one non-strong hidden class per operation so unreachable classes may unload.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class TrampolineCodecBenchmark {

    /**
     * Big-endian integer view over byte arrays.
     */
    @NotNull
    private static final VarHandle INTS = MethodHandles.byteArrayViewVarHandle(int[].class, ByteOrder.BIG_ENDIAN);

    /**
     * Big-endian short view over byte arrays.
     */
    @NotNull
    private static final VarHandle SHORTS = MethodHandles.byteArrayViewVarHandle(short[].class, ByteOrder.BIG_ENDIAN);

    /**
     * Big-endian long view over byte arrays.
     */
    @NotNull
    private static final VarHandle LONGS = MethodHandles.byteArrayViewVarHandle(long[].class, ByteOrder.BIG_ENDIAN);

    /**
     * Big-endian double view over byte arrays.
     */
    @NotNull
    private static final VarHandle DOUBLES = MethodHandles.byteArrayViewVarHandle(double[].class, ByteOrder.BIG_ENDIAN);

    /**
     * Shared tree held in a static-final JIT-constant root.
     */
    @NotNull
    private static final MethodHandle STATIC_TREE = tree();

    /**
     * Creates the JMH benchmark object.
     */
    public TrampolineCodecBenchmark() {
    }

    /**
     * Decodes one packet with direct Java helper calls.
     *
     * @param state initialized thread-confined benchmark state
     * @return decoded packet
     * @throws NullPointerException if {@code state} is {@code null}
     * @throws IllegalStateException if trial setup has not run
     */
    @Benchmark
    @NotNull
    public Packet handwritten(@NotNull final CodecState state) {
        Objects.requireNonNull(state, "state");
        return decode(state.requireBuffer(), 0);
    }

    /**
     * Decodes through a method-handle tree rooted in a static-final field.
     *
     * @param state initialized thread-confined benchmark state
     * @return decoded packet
     * @throws Throwable if exact method-handle invocation fails
     * @throws NullPointerException if {@code state} is {@code null}
     * @throws IllegalStateException if trial setup has not run
     */
    @Benchmark
    @NotNull
    public Packet staticFinalRoot(@NotNull final CodecState state) throws Throwable {
        Objects.requireNonNull(state, "state");
        final byte[] buffer = state.requireBuffer();
        return (Packet) STATIC_TREE.invokeExact(buffer, 0);
    }

    /**
     * Decodes through a method-handle tree rooted in a mutable state field.
     *
     * @param state initialized thread-confined benchmark state
     * @return decoded packet
     * @throws Throwable if exact method-handle invocation fails
     * @throws NullPointerException if {@code state} is {@code null}
     * @throws IllegalStateException if trial setup has not run
     */
    @Benchmark
    @NotNull
    public Packet fieldRoot(@NotNull final CodecState state) throws Throwable {
        Objects.requireNonNull(state, "state");
        final MethodHandle target = state.requireTree();
        final byte[] buffer = state.requireBuffer();
        return (Packet) target.invokeExact(buffer, 0);
    }

    /**
     * Decodes through a trial-scoped trampoline implementation.
     *
     * @param state initialized thread-confined benchmark state
     * @return decoded packet
     * @throws NullPointerException if {@code state} is {@code null}
     * @throws IllegalStateException if trial setup has not run
     */
    @Benchmark
    @NotNull
    public Packet trampoline(@NotNull final CodecState state) {
        Objects.requireNonNull(state, "state");
        return state.requireTrampoline().decode(state.requireBuffer(), 0);
    }

    /**
     * Decodes through a hand-emitted trial-scoped hidden class.
     *
     * @param state initialized thread-confined benchmark state
     * @return decoded packet
     * @throws NullPointerException if {@code state} is {@code null}
     * @throws IllegalStateException if trial setup has not run
     */
    @Benchmark
    @NotNull
    public Packet hiddenClass(@NotNull final CodecState state) {
        Objects.requireNonNull(state, "state");
        return state.requireHiddenClass().decode(state.requireBuffer(), 0);
    }

    /**
     * Creates one fresh trampoline implementation.
     *
     * @param state initialized thread-confined benchmark state
     * @return a fresh decoder whose hidden class is non-strong
     * @throws NullPointerException if {@code state} is {@code null}
     * @throws IllegalStateException if trial setup has not run
     */
    @Benchmark
    @OutputTimeUnit(TimeUnit.MICROSECONDS)
    @NotNull
    public PacketDecoder implement(@NotNull final CodecState state) {
        Objects.requireNonNull(state, "state");
        state.requireBuffer();
        return Trampolines.implement(
                DefinerAnchor.framework(), PacketDecoder.class, state.requireTree());
    }

    /**
     * Builds the packet-decoder combinator tree with one shared buffer and offset input.
     *
     * @return exact {@code (byte[], int)Packet} method handle
     * @throws LinkageError if benchmark methods or the record constructor cannot be resolved
     */
    @NotNull
    public static MethodHandle tree() {
        try {
            final MethodHandles.Lookup lookup = MethodHandles.lookup();
            final MethodHandle constructor = lookup.findConstructor(
                    Packet.class,
                    MethodType.methodType(
                            void.class,
                            int.class,
                            short.class,
                            long.class,
                            int.class,
                            double.class,
                            int.class,
                            int.class));
            final MethodHandle integer = lookup.findStatic(
                    TrampolineCodecBenchmark.class,
                    "intAt",
                    MethodType.methodType(int.class, byte[].class, int.class));
            final MethodHandle shortValue = lookup.findStatic(
                    TrampolineCodecBenchmark.class,
                    "shortAt",
                    MethodType.methodType(short.class, byte[].class, int.class));
            final MethodHandle longValue = lookup.findStatic(
                    TrampolineCodecBenchmark.class,
                    "longAt",
                    MethodType.methodType(long.class, byte[].class, int.class));
            final MethodHandle doubleValue = lookup.findStatic(
                    TrampolineCodecBenchmark.class,
                    "doubleAt",
                    MethodType.methodType(double.class, byte[].class, int.class));
            final MethodHandle byteValue = lookup.findStatic(
                    TrampolineCodecBenchmark.class,
                    "byteAt",
                    MethodType.methodType(byte.class, byte[].class, int.class));
            final MethodHandle highBits = lookup.findStatic(
                    TrampolineCodecBenchmark.class,
                    "high",
                    MethodType.methodType(int.class, byte.class));
            final MethodHandle lowBits = lookup.findStatic(
                    TrampolineCodecBenchmark.class,
                    "low",
                    MethodType.methodType(int.class, byte.class));
            final MethodHandle[] fields = {
                    atOffset(integer, 0),
                    atOffset(shortValue, 4),
                    atOffset(longValue, 6),
                    atOffset(integer, 14),
                    atOffset(doubleValue, 18),
                    MethodHandles.filterReturnValue(atOffset(byteValue, 26), highBits),
                    MethodHandles.filterReturnValue(atOffset(byteValue, 26), lowBits)
            };
            final MethodHandle[] expanded = {constructor};
            for (int index = fields.length - 1; index >= 0; index--) {
                expanded[0] = MethodHandles.collectArguments(expanded[0], index, fields[index]);
            }
            return MethodHandles.permuteArguments(
                    expanded[0],
                    MethodType.methodType(Packet.class, byte[].class, int.class),
                    0, 1, 0, 1, 0, 1, 0, 1, 0, 1, 0, 1, 0, 1);
        } catch (final ReflectiveOperationException exception) {
            throw new LinkageError("packet benchmark handles are unavailable", exception);
        }
    }

    /**
     * Reads a big-endian integer from a byte array.
     *
     * @param buffer wire bytes
     * @param offset absolute byte offset
     * @return decoded integer
     * @throws NullPointerException if {@code buffer} is {@code null}
     * @throws IndexOutOfBoundsException if four bytes are unavailable
     */
    public static int intAt(@NotNull final byte[] buffer, final int offset) {
        return (int) INTS.get(buffer, offset);
    }

    /**
     * Reads a big-endian short from a byte array.
     *
     * @param buffer wire bytes
     * @param offset absolute byte offset
     * @return decoded short
     * @throws NullPointerException if {@code buffer} is {@code null}
     * @throws IndexOutOfBoundsException if two bytes are unavailable
     */
    public static short shortAt(@NotNull final byte[] buffer, final int offset) {
        return (short) SHORTS.get(buffer, offset);
    }

    /**
     * Reads a big-endian long from a byte array.
     *
     * @param buffer wire bytes
     * @param offset absolute byte offset
     * @return decoded long
     * @throws NullPointerException if {@code buffer} is {@code null}
     * @throws IndexOutOfBoundsException if eight bytes are unavailable
     */
    public static long longAt(@NotNull final byte[] buffer, final int offset) {
        return (long) LONGS.get(buffer, offset);
    }

    /**
     * Reads a big-endian double from a byte array.
     *
     * @param buffer wire bytes
     * @param offset absolute byte offset
     * @return decoded double
     * @throws NullPointerException if {@code buffer} is {@code null}
     * @throws IndexOutOfBoundsException if eight bytes are unavailable
     */
    public static double doubleAt(@NotNull final byte[] buffer, final int offset) {
        return (double) DOUBLES.get(buffer, offset);
    }

    /**
     * Reads one signed byte from a byte array.
     *
     * @param buffer wire bytes
     * @param offset absolute byte offset
     * @return wire byte
     * @throws NullPointerException if {@code buffer} is {@code null}
     * @throws IndexOutOfBoundsException if the byte is unavailable
     */
    public static byte byteAt(@NotNull final byte[] buffer, final int offset) {
        return buffer[offset];
    }

    /**
     * Extracts the high three bits from an unsigned byte value.
     *
     * @param value wire byte
     * @return value in {@code 0..7}
     */
    public static int high(final byte value) {
        return (Byte.toUnsignedInt(value) >>> 5) & 7;
    }

    /**
     * Extracts the low five bits from an unsigned byte value.
     *
     * @param value wire byte
     * @return value in {@code 0..31}
     */
    public static int low(final byte value) {
        return Byte.toUnsignedInt(value) & 31;
    }

    /**
     * Applies one constant displacement to a decoder helper's offset argument.
     *
     * @param reader exact {@code (byte[], int)T} helper
     * @param displacement wire-field byte displacement
     * @return exact helper that adds the displacement to its incoming offset
     * @throws LinkageError if {@link Integer#sum(int, int)} cannot be resolved
     */
    @NotNull
    private static MethodHandle atOffset(@NotNull final MethodHandle reader, final int displacement) {
        try {
            final MethodHandle sum = MethodHandles.lookup().findStatic(
                    Integer.class,
                    "sum",
                    MethodType.methodType(int.class, int.class, int.class));
            final MethodHandle add = MethodHandles.insertArguments(sum, 1, displacement);
            return MethodHandles.filterArguments(reader, 1, add);
        } catch (final ReflectiveOperationException exception) {
            throw new LinkageError("integer offset helper is unavailable", exception);
        }
    }

    /**
     * Decodes one packet with direct helper calls.
     *
     * @param buffer wire bytes
     * @param offset base byte offset
     * @return decoded packet
     */
    @NotNull
    private static Packet decode(@NotNull final byte[] buffer, final int offset) {
        final byte bits = byteAt(buffer, offset + 26);
        return new Packet(
                intAt(buffer, offset),
                shortAt(buffer, offset + 4),
                longAt(buffer, offset + 6),
                intAt(buffer, offset + 14),
                doubleAt(buffer, offset + 18),
                high(bits),
                low(bits));
    }

    /**
     * Emits, defines and constructs the hand-written-bytecode decoder shape.
     *
     * @return immutable hidden decoder instance
     * @throws Throwable if constructor lookup or invocation fails
     */
    @NotNull
    private static PacketDecoder hiddenDecoder() throws Throwable {
        final DefinerAnchor anchor = DefinerAnchor.framework();
        final ClassDesc name = ClassDesc.of(anchor.packageName(), "PacketDecoderBenchmark");
        final ClassDesc benchmark = ClassDesc.of(TrampolineCodecBenchmark.class.getName());
        final ClassDesc packet = ClassDesc.of(Packet.class.getName());
        final MethodTypeDesc constructorType = MethodTypeDesc.of(
                ConstantDescs.CD_void,
                ConstantDescs.CD_int,
                ConstantDescs.CD_short,
                ConstantDescs.CD_long,
                ConstantDescs.CD_int,
                ConstantDescs.CD_double,
                ConstantDescs.CD_int,
                ConstantDescs.CD_int);
        final MethodTypeDesc decodeType = MethodTypeDesc.of(
                packet, ConstantDescs.CD_byte.arrayType(), ConstantDescs.CD_int);
        final EmittedClass emitted = JvmEmitter.defaults().emit(name, classBuilder -> classBuilder
                .withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL)
                .withInterfaceSymbols(ClassDesc.of(PacketDecoder.class.getName()))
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
                        "decode",
                        decodeType,
                        ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL,
                        code -> {
                            code.new_(packet).dup();
                            emitRead(code, benchmark, "intAt", ConstantDescs.CD_int, 0);
                            emitRead(code, benchmark, "shortAt", ConstantDescs.CD_short, 4);
                            emitRead(code, benchmark, "longAt", ConstantDescs.CD_long, 6);
                            emitRead(code, benchmark, "intAt", ConstantDescs.CD_int, 14);
                            emitRead(code, benchmark, "doubleAt", ConstantDescs.CD_double, 18);
                            emitRead(code, benchmark, "byteAt", ConstantDescs.CD_byte, 26);
                            code.invokestatic(
                                    benchmark,
                                    "high",
                                    MethodTypeDesc.of(ConstantDescs.CD_int, ConstantDescs.CD_byte));
                            emitRead(code, benchmark, "byteAt", ConstantDescs.CD_byte, 26);
                            code.invokestatic(
                                    benchmark,
                                    "low",
                                    MethodTypeDesc.of(ConstantDescs.CD_int, ConstantDescs.CD_byte));
                            code.invokespecial(packet, ConstantDescs.INIT_NAME, constructorType).areturn();
                        }))
                .emittedOrThrow();
        final DefinedClass defined = ClassDefiner.hidden(anchor).define(emitted, null);
        final MethodHandle constructor = defined.lookup().findConstructor(
                defined.type(), MethodType.methodType(void.class));
        return (PacketDecoder) constructor.invoke();
    }

    /**
     * Emits one helper call whose absolute offset is base local two plus a constant displacement.
     *
     * @param code generated decoder body
     * @param owner benchmark helper owner
     * @param method helper method name
     * @param result helper return descriptor
     * @param displacement constant byte displacement
     */
    private static void emitRead(@NotNull final java.lang.classfile.CodeBuilder code,
            @NotNull final ClassDesc owner,
            @NotNull final String method,
            @NotNull final ClassDesc result,
            final int displacement) {
        code.aload(1).iload(2);
        if (displacement != 0) {
            code.ldc(displacement).iadd();
        }
        code.invokestatic(
                owner,
                method,
                MethodTypeDesc.of(result, ConstantDescs.CD_byte.arrayType(), ConstantDescs.CD_int));
    }

    /**
     * Holds the literal decoded packet.
     *
     * @param a big-endian integer field
     * @param b big-endian short field
     * @param c big-endian long field
     * @param d big-endian integer field
     * @param e big-endian double field
     * @param high high three bits of the final byte
     * @param low low five bits of the final byte
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Packet(int a, short b, long c, int d, double e, int high, int low) {
    }

    /**
     * Decodes one packet from a caller-owned byte array.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface PacketDecoder {

        /**
         * Decodes one packet at a base byte offset.
         *
         * @param buffer wire bytes
         * @param offset base byte offset
         * @return decoded packet
         */
        @NotNull
        Packet decode(@NotNull final byte[] buffer, final int offset);
    }

    /**
     * Holds one thread's wire bytes and prepared decoder forms.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @State(Scope.Thread)
    public static class CodecState {

        /**
         * Literal 27-byte wire buffer.
         */
        @Nullable
        private byte[] buffer;

        /**
         * Method-handle tree held in mutable state.
         */
        @Nullable
        private MethodHandle tree;

        /**
         * Trial-scoped generated trampoline.
         */
        @Nullable
        private PacketDecoder trampoline;

        /**
         * Trial-scoped hand-emitted hidden decoder.
         */
        @Nullable
        private PacketDecoder hiddenClass;

        /**
         * Creates an initially unconfigured thread state.
         */
        public CodecState() {
        }

        /**
         * Creates literal input and all reusable decoder forms for one trial.
         *
         * @throws Throwable if hidden decoder construction fails
         */
        @Setup(Level.Trial)
        public void setUp() throws Throwable {
            this.buffer = new byte[] {
                    0x01, 0x02, 0x03, 0x04,
                    0x05, 0x06,
                    0x07, 0x08, 0x09, 0x0A, 0x0B, 0x0C, 0x0D, 0x0E,
                    (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF,
                    0x3F, (byte) 0xF8, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
                    (byte) 0xB3
            };
            this.tree = tree();
            this.trampoline = Trampolines.implement(
                    DefinerAnchor.framework(), PacketDecoder.class, this.tree);
            this.hiddenClass = hiddenDecoder();
        }

        /**
         * Returns the initialized literal buffer.
         *
         * @return trial wire bytes
         * @throws IllegalStateException if setup has not run
         */
        @NotNull
        private byte[] requireBuffer() {
            if (this.buffer == null) {
                throw new IllegalStateException("benchmark state is not set up");
            }
            return this.buffer;
        }

        /**
         * Returns the mutable-root method-handle tree.
         *
         * @return trial tree
         * @throws IllegalStateException if setup has not run
         */
        @NotNull
        private MethodHandle requireTree() {
            if (this.tree == null) {
                throw new IllegalStateException("benchmark state is not set up");
            }
            return this.tree;
        }

        /**
         * Returns the trial trampoline decoder.
         *
         * @return initialized trampoline
         * @throws IllegalStateException if setup has not run
         */
        @NotNull
        private PacketDecoder requireTrampoline() {
            if (this.trampoline == null) {
                throw new IllegalStateException("benchmark state is not set up");
            }
            return this.trampoline;
        }

        /**
         * Returns the hand-emitted hidden decoder.
         *
         * @return initialized hidden decoder
         * @throws IllegalStateException if setup has not run
         */
        @NotNull
        private PacketDecoder requireHiddenClass() {
            if (this.hiddenClass == null) {
                throw new IllegalStateException("benchmark state is not set up");
            }
            return this.hiddenClass;
        }
    }
}
