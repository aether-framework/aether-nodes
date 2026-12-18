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

package de.splatgames.aether.nodes.examples.packets;

import de.splatgames.aether.nodes.jvm.EmittedClass;
import de.splatgames.aether.nodes.jvm.JvmEmitter;
import de.splatgames.aether.nodes.jvm.define.ClassDefiner;
import de.splatgames.aether.nodes.jvm.define.DefinedClass;
import de.splatgames.aether.nodes.jvm.define.DefinerAnchor;
import de.splatgames.aether.nodes.jvm.line.LineMapper;
import de.splatgames.aether.nodes.jvm.trace.GuestTraceTranslator;
import de.splatgames.aether.nodes.jvm.trace.MappedFrame;
import de.splatgames.aether.nodes.jvm.trampoline.Trampolines;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.lang.classfile.ClassFile;
import java.lang.classfile.CodeBuilder;
import java.lang.classfile.TypeKind;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static de.splatgames.aether.nodes.examples.packets.PacketAnalysis.Builtin;
import static de.splatgames.aether.nodes.examples.packets.PacketAnalysis.FieldType;
import static de.splatgames.aether.nodes.examples.packets.PacketAnalysis.Nested;
import static de.splatgames.aether.nodes.examples.packets.PacketAnalysis.Poison;
import static de.splatgames.aether.nodes.examples.packets.PacketAnalysis.Resolved;
import static de.splatgames.aether.nodes.examples.packets.PacketSyntax.Field;
import static de.splatgames.aether.nodes.examples.packets.PacketSyntax.Layout;

/**
 * Demonstrates interpreted, method-handle and emitted-class delivery of one checked packet layout.
 *
 * <p>{@link #leaves(Resolved, Layout)} flattens nested structures once. The resulting immutable plan feeds all three
 * readers, which use absolute {@link ByteBuffer} operations and therefore leave the buffer position unchanged. The
 * emitted reader uses an isolated loader rather than a hidden class so throwable frames remain available to
 * {@link GuestTraceTranslator}.
 *
 * <h2>Limits</h2>
 * Every reader accepts at most {@link #MAX_LEAVES} primitive fields. The method-handle tree expands each field into a
 * repeated buffer/offset pair and must remain below the JVM's method-parameter slot limit.
 *
 * <h2>Thread safety</h2>
 * Plans and readers are immutable and thread-safe. A {@link ByteBuffer} is not safe for unsynchronized concurrent
 * writes; callers control its lifecycle and mutation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PacketReader
 */
public final class PacketCodecs {

    /**
     * Maximum primitive leaves accepted by every reader variant.
     */
    public static final int MAX_LEAVES = 64;

    /**
     * Shared null guard applied before every generated reader target.
     */
    @NotNull
    private static final MethodHandle REQUIRE_BUFFER;

    /**
     * Shared base-offset guard applied before every generated reader target.
     */
    @NotNull
    private static final MethodHandle REQUIRE_OFFSET;

    /**
     * Shared integer addition used to displace method-handle reader offsets.
     */
    @NotNull
    private static final MethodHandle SUM;

    /**
     * Shared absolute unsigned-byte reader handle.
     */
    @NotNull
    private static final MethodHandle READ_U8;

    /**
     * Shared absolute unsigned-short reader handle.
     */
    @NotNull
    private static final MethodHandle READ_U16;

    /**
     * Shared absolute signed-integer reader handle.
     */
    @NotNull
    private static final MethodHandle READ_I32;

    /**
     * Shared absolute signed-long reader handle.
     */
    @NotNull
    private static final MethodHandle READ_I64;

