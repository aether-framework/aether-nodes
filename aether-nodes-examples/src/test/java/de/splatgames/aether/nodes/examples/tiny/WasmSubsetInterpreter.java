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

package de.splatgames.aether.nodes.examples.tiny;

import de.splatgames.aether.nodes.wasm.code.BlockType;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedExport;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedFunction;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedInstruction;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedModule;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedType;
import de.splatgames.aether.nodes.wasm.decode.module.ExternKind;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.Objects;

/**
 * Executes the integer and structured-control subset emitted by the tiny examples.
 *
 * <p>The interpreter deliberately shares no control-flow implementation with either backend. Unsupported valid
 * WebAssembly is a test failure rather than an implicit extension of the subset.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class WasmSubsetInterpreter {

    /**
     * Maximum nested direct-call depth accepted by the test interpreter.
     */
    private static final int MAX_CALL_DEPTH = 256;

    /**
     * Prevents construction of the test interpreter facade.
     */
    private WasmSubsetInterpreter() {
    }

    /**
     * Represents normal return or deterministic instruction-budget exhaustion.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    sealed interface Outcome permits Returned, OutOfFuel {
    }

    /**
     * Carries one returned 64-bit value.
     *
     * @param value returned value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Returned(long value) implements Outcome {
    }

    /**
     * Marks deterministic instruction-budget exhaustion.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record OutOfFuel() implements Outcome {
    }

    /**
     * Executes an exported function with a budget shared by all direct calls.
     *
     * @param module decoded module to execute
     * @param export exact exported function name
     * @param arguments function arguments in declaration order
     * @param fuel maximum number of executed instructions
     * @return returned value or out-of-fuel outcome
     */
    @NotNull
    static Outcome run(@NotNull final DecodedModule module, @NotNull final String export,
                       @NotNull final long[] arguments, final long fuel) {
        Objects.requireNonNull(module, "module");
        Objects.requireNonNull(export, "export");
        Objects.requireNonNull(arguments, "arguments");
        final DecodedExport declaration = module.exports().stream()
                .filter(candidate -> candidate.name().equals(export))
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing export: " + export));
        if (declaration.kind() != ExternKind.FUNC || declaration.index() > Integer.MAX_VALUE) {
            throw new AssertionError("export is not a supported function: " + declaration);
        }
        return new Machine(module, fuel).invoke((int) declaration.index(), arguments, 0);
    }

    /**
     * Holds immutable module metadata, prepared bodies and the shared remaining budget.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Machine {

        /**
         * Decoded module being interpreted.
         */
        @NotNull
        private final DecodedModule module;

        /**
         * Lazily prepared bodies indexed by defined-function index.
         */
        private final Prepared @NotNull [] prepared;

        /**
         * Remaining instruction budget shared by nested calls.
         */
        private long fuel;

        /**
         * Creates one interpreter run.
         *
         * @param module decoded module
         * @param fuel initial instruction budget
         */
        private Machine(@NotNull final DecodedModule module, final long fuel) {
            this.module = module;
            this.prepared = new Prepared[module.functions().size()];
            this.fuel = fuel;
        }

        /**
         * Invokes one function by absolute function-space index.
         *
         * @param functionIndex absolute function index
         * @param arguments function arguments
         * @param depth current direct-call depth
         * @return returned value or out-of-fuel outcome
         */
        @NotNull
        private Outcome invoke(final int functionIndex, @NotNull final long[] arguments, final int depth) {
            if (depth > MAX_CALL_DEPTH) {
                throw new AssertionError("direct-call depth exceeds " + MAX_CALL_DEPTH);
            }
            final int imported = this.module.importCount(ExternKind.FUNC);
            final int definedIndex = functionIndex - imported;
            if (definedIndex < 0 || definedIndex >= this.module.functions().size()) {
                throw new AssertionError("unsupported or absent function index: " + functionIndex);
            }
            final DecodedFunction function = this.module.functions().get(definedIndex);
            final FuncType type = functionType(function);
            if (arguments.length != type.params().size() || type.results().size() > 1) {
                throw new AssertionError("unsupported function arity: " + type);
            }
            if (function.localCount() > Integer.MAX_VALUE - arguments.length) {
                throw new AssertionError("too many locals for test interpreter: " + function.localCount());
            }
            final long[] locals = new long[arguments.length + (int) function.localCount()];
            System.arraycopy(arguments, 0, locals, 0, arguments.length);
            final LongStack operands = new LongStack();
            final List<Control> controls = new ArrayList<>();
            final Prepared body = this.prepare(definedIndex, function);
            int pc = 0;
            while (pc < body.instructions().size()) {
                if (this.fuel-- <= 0L) {
                    return new OutOfFuel();
                }
                final DecodedInstruction instruction = body.instructions().get(pc);
                if (instruction.prefix() != 0) {
                    throw unsupported(instruction);
                }
                switch (instruction.code()) {
                    case 0x00 -> throw new AssertionError("WebAssembly unreachable executed");
                    case 0x02, 0x03 -> {
                        requireEmpty(instruction);
                        controls.add(new Control(pc, body.endAt(pc), instruction.code(), operands.size()));
                        pc++;
                    }
                    case 0x04 -> {
                        requireEmpty(instruction);
                        final int end = body.endAt(pc);
                        final long condition = operands.pop();
                        controls.add(new Control(pc, end, instruction.code(), operands.size()));
                        if (condition == 0L) {
                            final int alternative = body.elseAt(pc);
                            if (alternative < 0) {
                                controls.removeLast();
                                pc = end + 1;
                            } else {
                                pc = alternative + 1;
                            }
                        } else {
                            pc++;
                        }
                    }
                    case 0x05 -> {
                        final Control control = removeTop(controls, pc);
                        operands.truncate(control.operandHeight());
                        pc = control.end() + 1;
                    }
                    case 0x0B -> {
                        if (controls.isEmpty()) {
                            return finish(type, operands);
                        }
                        final Control control = controls.removeLast();
                        if (control.end() != pc) {
                            throw new AssertionError("mismatched structured end at instruction " + pc);
                        }
                        operands.truncate(control.operandHeight());
                        pc++;
                    }
                    case 0x0C -> pc = branch(controls, operands, branchDepth(instruction, 0));
                    case 0x0E -> {
                        final long selector = operands.pop() & 0xFFFF_FFFFL;
                        final int defaultIndex = instruction.immediateCount() - 1;
                        if (defaultIndex < 0) {
                            throw unsupported(instruction);
                        }
                        final int selected = Long.compareUnsigned(selector, defaultIndex) < 0
                                ? (int) selector : defaultIndex;
                        pc = branch(controls, operands, branchDepth(instruction, selected));
                    }
                    case 0x0F -> {
                        return finish(type, operands);
                    }
                    case 0x10 -> {
                        final int callee = checkedIndex(instruction.immediate(0), "function");
                        final FuncType calleeType = functionType(callee);
                        final long[] callArguments = new long[calleeType.params().size()];
                        for (int index = callArguments.length - 1; index >= 0; index--) {
                            callArguments[index] = operands.pop();
                        }
                        final Outcome outcome = this.invoke(callee, callArguments, depth + 1);
                        if (outcome instanceof OutOfFuel) {
                            return outcome;
                        }
                        if (calleeType.results().size() == 1) {
                            operands.push(((Returned) outcome).value());
                        }
                        pc++;
                    }
                    case 0x1B -> {
                        final long condition = operands.pop();
                        final long second = operands.pop();
                        final long first = operands.pop();
                        operands.push(condition != 0L ? first : second);
                        pc++;
                    }
                    case 0x20 -> {
                        operands.push(locals[localIndex(instruction, locals.length)]);
                        pc++;
                    }
                    case 0x21 -> {
                        locals[localIndex(instruction, locals.length)] = operands.pop();
                        pc++;
                    }
                    case 0x42 -> {
                        operands.push(instruction.immediate(0));
                        pc++;
                    }
                    case 0x50 -> {
                        operands.push(operands.pop() == 0L ? 1L : 0L);
                        pc++;
                    }
                    case 0x52 -> compare(operands, (left, right) -> left != right);
                    case 0x53 -> compare(operands, (left, right) -> left < right);
                    case 0x54 -> compare(operands, (left, right) -> Long.compareUnsigned(left, right) < 0);
                    case 0x7C -> binary(operands, (left, right) -> left + right);
                    case 0x7D -> binary(operands, (left, right) -> left - right);
                    case 0x7E -> binary(operands, (left, right) -> left * right);
                    case 0xA7 -> {
                        operands.push(operands.pop() & 0xFFFF_FFFFL);
                        pc++;
                    }
                    case 0xAD -> {
                        operands.push(operands.pop() & 0xFFFF_FFFFL);
                        pc++;
                    }
                    default -> throw unsupported(instruction);
                }
                if (instruction.code() == 0x52 || instruction.code() == 0x53 || instruction.code() == 0x54
                        || instruction.code() == 0x7C || instruction.code() == 0x7D
                        || instruction.code() == 0x7E) {
                    pc++;
                }
            }
            throw new AssertionError("function body has no final end");
        }

        /**
         * Resolves and checks one defined function's declaration type.
         *
         * @param function decoded function
         * @return function type
         */
        @NotNull
        private FuncType functionType(@NotNull final DecodedFunction function) {
            if (function.typeIndex() > Integer.MAX_VALUE || function.typeIndex() >= this.module.types().size()) {
                throw new AssertionError("function type index is out of range: " + function.typeIndex());
            }
            final DecodedType decoded = this.module.types().get((int) function.typeIndex());
            if (!(decoded.composite() instanceof FuncType type)) {
                throw new AssertionError("function does not reference a function type: " + decoded);
            }
            return type;
        }

        /**
         * Resolves an absolute function index to its declaration type.
         *
         * @param functionIndex absolute function-space index
         * @return function type
         */
        @NotNull
        private FuncType functionType(final int functionIndex) {
            final int definedIndex = functionIndex - this.module.importCount(ExternKind.FUNC);
            if (definedIndex < 0 || definedIndex >= this.module.functions().size()) {
                throw new AssertionError("unsupported or absent callee: " + functionIndex);
            }
            return this.functionType(this.module.functions().get(definedIndex));
        }

        /**
         * Flattens one lazily decoded body and pairs its structured delimiters once.
         *
         * @param index defined-function index
         * @param function decoded function body
         * @return cached prepared body
         */
        @NotNull
        private Prepared prepare(final int index, @NotNull final DecodedFunction function) {
            Prepared result = this.prepared[index];
            if (result == null) {
                result = Prepared.of(function);
                this.prepared[index] = result;
            }
            return result;
        }
    }

    /**
     * Stores one flattened body and constant-time delimiter lookups.
     *
     * @param instructions instructions in binary order
     * @param ends opener-to-end instruction indices, or {@code -1}
     * @param alternatives if-opener-to-else instruction indices, or {@code -1}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Prepared(@NotNull List<DecodedInstruction> instructions, int @NotNull [] ends,
                            int @NotNull [] alternatives) {

        /**
         * Flattens and validates the delimiter nesting of one function body.
         *
         * @param function decoded function
         * @return prepared immutable body
         */
        @NotNull
        private static Prepared of(@NotNull final DecodedFunction function) {
            final List<DecodedInstruction> instructions = new ArrayList<>();
            function.body().forEach(instructions::add);
            final int[] ends = new int[instructions.size()];
            final int[] alternatives = new int[instructions.size()];
            Arrays.fill(ends, -1);
            Arrays.fill(alternatives, -1);
            final Deque<Integer> openers = new ArrayDeque<>();
            for (int index = 0; index < instructions.size(); index++) {
                final int code = instructions.get(index).code();
                if (code == 0x02 || code == 0x03 || code == 0x04) {
                    openers.addLast(index);
                } else if (code == 0x05) {
                    if (openers.isEmpty() || instructions.get(openers.getLast()).code() != 0x04) {
                        throw new AssertionError("unmatched else at instruction " + index);
                    }
                    alternatives[openers.getLast()] = index;
                } else if (code == 0x0B && !openers.isEmpty()) {
                    ends[openers.removeLast()] = index;
                }
            }
            if (!openers.isEmpty()) {
                throw new AssertionError("unterminated structured instruction at " + openers.getLast());
            }
            return new Prepared(List.copyOf(instructions), ends, alternatives);
        }

        /**
         * Returns the paired end index for one opener.
         *
         * @param opener opener instruction index
         * @return paired end index
         */
        private int endAt(final int opener) {
            final int result = this.ends[opener];
            if (result < 0) {
                throw new AssertionError("structured instruction has no end: " + opener);
            }
            return result;
        }

        /**
         * Returns the paired else index, or {@code -1} when absent.
         *
         * @param opener if instruction index
         * @return paired else index or {@code -1}
         */
        private int elseAt(final int opener) {
            return this.alternatives[opener];
        }
    }

    /**
     * Identifies one active structured-control construct.
     *
     * @param opener opener instruction index
     * @param end matching end instruction index
     * @param code opener opcode
     * @param operandHeight operand stack height at entry
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Control(int opener, int end, int code, int operandHeight) {
    }

    /**
     * Mutable unboxed operand stack for one invocation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class LongStack {

        /**
         * Current stack storage.
         */
        private long @NotNull [] values = new long[16];

        /**
         * Number of live entries.
         */
        private int size;

        /**
         * Creates an empty stack.
         */
        private LongStack() {
        }

        /**
         * Pushes one value.
         *
         * @param value value to push
         */
        private void push(final long value) {
            if (this.size == this.values.length) {
                this.values = Arrays.copyOf(this.values, this.values.length * 2);
            }
            this.values[this.size++] = value;
        }

        /**
         * Pops one value.
         *
         * @return former top value
         */
        private long pop() {
            if (this.size == 0) {
                throw new AssertionError("WebAssembly operand stack underflow");
            }
            return this.values[--this.size];
        }

        /**
         * Returns the current stack height.
         *
         * @return number of live values
         */
        private int size() {
            return this.size;
        }

        /**
         * Discards values above a structured-control entry height.
         *
         * @param height retained stack height
         */
        private void truncate(final int height) {
            if (height < 0 || height > this.size) {
                throw new AssertionError("invalid operand-stack truncation: " + height);
            }
            this.size = height;
        }
    }

    /**
     * Executes an integer comparison and pushes an i32 truth value.
     *
     * @param stack operand stack
     * @param comparison comparison operation
     */
    private static void compare(@NotNull final LongStack stack, @NotNull final Comparison comparison) {
        final long right = stack.pop();
        final long left = stack.pop();
        stack.push(comparison.test(left, right) ? 1L : 0L);
    }

    /**
     * Executes a wrapping binary integer operation.
     *
     * @param stack operand stack
     * @param operation binary operation
     */
    private static void binary(@NotNull final LongStack stack, @NotNull final Binary operation) {
        final long right = stack.pop();
        final long left = stack.pop();
        stack.push(operation.apply(left, right));
    }

    /**
     * Performs one depth-indexed structured branch.
     *
     * @param controls active structured constructs
     * @param operands operand stack to restore to target entry height
     * @param depth relative target depth
     * @return next instruction index
     */
    private static int branch(@NotNull final List<Control> controls, @NotNull final LongStack operands,
                              final int depth) {
        final int targetIndex = controls.size() - 1 - depth;
        if (targetIndex < 0) {
            throw new AssertionError("branch depth exceeds active controls: " + depth);
        }
        final Control target = controls.get(targetIndex);
        operands.truncate(target.operandHeight());
        while (controls.size() - 1 > targetIndex) {
            controls.removeLast();
        }
        if (target.code() == 0x03) {
            return target.opener() + 1;
        }
        controls.removeLast();
        return target.end() + 1;
    }

    /**
     * Decodes one branch-depth immediate.
     *
     * @param instruction branch instruction
     * @param index immediate index
     * @return checked depth
     */
    private static int branchDepth(@NotNull final DecodedInstruction instruction, final int index) {
        return checkedIndex(instruction.immediate(index), "branch depth");
    }

    /**
     * Decodes one bounded unsigned index.
     *
     * @param value decoded unsigned value
     * @param role index role for a failure message
     * @return checked Java index
     */
    private static int checkedIndex(final long value, @NotNull final String role) {
        if (value < 0L || value > Integer.MAX_VALUE) {
            throw new AssertionError(role + " exceeds test interpreter range: " + Long.toUnsignedString(value));
        }
        return (int) value;
    }

    /**
     * Decodes and bounds-checks a local index.
     *
     * @param instruction local instruction
     * @param localCount available local slots
     * @return local-array index
     */
    private static int localIndex(@NotNull final DecodedInstruction instruction, final int localCount) {
        final int index = checkedIndex(instruction.immediate(0), "local index");
        if (index >= localCount) {
            throw new AssertionError("local index is out of range: " + index);
        }
        return index;
    }

    /**
     * Rejects a nonempty structured-control signature.
     *
     * @param instruction structured instruction
     */
    private static void requireEmpty(@NotNull final DecodedInstruction instruction) {
        if (!(instruction.blockType() instanceof BlockType.Empty)) {
            throw new AssertionError("nonempty block type is outside the test subset: " + instruction.blockType());
        }
    }

    /**
     * Removes the active if associated with an else instruction.
     *
     * @param controls active controls
     * @param alternative else instruction index
     * @return removed if control
     */
    @NotNull
    private static Control removeTop(@NotNull final List<Control> controls, final int alternative) {
        if (controls.isEmpty()) {
            throw new AssertionError("else has no active if at instruction " + alternative);
        }
        final Control result = controls.removeLast();
        if (result.code() != 0x04) {
            throw new AssertionError("else closes a non-if control at instruction " + alternative);
        }
        return result;
    }

    /**
     * Finishes one invocation according to its declared result count.
     *
     * @param type function type
     * @param operands operand stack
     * @return returned value, using zero for a result-less helper
     */
    @NotNull
    private static Returned finish(@NotNull final FuncType type, @NotNull final LongStack operands) {
        return new Returned(type.results().isEmpty() ? 0L : operands.pop());
    }

    /**
     * Creates a failure for an opcode outside the intentionally small subset.
     *
     * @param instruction unsupported instruction
     * @return assertion failure
     */
    @NotNull
    private static AssertionError unsupported(@NotNull final DecodedInstruction instruction) {
        return new AssertionError("unsupported WebAssembly instruction: " + instruction.name()
                + " at byte " + instruction.offset());
    }

    /**
     * Compares two integer values.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    private interface Comparison {

        /**
         * Tests the values.
         *
         * @param left left operand
         * @param right right operand
         * @return comparison result
         */
        boolean test(final long left, final long right);
    }

    /**
     * Combines two integer values.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    private interface Binary {

        /**
         * Applies the operation.
         *
         * @param left left operand
         * @param right right operand
         * @return operation result
         */
        long apply(final long left, final long right);
    }
}