    static {
        try {
            final MethodHandles.Lookup lookup = MethodHandles.lookup();
            REQUIRE_BUFFER = lookup.findStatic(
                    PacketCodecs.class,
                    "requireBuffer",
                    MethodType.methodType(ByteBuffer.class, ByteBuffer.class));
            REQUIRE_OFFSET = lookup.findStatic(
                    PacketCodecs.class,
                    "requireOffset",
                    MethodType.methodType(int.class, int.class));
            SUM = lookup.findStatic(
                    Integer.class,
                    "sum",
                    MethodType.methodType(int.class, int.class, int.class));
            READ_U8 = lookup.findStatic(
                    PacketCodecs.class,
                    "readU8",
                    MethodType.methodType(long.class, ByteBuffer.class, int.class));
            READ_U16 = lookup.findStatic(
                    PacketCodecs.class,
                    "readU16",
                    MethodType.methodType(long.class, ByteBuffer.class, int.class));
            READ_I32 = lookup.findStatic(
                    PacketCodecs.class,
                    "readI32",
                    MethodType.methodType(long.class, ByteBuffer.class, int.class));
            READ_I64 = lookup.findStatic(
                    PacketCodecs.class,
                    "readI64",
                    MethodType.methodType(long.class, ByteBuffer.class, int.class));
        } catch (final ReflectiveOperationException exception) {
            throw new LinkageError("packet reader handles are unavailable", exception);
        }
    }

    /**
     * Prevents construction of the stateless codec factory.
     */
    private PacketCodecs() {
    }

    /**
     * Describes one primitive leaf in a flattened packet layout.
     *
     * @param offset non-negative byte displacement from the root layout
     * @param type one of {@code u8}, {@code u16}, {@code i32} or {@code i64}
     * @param span source span of the primitive field name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Leaf(@Range(from = 0, to = Integer.MAX_VALUE) int offset, @NotNull String type,
                       @NotNull Span span) {

        /**
         * Validates the offset and closed primitive-type vocabulary.
         *
         * @throws NullPointerException if {@code type} or {@code span} is {@code null}
         * @throws IllegalArgumentException if {@code offset} is negative or {@code type} is unknown
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Leaf {
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(span, "span");
            if (offset < 0) {
                throw new IllegalArgumentException("offset must not be negative: " + offset);
            }
            if (!type.equals("u8") && !type.equals("u16") && !type.equals("i32") && !type.equals("i64")) {
                throw new IllegalArgumentException("unknown primitive field type: " + type);
            }
        }
    }

    // @formatter:off
    // @start region="packetLeaves"
    /**
     * Flattens a fixed layout iteratively in declaration-order depth-first order.
     *
     * <p>Nested layouts with fixed size zero have no primitive leaves, so the walk does not expand them repeatedly.
     *
     * @param resolved complete layout analysis
     * @param root root layout to flatten
     * @return immutable primitive leaves with absolute byte displacements
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code root} is unsized, contains poison or exceeds {@link #MAX_LEAVES}
     */
    @NotNull
    static List<Leaf> leaves(@NotNull final Resolved resolved, @NotNull final Layout root) {
        Objects.requireNonNull(resolved, "resolved");
        Objects.requireNonNull(root, "root");
        final Integer rootSize = resolved.sizes().get(root);
        if (rootSize == null || rootSize < 0) {
            throw new IllegalArgumentException("layout " + root.name().text() + " has no fixed size");
        }
        final List<Leaf> result = new ArrayList<>();
        final ArrayDeque<Frame> stack = new ArrayDeque<>();
        stack.push(new Frame(root, 0, 0));
        while (!stack.isEmpty()) {
            final Frame frame = stack.pop();
            if (frame.index() >= frame.layout().fields().size()) {
                continue;
            }
            final Field field = frame.layout().fields().get(frame.index());
            final FieldType type = resolved.fields().get(frame.layout()).get(frame.index());
            final int size = fieldSize(resolved, root, type);
            stack.push(new Frame(frame.layout(), frame.index() + 1, frame.offset() + size));
            switch (type) {
                case Builtin builtin -> {
                    if (result.size() == MAX_LEAVES) {
                        throw new IllegalArgumentException(
                                root.name().text() + " has more than " + MAX_LEAVES + " primitive fields");
                    }
                    result.add(new Leaf(frame.offset(), builtin.name(), field.nameSpan()));
                }
                case Nested nested -> {
                    if (size != 0) {
                        stack.push(new Frame(nested.target(), 0, frame.offset()));
                    }
                }
                case Poison _ -> throw new IllegalArgumentException(
                        "layout " + root.name().text() + " contains an unresolved field");
            }
        }
        return List.copyOf(result);
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="packetInterpreter"
    /**
     * Creates a loop-based reader over an immutable flattened plan.
     *
     * @param leaves primitive leaves in declaration order
     * @return immutable interpreted reader
     * @throws NullPointerException if {@code leaves} or an element is {@code null}
     * @throws IllegalArgumentException if more than {@link #MAX_LEAVES} leaves are supplied
     */
    @NotNull
    public static PacketReader interpreter(@NotNull final List<Leaf> leaves) {
        final List<Leaf> plan = copyLeaves(leaves);
        return (buffer, offset) -> {
            Objects.requireNonNull(buffer, "buffer");
            requireOffset(offset);
            final long[] values = new long[plan.size()];
            for (int index = 0; index < plan.size(); index++) {
                final Leaf leaf = plan.get(index);
                values[index] = read(leaf.type(), buffer, offset + leaf.offset());
            }
            return values;
        };
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="packetTrampoline"
    /**
     * Creates a generated interface implementation backed by one method-handle tree.
     *
     * @param leaves primitive leaves in declaration order
     * @return immutable trampoline reader
     * @throws NullPointerException if {@code leaves} or an element is {@code null}
     * @throws IllegalArgumentException if more than {@link #MAX_LEAVES} leaves are supplied
     */
    @NotNull
    public static PacketReader trampoline(@NotNull final List<Leaf> leaves) {
        final List<Leaf> plan = copyLeaves(leaves);
        MethodHandle tree = MethodHandles.identity(long[].class).asCollector(long[].class, plan.size());
        for (int index = plan.size() - 1; index >= 0; index--) {
            final Leaf leaf = plan.get(index);
            final MethodHandle add = MethodHandles.insertArguments(SUM, 1, leaf.offset());
            final MethodHandle reader = MethodHandles.filterArguments(reader(leaf.type()), 1, add);
            tree = MethodHandles.collectArguments(tree, index, reader);
        }
        final int[] reorder = new int[plan.size() * 2];
        for (int index = 0; index < plan.size(); index++) {
            reorder[index * 2] = 0;
            reorder[index * 2 + 1] = 1;
        }
        final MethodHandle rawTarget = MethodHandles.permuteArguments(
                tree,
                MethodType.methodType(long[].class, ByteBuffer.class, int.class),
                reorder);
        final MethodHandle target = MethodHandles.filterArguments(rawTarget, 0, REQUIRE_BUFFER, REQUIRE_OFFSET);
        return Trampolines.implement(DefinerAnchor.framework(), PacketReader.class, target);
    }
    // @end
    // @formatter:on

    /**
     * Emits and defines an isolated-loader class whose line table maps each primitive read to its field span.
     *
     * @param name nominal generated class name
     * @param leaves primitive leaves in declaration order
     * @param traces translator receiving the defined class's line map
     * @return immutable trampoline reader calling the emitted static method
     * @throws NullPointerException if an argument or leaf is {@code null}
     * @throws IllegalArgumentException if more than {@link #MAX_LEAVES} leaves are supplied
     * @throws de.splatgames.aether.nodes.jvm.JvmEmitException if class emission fails
     */
    @NotNull
    public static PacketReader compiled(@NotNull final ClassDesc name, @NotNull final List<Leaf> leaves,
                                        @NotNull final GuestTraceTranslator traces) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(traces, "traces");
        final List<Leaf> plan = copyLeaves(leaves);
        // @formatter:off
        // @start region="packetCompiledEmit"
        final LineMapper lines = LineMapper.synthetic();
        final ClassDesc byteBuffer = ClassDesc.of(ByteBuffer.class.getName());
        final MethodTypeDesc type = MethodTypeDesc.of(
                ConstantDescs.CD_long.arrayType(), byteBuffer, ConstantDescs.CD_int);
        final EmittedClass emitted = JvmEmitter.defaults().emit(
                name,
                lines,
                classBuilder -> classBuilder
                        .withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL)
                        .withMethodBody(
                                "read",
                                type,
                                ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                                code -> {
                                    code.loadConstant(plan.size()).newarray(TypeKind.LONG).astore(2);
                                    for (int index = 0; index < plan.size(); index++) {
                                        final Leaf leaf = plan.get(index);
                                        lines.mark(code, leaf.span());
                                        code.aload(2).loadConstant(index);
                                        emitRead(code, byteBuffer, leaf);
                                        code.lastore();
                                    }
                                    code.aload(2).areturn();
                                }))
                .emittedOrThrow();
        // @end
        // @formatter:on
        final ClassLoader parent = Objects.requireNonNull(
                PacketCodecs.class.getClassLoader(), "packet codec class loader");
        final DefinedClass defined = ClassDefiner.isolatedLoader(parent).define(emitted, null);
        traces.register(defined);
        final MethodHandle rawTarget = defined.findStatic("read", type);
        final MethodHandle target = MethodHandles.filterArguments(rawTarget, 0, REQUIRE_BUFFER, REQUIRE_OFFSET);
        return Trampolines.implement(DefinerAnchor.framework(), PacketReader.class, target);
    }

    /**
     * Finds the first mapped packet field in a generated reader failure.
     *
     * <p>A non-null result identifies the field whose absolute read exceeded the available input. The method translates
     * the throwable directly because a data-bound failure is not a generated-code linkage bug.
     *
     * @param traces translator with the compiled reader registered
     * @param failure generated reader failure
     * @return first mapped field span, or {@code null} when no registered generated frame is present
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    public static Span failedField(@NotNull final GuestTraceTranslator traces, @NotNull final Throwable failure) {
        Objects.requireNonNull(traces, "traces");
        Objects.requireNonNull(failure, "failure");
        // @formatter:off
        // @start region="packetFailedFieldBody"
        for (final MappedFrame frame : traces.translate(failure)) {
            if (frame.span() != null) {
                return frame.span();
            }
        }
        return null;
        // @end
        // @formatter:on
    }

    /**
     * Validates and copies a reader plan at the public factory boundary.
     *
     * @param leaves caller-owned leaf list
     * @return immutable validated copy
     * @throws NullPointerException if the list or an element is {@code null}
     * @throws IllegalArgumentException if the plan exceeds {@link #MAX_LEAVES}
     */
    @NotNull
    private static List<Leaf> copyLeaves(@NotNull final List<Leaf> leaves) {
        final List<Leaf> plan = List.copyOf(Objects.requireNonNull(leaves, "leaves"));
        if (plan.size() > MAX_LEAVES) {
            throw new IllegalArgumentException("reader has more than " + MAX_LEAVES + " primitive fields");
        }
        return plan;
    }

    /**
     * Returns one field's fixed size while rejecting an inconsistent analysis result.
     *
     * @param resolved complete layout analysis
     * @param root root layout named in failure messages
     * @param type field type to size
     * @return non-negative field byte count
     * @throws IllegalArgumentException if a nested or poisoned field is unsized
     */
    private static int fieldSize(@NotNull final Resolved resolved, @NotNull final Layout root,
                                 @NotNull final FieldType type) {
        return switch (type) {
            case Builtin builtin -> builtin.bytes();
            case Nested nested -> {
                final Integer size = resolved.sizes().get(nested.target());
                if (size == null || size < 0) {
                    throw new IllegalArgumentException("layout " + root.name().text() + " has no fixed size");
                }
                yield size;
            }
            case Poison _ -> throw new IllegalArgumentException(
                    "layout " + root.name().text() + " contains an unresolved field");
        };
    }

    /**
     * Emits one absolute primitive read into a generated long-array store.
     *
     * <p>The conversion mirrors {@link #read(String, ByteBuffer, int)} and the four private primitive readers. Keeping
     * these copies cross-referenced makes changes to unsigned masking or sign extension reviewable together.
     *
     * @param code generated reader body
     * @param byteBuffer nominal byte-buffer descriptor
     * @param leaf primitive leaf to read
     * @throws IllegalStateException if {@code leaf} has an unknown primitive type
     */
    private static void emitRead(@NotNull final CodeBuilder code, @NotNull final ClassDesc byteBuffer,
                                 @NotNull final Leaf leaf) {
        code.aload(0).iload(1).loadConstant(leaf.offset()).iadd();
        switch (leaf.type()) {
            case "u8" -> code.invokevirtual(
                            byteBuffer,
                            "get",
                            MethodTypeDesc.of(ConstantDescs.CD_byte, ConstantDescs.CD_int))
                    .loadConstant(0xFF)
                    .iand()
                    .i2l();
            case "u16" -> code.invokevirtual(
                            byteBuffer,
                            "getShort",
                            MethodTypeDesc.of(ConstantDescs.CD_short, ConstantDescs.CD_int))
                    .loadConstant(0xFFFF)
                    .iand()
                    .i2l();
            case "i32" -> code.invokevirtual(
                            byteBuffer,
                            "getInt",
                            MethodTypeDesc.of(ConstantDescs.CD_int, ConstantDescs.CD_int))
                    .i2l();
            case "i64" -> code.invokevirtual(
                    byteBuffer,
                    "getLong",
                    MethodTypeDesc.of(ConstantDescs.CD_long, ConstantDescs.CD_int));
            default -> throw new IllegalStateException("unknown primitive field type: " + leaf.type());
        }
    }

    /**
     * Selects the prelinked primitive reader used by the method-handle tree.
     *
     * @param type primitive packet-language type
     * @return exact {@code (ByteBuffer, int)long} reader
     * @throws IllegalStateException if {@code type} is unknown
     */
    @NotNull
    private static MethodHandle reader(@NotNull final String type) {
        return switch (type) {
            case "u8" -> READ_U8;
            case "u16" -> READ_U16;
            case "i32" -> READ_I32;
            case "i64" -> READ_I64;
            default -> throw new IllegalStateException("unknown primitive field type: " + type);
        };
    }

    /**
     * Dispatches one interpreted primitive read.
     *
     * <p>The switch mirrors {@link #emitRead(CodeBuilder, ClassDesc, Leaf)}; both paths use the same four private
     * readers' signedness contract.
     *
     * @param type primitive packet-language type
     * @param buffer caller-owned wire buffer
     * @param index absolute byte index
     * @return zero- or sign-extended primitive value
     * @throws IllegalStateException if {@code type} is unknown
     */
    private static long read(@NotNull final String type, @NotNull final ByteBuffer buffer, final int index) {
        return switch (type) {
            case "u8" -> readU8(buffer, index);
            case "u16" -> readU16(buffer, index);
            case "i32" -> readI32(buffer, index);
            case "i64" -> readI64(buffer, index);
            default -> throw new IllegalStateException("unknown primitive field type: " + type);
        };
    }

    /**
     * Rejects a null buffer even when an empty plan performs no primitive read.
     *
     * @param buffer caller-owned wire buffer
     * @return the same non-null buffer
     * @throws NullPointerException if {@code buffer} is {@code null}
     */
    @NotNull
    private static ByteBuffer requireBuffer(@NotNull final ByteBuffer buffer) {
        return Objects.requireNonNull(buffer, "buffer");
    }

    /**
     * Rejects a negative layout base offset before an empty plan can bypass buffer reads.
     *
     * @param offset absolute layout base offset
     * @return the same non-negative offset
     * @throws IndexOutOfBoundsException if {@code offset} is negative
     */
    private static int requireOffset(final int offset) {
        if (offset < 0) {
            throw new IndexOutOfBoundsException("offset must not be negative: " + offset);
        }
        return offset;
    }

    /**
     * Reads one unsigned byte at an absolute index.
     *
     * @param buffer caller-owned wire buffer
     * @param index absolute byte index
     * @return value from 0 through 255
     */
    private static long readU8(@NotNull final ByteBuffer buffer, final int index) {
        return buffer.get(index) & 0xFFL;
    }

    /**
     * Reads one unsigned short at an absolute index using the buffer's byte order.
     *
     * @param buffer caller-owned wire buffer
     * @param index absolute byte index
     * @return value from 0 through 65535
     */
    private static long readU16(@NotNull final ByteBuffer buffer, final int index) {
        return buffer.getShort(index) & 0xFFFFL;
    }

    /**
     * Reads one signed integer at an absolute index using the buffer's byte order.
     *
     * @param buffer caller-owned wire buffer
     * @param index absolute byte index
     * @return sign-extended integer value
     */
    private static long readI32(@NotNull final ByteBuffer buffer, final int index) {
        return buffer.getInt(index);
    }

    /**
     * Reads one signed long at an absolute index using the buffer's byte order.
     *
     * @param buffer caller-owned wire buffer
     * @param index absolute byte index
     * @return signed long value
     */
    private static long readI64(@NotNull final ByteBuffer buffer, final int index) {
        return buffer.getLong(index);
    }

    /**
     * Represents one suspended iterative flattening step.
     *
     * @param layout current layout
     * @param index next field index in that layout
     * @param offset absolute displacement of that field
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Frame(@NotNull Layout layout, int index, int offset) {
    }
}
