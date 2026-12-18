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

package de.splatgames.aether.nodes.wasm.validate;

import de.splatgames.aether.nodes.wasm.feature.WasmFeature;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.feature.WasmLimits;
import de.splatgames.aether.nodes.wasm.code.BlockType;
import de.splatgames.aether.nodes.wasm.code.MemoryOp;
import de.splatgames.aether.nodes.wasm.code.NumericOp;
import de.splatgames.aether.nodes.wasm.code.SimdOp;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedExpression;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedFunction;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedInstruction;
import de.splatgames.aether.nodes.wasm.internal.OperatorChecker;
import de.splatgames.aether.nodes.wasm.type.AbsHeapType;
import de.splatgames.aether.nodes.wasm.type.AddressType;
import de.splatgames.aether.nodes.wasm.type.ArrayType;
import de.splatgames.aether.nodes.wasm.type.FieldType;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.GlobalType;
import de.splatgames.aether.nodes.wasm.type.Limits;
import de.splatgames.aether.nodes.wasm.type.MemoryType;
import de.splatgames.aether.nodes.wasm.type.Mutability;
import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.RefType;
import de.splatgames.aether.nodes.wasm.type.StorageType;
import de.splatgames.aether.nodes.wasm.type.StructType;
import de.splatgames.aether.nodes.wasm.type.TableType;
import de.splatgames.aether.nodes.wasm.type.ValType;
import de.splatgames.aether.nodes.wasm.type.VecType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Applies instruction typing to decoded function bodies and constant expressions.
 *
 * <p>Mirrors the instruction typing of {@code BodyEncoder} and {@code ConstExprEncoder}; a rule changed in either is
 * changed here. The shared {@link OperatorChecker} owns the operand and control stacks. This mapper resolves decoded
 * indices and immediates, enforces module-context rules and converts the first expression-local failure into a problem.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CodeValidator {

    /**
     * Receives code problems, feature requirements, hard limits and work charges.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    interface Reporter {

        /**
         * Records the first invalid instruction in a function body.
         *
         * @param function function index in the combined index space
         * @param offset module-absolute instruction offset
         * @param detail bounded validation detail
         */
        void invalidCode(final long function, final int offset, @NotNull final String detail);

        /**
         * Records the first invalid instruction in a constant expression.
         *
         * @param offset module-absolute instruction offset
         * @param detail subject-prefixed bounded detail
         */
        void invalidModule(final int offset, @NotNull final String detail);

        /**
         * Records a validation-level feature requirement.
         *
         * @param offset module-absolute instruction offset
         * @param construct stable construct description
         * @param feature required feature
         */
        void feature(final int offset,
                @NotNull final String construct,
                @NotNull final WasmFeature feature);

        /**
         * Records a hard validator limit and stops validation.
         *
         * @param offset module-absolute instruction offset
         * @param limit stable limit label
         * @param actual measured value
         * @param maximum configured maximum
         */
        void limit(final int offset,
                @NotNull final String limit,
                final long actual,
                final long maximum);

        /**
         * Charges bounded cancellation work.
         *
         * @param amount positive work units
         */
        void tick(final long amount);
    }

    /**
     * Resolved module type definitions.
     */
    @NotNull
    private final TypeContext types;

    /**
     * Flat module index spaces and declared-function set.
     */
    @NotNull
    private final ModuleContext context;

    /**
     * Selected feature profile for validation-level constant-expression gates.
     */
    @NotNull
    private final WasmFeatures features;

    /**
     * Selected JavaScript-interface limit profile.
     */
    @NotNull
    private final WasmLimits limits;

    /**
     * Per-kind implementation-limit accumulator.
     */
    @NotNull
    private final LimitChecks limitChecks;

    /**
     * Module validation driver.
     */
    @NotNull
    private final Reporter reporter;

    /**
     * Current module-absolute instruction offset used by expression-local failures.
     */
    private int currentOffset;

    /**
     * Per-depth stamps for branch-table target deduplication.
     */
    private int @NotNull [] branchTargetMarks = new int[0];

    /**
     * Reusable distinct branch depths passed to the operand checker.
     */
    private int @NotNull [] branchTargetDepths = new int[0];

    /**
     * Next non-zero stamp for one branch table.
     */
    private int branchTargetStamp;

    /**
     * Description retained by the reusable parameterless expression checker.
     */
    @NotNull
    private static final String CONSTANT_EXPRESSION_DESCRIPTION = "constant expression";

    /**
     * Reused checker for parameterless constant expressions.
     */
    @Nullable
    private OperatorChecker constantChecker;

    /**
     * Result type currently retained by the reusable constant-expression checker.
     */
    @Nullable
    private ValType constantResult;

    /**
     * Singleton result sequence retained by the reusable constant-expression checker.
     */
    @Nullable
    private List<ValType> constantResults;

    /**
     * Creates one mapper sharing a module's immutable contexts.
     *
     * @param types resolved module types
     * @param context flat module index spaces
     * @param features selected feature profile
     * @param limits selected implementation limits
     * @param limitChecks per-kind implementation-limit accumulator
     * @param reporter validation driver
     * @throws NullPointerException if an argument is {@code null}
     */
    CodeValidator(@NotNull final TypeContext types,
            @NotNull final ModuleContext context,
            @NotNull final WasmFeatures features,
            @NotNull final WasmLimits limits,
            @NotNull final LimitChecks limitChecks,
            @NotNull final Reporter reporter) {
        this.types = Objects.requireNonNull(types, "types");
        this.context = Objects.requireNonNull(context, "context");
        this.features = Objects.requireNonNull(features, "features");
        this.limits = Objects.requireNonNull(limits, "limits");
        this.limitChecks = Objects.requireNonNull(limitChecks, "limitChecks");
        this.reporter = Objects.requireNonNull(reporter, "reporter");
    }

    /**
     * Validates one decoded function body and records at most its first error.
     *
     * @param functionIndex function index in the combined import-and-definition space
     * @param function decoded definition
     * @param type resolved declared function type
     */
    void body(final long functionIndex,
            @NotNull final DecodedFunction function,
            @NotNull final FuncType type) {
        final OperatorChecker checker = checker(type.params(), type.results(), "function body");
        for (final DecodedFunction.LocalGroup local : function.localGroups()) {
            final long unknown = this.types.checkValType(local.type(), this.types.size());
            if (unknown >= 0) {
                this.reporter.invalidCode(
                        functionIndex,
                        function.bodyOffset(),
                        "local declaration: unknown type " + unsigned(unknown));
                return;
            }
            checker.declareLocals(local.type(), local.count());
        }
        try {
            for (final DecodedInstruction instruction : function.body()) {
                this.currentOffset = instruction.offset();
                this.reporter.tick(1);
                final boolean finished = instruction(checker, instruction);
                if (!finished && checker.height() > WasmValidator.MAX_OPERAND_STACK_HEIGHT) {
                    this.reporter.limit(
                            instruction.offset(),
                            "operand stack height",
                            checker.height(),
                            WasmValidator.MAX_OPERAND_STACK_HEIGHT);
                }
            }
        } catch (final ValidationFailure failure) {
            this.reporter.invalidCode(functionIndex, this.currentOffset, failure.detail());
        }
    }

    /**
     * Validates one constant expression and records at most its first error.
     *
     * @param subject stable module-level subject
     * @param expression decoded expression
     * @param expected expected single result type
     * @param visibleGlobals exclusive global index visible to {@code global.get}
     * @throws NullPointerException if a reference argument is {@code null}
     */
    void constant(@NotNull final String subject,
            @NotNull final DecodedExpression expression,
            @NotNull final ValType expected,
            final int visibleGlobals) {
        constant(
                Objects.requireNonNull(subject, "subject"),
                expression,
                expected,
                visibleGlobals,
                -1,
                -1);
    }

    /**
     * Validates an element initializer without formatting its subject unless a failure requires it.
     *
     * @param segment element-segment index
     * @param item item index inside the element segment
     * @param expression decoded expression
     * @param expected expected single result type
     * @param visibleGlobals exclusive global index visible to {@code global.get}
     */
    void elementItemConstant(final int segment,
            final int item,
            @NotNull final DecodedExpression expression,
            @NotNull final ValType expected,
            final int visibleGlobals) {
        constant(null, expression, expected, visibleGlobals, segment, item);
    }

    /**
     * Validates one constant expression with a lazily formatted module-level subject.
     *
     * @param subject preformatted subject, or {@code null} for an element item
     * @param expression decoded expression
     * @param expected expected single result type
     * @param visibleGlobals exclusive global index visible to {@code global.get}
     * @param segment element-segment index when {@code subject} is {@code null}
     * @param item element-item index when {@code subject} is {@code null}
     */
    private void constant(@Nullable final String subject,
            @NotNull final DecodedExpression expression,
            @NotNull final ValType expected,
            final int visibleGlobals,
            final int segment,
            final int item) {
        final OperatorChecker checker = constantChecker(expected);
        try {
            for (final DecodedInstruction instruction : expression) {
                this.currentOffset = instruction.offset();
                this.reporter.tick(1);
                if (!constantInstruction(instruction)) {
                    throw failure(
                            instruction.name(),
                            "constant expression required: " + instruction.name()
                                    + " is not a constant instruction");
                }
                if (instruction.prefix() == 0 && instruction.code() == 0xD2) {
                    final long function = instruction.immediate(0);
                    this.context.declareFunction(function);
                }
                if (extendedConstant(instruction) && !this.features.has(WasmFeature.EXTENDED_CONST)) {
                    this.reporter.feature(
                            instruction.offset(),
                            "instruction " + instruction.name() + " in a constant expression",
                            WasmFeature.EXTENDED_CONST);
                    return;
                }
                if (instruction.prefix() == 0 && instruction.code() == 0x23) {
                    final long global = instruction.immediate(0);
                    if (global < 0 || global >= visibleGlobals) {
                        throw failure(instruction.name(), "unknown global " + unsigned(global));
                    }
                    final GlobalType globalType = this.context.global(global);
                    if (globalType == null) {
                        throw failure(instruction.name(), "unknown global " + unsigned(global));
                    }
                    if (globalType.mutability() == Mutability.VAR) {
                        throw failure(
                                instruction.name(),
                                "constant expression required: global.get of the mutable global " + global);
                    }
                    if (global >= this.context.importedGlobals() && !this.features.has(WasmFeature.GC)) {
                        this.reporter.feature(
                                instruction.offset(),
                                "global.get of a defined global in a constant expression",
                                WasmFeature.GC);
                        return;
                    }
                }
                final boolean finished = instruction(checker, instruction);
                if (!finished && checker.height() > WasmValidator.MAX_OPERAND_STACK_HEIGHT) {
                    this.reporter.limit(
                            instruction.offset(),
                            "operand stack height",
                            checker.height(),
                            WasmValidator.MAX_OPERAND_STACK_HEIGHT);
                }
            }
        } catch (final ValidationFailure failure) {
            final String resolvedSubject = subject == null
                    ? "element segment " + segment + " item " + item
                    : subject;
            this.reporter.invalidModule(
                    this.currentOffset, qualifyConstantFailure(resolvedSubject, failure.detail()));
        }
    }

    /**
     * Returns the retained checker prepared for one parameterless constant expression.
     *
     * @param expected expected single result type
     * @return reset checker for the expression
     */
    @NotNull
    private OperatorChecker constantChecker(@NotNull final ValType expected) {
        final List<ValType> results = constantResults(expected);
        if (this.constantChecker == null) {
            this.constantChecker = checker(List.of(), results, CONSTANT_EXPRESSION_DESCRIPTION);
        } else {
            this.constantChecker.resetEmptyParameters(results, CONSTANT_EXPRESSION_DESCRIPTION);
        }
        return this.constantChecker;
    }

    /**
     * Returns a retained singleton result sequence for the current expected type.
     *
     * @param expected expected single result type
     * @return immutable singleton result sequence
     */
    @NotNull
    private List<ValType> constantResults(@NotNull final ValType expected) {
        if (!expected.equals(this.constantResult)) {
            this.constantResult = expected;
            this.constantResults = List.of(expected);
        }
        return Objects.requireNonNull(this.constantResults, "constant expression results");
    }

    /**
     * Prefixes an expression failure and replaces the retained generic frame description lazily.
     *
     * @param subject module-level expression subject
     * @param detail checker failure detail
     * @return subject-prefixed diagnostic detail
     */
    @NotNull
    private static String qualifyConstantFailure(@NotNull final String subject, @NotNull final String detail) {
        return subject + ": " + detail.replace(
                CONSTANT_EXPRESSION_DESCRIPTION + " ends", subject + " ends");
    }

    /**
     * Creates one operator checker whose failures include bounded expected and actual stacks.
     *
     * @param params function or expression parameters
     * @param results function or expression results
     * @param description bounded body description
     * @return fresh checker
     */
    @NotNull
    private OperatorChecker checker(@NotNull final List<ValType> params,
            @NotNull final List<ValType> results,
            @NotNull final String description) {
        return new OperatorChecker(
                this.types::matches,
                (detail, instruction, expected, actual) -> new ValidationFailure(
                        instruction + ": " + detail
                                + " (expected " + StackText.render(expected)
                                + ", actual " + StackText.render(actual) + ")"),
                params,
                results,
                description);
    }

    /**
     * Dispatches one already decoded instruction to the shared checker.
     *
     * @param checker current function or expression checker
     * @param instruction decoded instruction
     * @return {@code true} only when the final function or expression end finished the checker
     * @throws IllegalStateException if the decoder exposes an unsupported instruction prefix
     */
    private boolean instruction(@NotNull final OperatorChecker checker,
            @NotNull final DecodedInstruction instruction) {
        final NumericOp numeric = instruction.numericOp();
        if (numeric != null) {
            apply(checker, instruction.name(), numeric.signature().params(), numeric.signature().results());
            return false;
        }
        final MemoryOp memory = instruction.memoryOp();
        if (memory != null) {
            memory(checker, instruction, memory);
            return false;
        }
        return switch (instruction.prefix()) {
            case 0 -> oneByte(checker, instruction);
            case 0xFB -> {
                gc(checker, instruction);
                yield false;
            }
            case 0xFC -> {
                bulk(checker, instruction);
                yield false;
            }
            case 0xFD -> {
                simd(checker, instruction);
                yield false;
            }
            default -> throw new IllegalStateException("decoded instruction has an unsupported prefix");
        };
    }

    /**
     * Dispatches a non-enum one-byte instruction.
     *
     * @param checker current checker
     * @param instruction decoded instruction
     * @return whether the final end finished the checker
     * @throws IllegalStateException if the decoder exposes an unhandled one-byte instruction
     */
    private boolean oneByte(@NotNull final OperatorChecker checker,
            @NotNull final DecodedInstruction instruction) {
        final String name = instruction.name();
        switch (instruction.code()) {
            case 0x00 -> checker.unreachable();
            case 0x01 -> {
                // No stack effect.
            }
            case 0x02 -> enter(checker, instruction, OperatorChecker.FrameKind.BLOCK, "block");
            case 0x03 -> enter(checker, instruction, OperatorChecker.FrameKind.LOOP, "loop");
            case 0x04 -> enter(checker, instruction, OperatorChecker.FrameKind.IF, "if");
            case 0x05 -> checker.elseBranch("else");
            case 0x08 -> throwTag(checker, instruction);
            case 0x0A -> terminate(checker, name, List.of(RefType.EXNREF));
            case 0x0B -> {
                if (checker.frameCount() == 1) {
                    checker.finish();
                    return true;
                }
                checker.exit();
            }
            case 0x0C -> checker.branch(label(checker, instruction, instruction.immediate(0)));
            case 0x0D -> checker.branchIf(label(checker, instruction, instruction.immediate(0)));
            case 0x0E -> branchTable(checker, instruction);
            case 0x0F -> checker.returnValue();
            case 0x10 -> call(checker, instruction, false);
            case 0x11 -> indirectCall(checker, instruction, false);
            case 0x12 -> call(checker, instruction, true);
            case 0x13 -> indirectCall(checker, instruction, true);
            case 0x14 -> referenceCall(checker, instruction, false);
            case 0x15 -> referenceCall(checker, instruction, true);
            case 0x1A -> {
                this.reporter.tick(1);
                checker.drop();
            }
            case 0x1B -> {
                this.reporter.tick(4);
                checker.select();
            }
            case 0x1C -> typedSelect(checker, instruction);
            case 0x1F -> tryTable(checker, instruction);
            case 0x20 -> local(checker, instruction, 0);
            case 0x21 -> local(checker, instruction, 1);
            case 0x22 -> local(checker, instruction, 2);
            case 0x23 -> global(checker, instruction, false);
            case 0x24 -> global(checker, instruction, true);
            case 0x25 -> tableGetSet(checker, instruction, false);
            case 0x26 -> tableGetSet(checker, instruction, true);
            case 0x3F -> memorySizeGrow(checker, instruction, false);
            case 0x40 -> memorySizeGrow(checker, instruction, true);
            case 0x41 -> apply(checker, name, List.of(), List.of(NumType.I32));
            case 0x42 -> apply(checker, name, List.of(), List.of(NumType.I64));
            case 0x43 -> apply(checker, name, List.of(), List.of(NumType.F32));
            case 0x44 -> apply(checker, name, List.of(), List.of(NumType.F64));
            case 0xD0 -> refNull(checker, instruction);
            case 0xD1 -> {
                this.reporter.tick(2);
                checker.refIsNull();
            }
            case 0xD2 -> refFunc(checker, instruction);
            case 0xD3 -> apply(checker, name, List.of(RefType.EQREF, RefType.EQREF), List.of(NumType.I32));
            case 0xD4 -> {
                this.reporter.tick(2);
                checker.refAsNonNull();
            }
            case 0xD5 -> checker.branchOnNull(label(checker, instruction, instruction.immediate(0)));
            case 0xD6 -> checker.branchOnNonNull(label(checker, instruction, instruction.immediate(0)));
            default -> throw new IllegalStateException("decoded one-byte instruction is not handled: " + name);
        }
        return false;
    }

    /**
     * Resolves and enters one structured control instruction.
     *
     * @param checker current checker
     * @param instruction decoded opening instruction
     * @param kind checker frame kind
     * @param description bounded frame description
     */
    private void enter(@NotNull final OperatorChecker checker,
            @NotNull final DecodedInstruction instruction,
            @NotNull final OperatorChecker.FrameKind kind,
            @NotNull final String description) {
        final FuncType block = blockType(instruction);
        this.reporter.tick(
                block.params().size() + block.results().size() + (kind == OperatorChecker.FrameKind.IF ? 1 : 0));
        checker.enter(instruction.name(), kind, block.params(), block.results(), description);
    }

    /**
     * Resolves one decoded block type to a function signature.
     *
     * @param instruction structured instruction
     * @return resolved signature
     */
    @NotNull
    private FuncType blockType(@NotNull final DecodedInstruction instruction) {
        return switch (instruction.blockType()) {
            case BlockType.Empty _ -> FuncType.empty();
            case final BlockType.Single single -> {
                checkType(instruction.name(), single.type());
                yield FuncType.of(List.of(), List.of(single.type()));
            }
            case final BlockType.Typed typed -> {
                final long index = typeIndex(typed.type());
                final FuncType function = this.types.functionType(index);
                if (index < 0 || index >= this.types.size()) {
                    throw failure(instruction.name(), "unknown type " + unsigned(index));
                }
                if (function == null) {
                    throw failure(instruction.name(), "type " + index + " is not a function type");
                }
                yield function;
            }
        };
    }

    /**
     * Checks one {@code try_table} catch vector before opening its frame.
     *
     * @param checker current checker
     * @param instruction decoded try-table
     * @throws IllegalStateException if decoded catch metadata contains an unknown kind
     */
    private void tryTable(@NotNull final OperatorChecker checker,
            @NotNull final DecodedInstruction instruction) {
        final int clauses = instruction.immediateCount() / 3;
        for (int index = 0; index < clauses; index++) {
            final int base = index * 3;
            final long kind = instruction.immediate(base);
            final long tag = instruction.immediate(base + 1);
            final int depth = label(checker, instruction, instruction.immediate(base + 2));
            final List<ValType> payload;
            final String clause;
            if (kind == 0 || kind == 1) {
                final FuncType tagType = tagType(instruction.name(), tag);
                payload = new ArrayList<>(tagType.params());
                clause = kind == 0 ? "catch" : "catch_ref";
                if (kind == 1) {
                    payload.add(new RefType(false, AbsHeapType.EXN));
                }
            } else if (kind == 2) {
                payload = List.of();
                clause = "catch_all";
            } else if (kind == 3) {
                payload = List.of(new RefType(false, AbsHeapType.EXN));
                clause = "catch_all_ref";
            } else {
                throw new IllegalStateException("decoded try_table has an unknown catch kind");
            }
            this.reporter.tick(payload.size() + 1L);
            checker.checkCatch(index, clause, depth, payload);
        }
        enter(checker, instruction, OperatorChecker.FrameKind.TRY_TABLE, "try_table");
    }

    /**
     * Checks and applies a branch table using each distinct target once.
     *
     * @param checker current checker
     * @param instruction decoded branch table
     */
    private void branchTable(@NotNull final OperatorChecker checker,
            @NotNull final DecodedInstruction instruction) {
        final int last = instruction.immediateCount() - 1;
        final int defaultDepth = label(checker, instruction, instruction.immediate(last));
        final int stamp = nextBranchTargetStamp();
        int distinct = 0;
        for (int index = 0; index < last; index++) {
            final int depth = label(checker, instruction, instruction.immediate(index));
            ensureBranchMarkCapacity(depth + 1);
            if (depth != defaultDepth && this.branchTargetMarks[depth] != stamp) {
                this.branchTargetMarks[depth] = stamp;
                ensureBranchDepthCapacity(distinct + 1);
                this.branchTargetDepths[distinct++] = depth;
            }
        }
        final int arity = checker.labelTypes(defaultDepth).size();
        this.reporter.tick((long) (distinct + 1) * (arity + 1));
        checker.branchTable(this.branchTargetDepths, distinct, defaultDepth);
    }

    /**
     * Returns a fresh non-zero branch-target stamp, clearing marks only after integer wraparound.
     *
     * @return stamp for one branch table
     */
    private int nextBranchTargetStamp() {
        this.branchTargetStamp++;
        if (this.branchTargetStamp == 0) {
            Arrays.fill(this.branchTargetMarks, 0);
            this.branchTargetStamp = 1;
        }
        return this.branchTargetStamp;
    }

    /**
     * Ensures that depth stamps address every current control-frame depth.
     *
     * @param required exclusive required depth capacity
     */
    private void ensureBranchMarkCapacity(final int required) {
        if (required > this.branchTargetMarks.length) {
            this.branchTargetMarks = Arrays.copyOf(this.branchTargetMarks, expandedCapacity(
                    this.branchTargetMarks.length, required));
        }
    }

    /**
     * Ensures that the reusable distinct-depth prefix has the requested capacity.
     *
     * @param required required distinct-depth capacity
     */
    private void ensureBranchDepthCapacity(final int required) {
        if (required > this.branchTargetDepths.length) {
            this.branchTargetDepths = Arrays.copyOf(this.branchTargetDepths, expandedCapacity(
                    this.branchTargetDepths.length, required));
        }
    }

    /**
     * Grows a reusable integer array geometrically without exceeding its requested capacity.
     *
     * @param current current array capacity
     * @param required minimum requested capacity
     * @return replacement capacity
     */
    private static int expandedCapacity(final int current, final int required) {
        final int doubled = current == 0
                ? 8
                : current > Integer.MAX_VALUE / 2 ? Integer.MAX_VALUE : current * 2;
        return Math.max(required, doubled);
    }

    /**
     * Resolves one raw label depth before passing it to the checker.
     *
     * @param checker current checker
     * @param instruction branch instruction
     * @param rawDepth raw unsigned depth
     * @return checked depth as an {@code int}
     */
    private static int label(@NotNull final OperatorChecker checker,
            @NotNull final DecodedInstruction instruction,
            final long rawDepth) {
        if (rawDepth < 0 || rawDepth >= checker.frameCount()) {
            throw failure(instruction.name(), "unknown label " + unsigned(rawDepth));
        }
        return (int) rawDepth;
    }

    /**
     * Resolves and applies a direct call or tail call.
     *
     * @param checker current checker
     * @param instruction decoded call
     * @param tail whether this is a tail call
     */
    private void call(@NotNull final OperatorChecker checker,
            @NotNull final DecodedInstruction instruction,
            final boolean tail) {
        final FuncType function = functionType(instruction.name(), instruction.immediate(0));
        this.reporter.tick(function.params().size() + function.results().size());
        if (tail) {
            checker.returnCall(instruction.name(), function.params(), function.results());
        } else {
            checker.apply(instruction.name(), function.params(), function.results());
        }
    }

    /**
     * Resolves and applies an indirect call or tail call.
     *
     * @param checker current checker
     * @param instruction decoded indirect call
     * @param tail whether this is a tail call
     */
    private void indirectCall(@NotNull final OperatorChecker checker,
            @NotNull final DecodedInstruction instruction,
            final boolean tail) {
        final long typeIndex = instruction.immediate(0);
        final long tableIndex = instruction.immediate(1);
        final TableType table = table(instruction.name(), tableIndex);
        if (!this.types.matches(table.element(), RefType.FUNCREF)) {
            throw failure(
                    instruction.name(),
                    "table " + tableIndex + " has element type " + table.element()
                            + ", which is not a function reference type");
        }
        final FuncType function = requireFunctionType(instruction.name(), typeIndex);
        final List<ValType> operands = append(function.params(), address(table.limits()));
        this.reporter.tick(operands.size() + function.results().size());
        if (tail) {
            checker.returnCall(instruction.name(), operands, function.results());
        } else {
            checker.apply(instruction.name(), operands, function.results());
        }
    }

    /**
     * Resolves and applies a typed reference call or tail call.
     *
     * @param checker current checker
     * @param instruction decoded reference call
     * @param tail whether this is a tail call
     */
    private void referenceCall(@NotNull final OperatorChecker checker,
            @NotNull final DecodedInstruction instruction,
            final boolean tail) {
        final long typeIndex = instruction.immediate(0);
        final FuncType function = requireFunctionType(instruction.name(), typeIndex);
        final List<ValType> operands = append(function.params(), this.types.reference(typeIndex, true));
        this.reporter.tick(operands.size() + function.results().size());
        if (tail) {
            checker.returnCall(instruction.name(), operands, function.results());
        } else {
            checker.apply(instruction.name(), operands, function.results());
        }
    }

    /**
     * Resolves a function index and its valid function type.
     *
     * @param instruction canonical instruction name
     * @param index raw unsigned function index
     * @return resolved function type
     */
    @NotNull
    private FuncType functionType(@NotNull final String instruction, final long index) {
        if (index < 0 || index >= this.context.functionCount()) {
            throw failure(instruction, "unknown function " + unsigned(index));
        }
        final long typeIndex = this.context.functionType(index);
        if (typeIndex < 0) {
            throw failure(instruction, "function " + index + " has no valid type");
        }
        final FuncType function = this.types.functionType(typeIndex);
        if (function == null) {
            throw failure(instruction, "function " + index + " has no valid type");
        }
        return function;
    }

    /**
     * Resolves a defined function type index.
     *
     * @param instruction canonical instruction name
     * @param index raw unsigned type index
     * @return resolved function type
     */
    @NotNull
    private FuncType requireFunctionType(@NotNull final String instruction, final long index) {
        if (index < 0 || index >= this.types.size()) {
            throw failure(instruction, "unknown type " + unsigned(index));
        }
        final FuncType function = this.types.functionType(index);
        if (function == null) {
            throw failure(instruction, "type " + index + " is not a function type");
        }
        return function;
    }

    /**
     * Resolves a tag and its result-free function type.
     *
     * @param instruction canonical instruction name
     * @param index raw unsigned tag index
     * @return resolved tag function type
     */
    @NotNull
    private FuncType tagType(@NotNull final String instruction, final long index) {
        if (index < 0 || index >= this.context.tagCount()) {
            throw failure(instruction, "unknown tag " + unsigned(index));
        }
        final long typeIndex = this.context.tagType(index);
        final FuncType function = this.types.functionType(typeIndex);
        if (typeIndex < 0 || function == null) {
            throw failure(instruction, "tag " + index + " has no valid type");
        }
        return function;
    }

    /**
     * Checks a tag throw and terminates the current path.
     *
     * @param checker current checker
     * @param instruction decoded throw
     */
    private void throwTag(@NotNull final OperatorChecker checker,
            @NotNull final DecodedInstruction instruction) {
        final FuncType tag = tagType(instruction.name(), instruction.immediate(0));
        terminate(checker, instruction.name(), tag.params());
    }

    /**
     * Applies one terminating instruction with bounded work accounting.
     *
     * @param checker current checker
     * @param instruction canonical instruction name
     * @param operands consumed operand types
     */
    private void terminate(@NotNull final OperatorChecker checker,
            @NotNull final String instruction,
            @NotNull final List<ValType> operands) {
        this.reporter.tick(operands.size());
        checker.terminate(instruction, operands);
    }

    /**
     * Checks typed-select arity and result type.
     *
     * @param checker current checker
     * @param instruction decoded typed select
     */
    private void typedSelect(@NotNull final OperatorChecker checker,
            @NotNull final DecodedInstruction instruction) {
        if (instruction.types().size() != 1) {
            throw failure(
                    instruction.name(),
                    "invalid result arity " + instruction.types().size() + "; exactly one type is required");
        }
        final ValType type = instruction.types().getFirst();
        checkType(instruction.name(), type);
        this.reporter.tick(4);
        checker.select(type);
    }

    /**
     * Checks one local access with a raw unsigned index.
     *
     * @param checker current checker
     * @param instruction decoded local instruction
     * @param operation zero get, one set, two tee
     */
    private void local(@NotNull final OperatorChecker checker,
            @NotNull final DecodedInstruction instruction,
            final int operation) {
        final long index = instruction.immediate(0);
        if (index < 0 || index >= checker.localCount()) {
            throw failure(instruction.name(), "unknown local " + unsigned(index));
        }
        this.reporter.tick(operation == 0 ? 1 : operation == 1 ? 1 : 2);
        if (operation == 0) {
            checker.localGet(index);
        } else if (operation == 1) {
            checker.localSet(index);
        } else {
            checker.localTee(index);
        }
    }

    /**
     * Checks one global access.
     *
     * @param checker current checker
     * @param instruction decoded global instruction
     * @param set whether the instruction writes the global
     */
    private void global(@NotNull final OperatorChecker checker,
            @NotNull final DecodedInstruction instruction,
            final boolean set) {
        final long index = instruction.immediate(0);
        final GlobalType global = this.context.global(index);
        if (global == null) {
            throw failure(instruction.name(), "unknown global " + unsigned(index));
        }
        if (set && global.mutability() == Mutability.CONST) {
            throw failure(instruction.name(), "global " + index + " is immutable");
        }
        if (set) {
            apply(checker, instruction.name(), List.of(global.type()), List.of());
        } else {
            apply(checker, instruction.name(), List.of(), List.of(global.type()));
        }
    }

    /**
     * Checks table get or set.
     *
     * @param checker current checker
     * @param instruction decoded table instruction
     * @param set whether the instruction writes the table
     */
    private void tableGetSet(@NotNull final OperatorChecker checker,
            @NotNull final DecodedInstruction instruction,
            final boolean set) {
        final TableType table = table(instruction.name(), instruction.immediate(0));
        final ValType address = address(table.limits());
        if (set) {
            apply(checker, instruction.name(), List.of(address, table.element()), List.of());
        } else {
            apply(checker, instruction.name(), List.of(address), List.of(table.element()));
        }
    }

    /**
     * Checks memory size or grow.
     *
     * @param checker current checker
     * @param instruction decoded memory instruction
     * @param grow whether the instruction grows the memory
     */
    private void memorySizeGrow(@NotNull final OperatorChecker checker,
            @NotNull final DecodedInstruction instruction,
            final boolean grow) {
        final MemoryType memory = memory(instruction.name(), instruction.immediate(0));
        final ValType address = address(memory.limits());
        if (grow) {
            apply(checker, instruction.name(), List.of(address), List.of(address));
        } else {
            apply(checker, instruction.name(), List.of(), List.of(address));
        }
    }

    /**
     * Checks one scalar memory load or store and its memory argument.
     *
     * @param checker current checker
     * @param instruction decoded memory instruction
     * @param operation scalar operation metadata
     */
    private void memory(@NotNull final OperatorChecker checker,
            @NotNull final DecodedInstruction instruction,
            @NotNull final MemoryOp operation) {
        final MemoryType memory = memarg(instruction, operation.naturalAlign());
        final ValType address = address(memory.limits());
        if (operation.isLoad()) {
            apply(checker, instruction.name(), List.of(address), List.of(operation.valueType()));
        } else {
            apply(checker, instruction.name(), List.of(address, operation.valueType()), List.of());
        }
    }

    /**
     * Checks a scalar or SIMD memory argument.
     *
     * @param instruction decoded memory operation
     * @param naturalAlign natural alignment exponent
     * @return referenced memory type
     */
    @NotNull
    private MemoryType memarg(@NotNull final DecodedInstruction instruction,
            final int naturalAlign) {
        final long align = instruction.immediate(0);
        final long memoryIndex = instruction.immediate(1);
        final long offset = instruction.immediate(2);
        final MemoryType memory = memory(instruction.name(), memoryIndex);
        if (align > naturalAlign) {
            throw failure(
                    instruction.name(),
                    "alignment 2^" + align + " exceeds the natural alignment 2^" + naturalAlign);
        }
        if (memory.limits().address() == AddressType.I32
                && Long.compareUnsigned(offset, 0xFFFF_FFFFL) > 0) {
            throw failure(
                    instruction.name(),
                    "offset " + Long.toUnsignedString(offset)
                            + " does not fit the 32-bit address space of memory " + memoryIndex);
        }
        return memory;
    }

    /**
     * Pushes one checked {@code ref.null} type.
     *
     * @param checker current checker
     * @param instruction decoded instruction
     */
    private void refNull(@NotNull final OperatorChecker checker,
            @NotNull final DecodedInstruction instruction) {
        final ValType type = instruction.types().getFirst();
        checkType(instruction.name(), type);
        apply(checker, instruction.name(), List.of(), List.of(type));
    }

    /**
     * Checks a function reference declaration and pushes its precise indexed type.
     *
     * @param checker current checker
     * @param instruction decoded instruction
     */
    private void refFunc(@NotNull final OperatorChecker checker,
            @NotNull final DecodedInstruction instruction) {
        final long function = instruction.immediate(0);
        final FuncType ignored = functionType(instruction.name(), function);
        if (!this.context.isFunctionDeclared(function)) {
            throw failure(
                    instruction.name(),
                    "function " + function
                            + " is not declared in an element segment, global, table or export");
        }
        final long typeIndex = this.context.functionType(function);
        apply(
                checker,
                instruction.name(),
                List.of(),
                List.of(this.types.reference(typeIndex, false)));
    }

    /**
     * Applies one bulk-memory or table instruction.
     *
     * @param checker current checker
     * @param instruction decoded prefixed instruction
     * @throws IllegalStateException if the decoder exposes an unhandled bulk instruction
     */
    private void bulk(@NotNull final OperatorChecker checker,
            @NotNull final DecodedInstruction instruction) {
        switch (instruction.code()) {
            case 8 -> memoryInit(checker, instruction);
            case 9 -> dataIndex(instruction.name(), instruction.immediate(0));
            case 10 -> memoryCopy(checker, instruction);
            case 11 -> memoryFill(checker, instruction);
            case 12 -> tableInit(checker, instruction);
            case 13 -> elementIndex(instruction.name(), instruction.immediate(0));
            case 14 -> tableCopy(checker, instruction);
            case 15 -> tableGrow(checker, instruction);
            case 16 -> tableSize(checker, instruction);
            case 17 -> tableFill(checker, instruction);
            default -> throw new IllegalStateException("decoded bulk instruction is not handled");
        }
    }

    /**
     * Checks memory initialization from a data segment.
     *
     * @param checker current checker
     * @param instruction decoded instruction
     */
    private void memoryInit(@NotNull final OperatorChecker checker,
            @NotNull final DecodedInstruction instruction) {
        dataIndex(instruction.name(), instruction.immediate(0));
        final MemoryType memory = memory(instruction.name(), instruction.immediate(1));
        apply(
                checker,
                instruction.name(),
                List.of(address(memory.limits()), NumType.I32, NumType.I32),
                List.of());
    }

    /**
     * Checks memory-to-memory copy.
     *
     * @param checker current checker
     * @param instruction decoded instruction
     */
    private void memoryCopy(@NotNull final OperatorChecker checker,
            @NotNull final DecodedInstruction instruction) {
        final MemoryType destination = memory(instruction.name(), instruction.immediate(0));
        final MemoryType source = memory(instruction.name(), instruction.immediate(1));
        apply(
                checker,
                instruction.name(),
                List.of(
                        address(destination.limits()),
                        address(source.limits()),
                        minimumAddress(destination.limits(), source.limits())),
                List.of());
    }

    /**
     * Checks memory fill.
     *
     * @param checker current checker
     * @param instruction decoded instruction
     */
    private void memoryFill(@NotNull final OperatorChecker checker,
            @NotNull final DecodedInstruction instruction) {
        final MemoryType memory = memory(instruction.name(), instruction.immediate(0));
        final ValType address = address(memory.limits());
        apply(checker, instruction.name(), List.of(address, NumType.I32, address), List.of());
    }

    /**
     * Checks table initialization from an element segment.
     *
     * @param checker current checker
     * @param instruction decoded instruction
     */
    private void tableInit(@NotNull final OperatorChecker checker,
            @NotNull final DecodedInstruction instruction) {
        final long elementIndex = instruction.immediate(0);
        final RefType element = element(instruction.name(), elementIndex);
        final long tableIndex = instruction.immediate(1);
        final TableType table = table(instruction.name(), tableIndex);
        if (!this.types.matches(element, table.element())) {
            throw failure(
                    instruction.name(),
                    "element type " + element + " of element segment " + elementIndex
                            + " does not match the element type " + table.element()
                            + " of table " + tableIndex);
        }
        apply(
                checker,
                instruction.name(),
                List.of(address(table.limits()), NumType.I32, NumType.I32),
                List.of());
    }

    /**
     * Checks table-to-table copy.
     *
     * @param checker current checker
     * @param instruction decoded instruction
     */
    private void tableCopy(@NotNull final OperatorChecker checker,
            @NotNull final DecodedInstruction instruction) {
        final long destinationIndex = instruction.immediate(0);
        final long sourceIndex = instruction.immediate(1);
        final TableType destination = table(instruction.name(), destinationIndex);
        final TableType source = table(instruction.name(), sourceIndex);
        if (!this.types.matches(source.element(), destination.element())) {
            throw failure(
                    instruction.name(),
                    "element type " + source.element() + " of table " + sourceIndex
                            + " does not match the element type " + destination.element()
                            + " of table " + destinationIndex);
        }
        apply(
                checker,
                instruction.name(),
                List.of(
                        address(destination.limits()),
                        address(source.limits()),
                        minimumAddress(destination.limits(), source.limits())),
                List.of());
    }

    /**
     * Checks table growth.
     *
     * @param checker current checker
     * @param instruction decoded instruction
     */
    private void tableGrow(@NotNull final OperatorChecker checker,
            @NotNull final DecodedInstruction instruction) {
        final TableType table = table(instruction.name(), instruction.immediate(0));
        final ValType address = address(table.limits());
        apply(checker, instruction.name(), List.of(table.element(), address), List.of(address));
    }

    /**
     * Checks table-size query.
     *
     * @param checker current checker
     * @param instruction decoded instruction
     */
    private void tableSize(@NotNull final OperatorChecker checker,
            @NotNull final DecodedInstruction instruction) {
        final TableType table = table(instruction.name(), instruction.immediate(0));
        apply(checker, instruction.name(), List.of(), List.of(address(table.limits())));
    }

    /**
     * Checks table fill.
     *
     * @param checker current checker
     * @param instruction decoded instruction
     */
    private void tableFill(@NotNull final OperatorChecker checker,
            @NotNull final DecodedInstruction instruction) {
        final TableType table = table(instruction.name(), instruction.immediate(0));
        final ValType address = address(table.limits());
        apply(checker, instruction.name(), List.of(address, table.element(), address), List.of());
    }

    /**
     * Applies one SIMD instruction and checks lane or memory immediates.
     *
     * @param checker current checker
     * @param instruction decoded SIMD instruction
     */
    private void simd(@NotNull final OperatorChecker checker,
            @NotNull final DecodedInstruction instruction) {
        if (instruction.code() == 12) {
            apply(checker, instruction.name(), List.of(), List.of(VecType.V128));
            return;
        }
        final SimdOp operation = Objects.requireNonNull(instruction.simdOp(), "decoded SIMD operation");
        switch (operation.immediate()) {
            case NONE -> apply(
                    checker,
                    instruction.name(),
                    operation.signature().params(),
                    operation.signature().results());
            case LANE -> {
                checkLane(instruction, instruction.immediate(0), operation.laneCount());
                apply(checker, instruction.name(), operation.signature().params(), operation.signature().results());
            }
            case SHUFFLE -> {
                for (int index = 0; index < 16; index++) {
                    checkLane(instruction, instruction.immediate(index), 32);
                }
                apply(
                        checker,
                        instruction.name(),
                        List.of(VecType.V128, VecType.V128),
                        List.of(VecType.V128));
            }
            case MEMORY -> simdMemory(checker, instruction, operation, false);
            case MEMORY_LANE -> simdMemory(checker, instruction, operation, true);
        }
    }

    /**
     * Checks a SIMD memory operation and optional lane.
     *
     * @param checker current checker
     * @param instruction decoded instruction
     * @param operation SIMD metadata
     * @param lane whether the fourth immediate is a lane
     */
    private void simdMemory(@NotNull final OperatorChecker checker,
            @NotNull final DecodedInstruction instruction,
            @NotNull final SimdOp operation,
            final boolean lane) {
        final MemoryType memory = memarg(instruction, operation.naturalAlign());
        if (lane) {
            checkLane(instruction, instruction.immediate(3), operation.laneCount());
        }
        final List<ValType> operands = new ArrayList<>(operation.signature().params().size() + 1);
        operands.add(address(memory.limits()));
        operands.addAll(operation.signature().params());
        apply(checker, instruction.name(), operands, operation.signature().results());
    }

    /**
     * Checks one lane immediate.
     *
     * @param instruction decoded lane instruction
     * @param lane raw lane value
     * @param count available lane count
     */
    private static void checkLane(@NotNull final DecodedInstruction instruction,
            final long lane,
            final int count) {
        if (lane < 0 || lane >= count) {
            throw failure(
                    instruction.name(),
                    "lane " + unsigned(lane) + " is out of range (" + count + " lanes)");
        }
    }

    /**
     * Applies one GC-prefixed instruction.
     *
     * @param checker current checker
     * @param instruction decoded instruction
     * @throws IllegalStateException if the decoder exposes an unhandled GC instruction
     */
    private void gc(@NotNull final OperatorChecker checker,
            @NotNull final DecodedInstruction instruction) {
        switch (instruction.code()) {
            case 0 -> structNew(checker, instruction, false);
            case 1 -> structNew(checker, instruction, true);
            case 2, 3, 4 -> structGet(checker, instruction);
            case 5 -> structSet(checker, instruction);
            case 6 -> arrayNew(checker, instruction, false);
            case 7 -> arrayNew(checker, instruction, true);
            case 8 -> arrayNewFixed(checker, instruction);
            case 9 -> arrayNewData(checker, instruction, false);
            case 10 -> arrayNewElement(checker, instruction, false);
            case 11, 12, 13 -> arrayGet(checker, instruction);
            case 14 -> arraySet(checker, instruction);
            case 15 -> apply(checker, instruction.name(), List.of(RefType.ARRAYREF), List.of(NumType.I32));
            case 16 -> arrayFill(checker, instruction);
            case 17 -> arrayCopy(checker, instruction);
            case 18 -> arrayNewData(checker, instruction, true);
            case 19 -> arrayNewElement(checker, instruction, true);
            case 20, 21 -> refTest(checker, instruction);
            case 22, 23 -> refCast(checker, instruction);
            case 24, 25 -> branchOnCast(checker, instruction);
            case 26 -> {
                this.reporter.tick(2);
                checker.convertReference(instruction.name(), AbsHeapType.EXTERN, AbsHeapType.ANY);
            }
            case 27 -> {
                this.reporter.tick(2);
                checker.convertReference(instruction.name(), AbsHeapType.ANY, AbsHeapType.EXTERN);
            }
            case 28 -> apply(
                    checker,
                    instruction.name(),
                    List.of(NumType.I32),
                    List.of(new RefType(false, AbsHeapType.I31)));
            case 29, 30 -> apply(checker, instruction.name(), List.of(RefType.I31REF), List.of(NumType.I32));
            default -> throw new IllegalStateException("decoded GC instruction is not handled");
        }
    }

    /**
     * Checks structure construction.
     *
     * @param checker current checker
     * @param instruction decoded instruction
     * @param defaults whether fields use default values
     */
    private void structNew(@NotNull final OperatorChecker checker,
            @NotNull final DecodedInstruction instruction,
            final boolean defaults) {
        final long index = instruction.immediate(0);
        final StructType structure = structure(instruction.name(), index);
        final List<ValType> operands = new ArrayList<>(structure.fields().size());
        for (int field = 0; field < structure.fields().size(); field++) {
            final StorageType storage = structure.fields().get(field).storage();
            if (defaults && !TypeContext.isDefaultable(storage)) {
                throw failure(
                        instruction.name(),
                        "field " + field + " of type " + index + " is not defaultable");
            }
            if (!defaults) {
                operands.add(TypeContext.unpack(storage));
            }
        }
        apply(
                checker,
                instruction.name(),
                operands,
                List.of(this.types.reference(index, false)));
    }

    /**
     * Checks structure field access.
     *
     * @param checker current checker
     * @param instruction decoded get instruction
     */
    private void structGet(@NotNull final OperatorChecker checker,
            @NotNull final DecodedInstruction instruction) {
        final long typeIndex = instruction.immediate(0);
        final StructType structure = structure(instruction.name(), typeIndex);
        final FieldType field = field(instruction, typeIndex, structure);
        checkPackedAccess(instruction, field.storage(), typeIndex, instruction.immediate(1));
        apply(
                checker,
                instruction.name(),
                List.of(this.types.reference(typeIndex, true)),
                List.of(TypeContext.unpack(field.storage())));
    }

    /**
     * Checks structure field mutation.
     *
     * @param checker current checker
     * @param instruction decoded set instruction
     */
    private void structSet(@NotNull final OperatorChecker checker,
            @NotNull final DecodedInstruction instruction) {
        final long typeIndex = instruction.immediate(0);
        final StructType structure = structure(instruction.name(), typeIndex);
        final FieldType field = field(instruction, typeIndex, structure);
        if (field.mutability() == Mutability.CONST) {
            throw failure(
                    instruction.name(),
                    "field " + instruction.immediate(1) + " of type " + typeIndex + " is immutable");
        }
        apply(
                checker,
                instruction.name(),
                List.of(this.types.reference(typeIndex, true), TypeContext.unpack(field.storage())),
                List.of());
    }

    /**
     * Resolves one structure field.
     *
     * @param instruction decoded field instruction
     * @param typeIndex structure type index
     * @param structure resolved structure type
     * @return resolved field
     */
    @NotNull
    private static FieldType field(@NotNull final DecodedInstruction instruction,
            final long typeIndex,
            @NotNull final StructType structure) {
        final long field = instruction.immediate(1);
        if (field < 0 || field >= structure.fields().size()) {
            throw failure(
                    instruction.name(),
                    "unknown field " + unsigned(field) + " of type " + typeIndex);
        }
        return structure.fields().get((int) field);
    }

    /**
     * Checks the packedness required by a structure or array get variant.
     *
     * @param instruction decoded get instruction
     * @param storage selected storage
     * @param typeIndex aggregate type index
     * @param field field index, or {@code -1} for an array element
     */
    private static void checkPackedAccess(@NotNull final DecodedInstruction instruction,
            @NotNull final StorageType storage,
            final long typeIndex,
            final long field) {
        final boolean plain = instruction.code() == 2 || instruction.code() == 11;
        final boolean packed = storage instanceof StorageType.Packed;
        final String subject = field >= 0
                ? "field " + field + " of type " + typeIndex
                : "the element of type " + typeIndex;
        if (plain && packed) {
            throw failure(
                    instruction.name(),
                    subject + " is packed; use "
                            + (field >= 0 ? "struct.get_s or struct.get_u" : "array.get_s or array.get_u"));
        }
        if (!plain && !packed) {
            throw failure(instruction.name(), subject + " is not packed");
        }
    }

    /**
     * Checks ordinary or default array construction.
     *
     * @param checker current checker
     * @param instruction decoded instruction
     * @param defaults whether the element uses its default value
     */
    private void arrayNew(@NotNull final OperatorChecker checker,
            @NotNull final DecodedInstruction instruction,
            final boolean defaults) {
        final long index = instruction.immediate(0);
        final ArrayType array = array(instruction.name(), index);
        final StorageType storage = array.element().storage();
        if (defaults && !TypeContext.isDefaultable(storage)) {
            throw failure(instruction.name(), "the element of type " + index + " is not defaultable");
        }
        final List<ValType> operands = defaults
                ? List.of(NumType.I32)
                : List.of(TypeContext.unpack(storage), NumType.I32);
        apply(checker, instruction.name(), operands, List.of(this.types.reference(index, false)));
    }

    /**
     * Checks fixed-length array construction without allocating by its immediate count.
     *
     * @param checker current checker
     * @param instruction decoded instruction
     */
    private void arrayNewFixed(@NotNull final OperatorChecker checker,
            @NotNull final DecodedInstruction instruction) {
        final long typeIndex = instruction.immediate(0);
        final long count = instruction.immediate(1);
        final ArrayType array = array(instruction.name(), typeIndex);
        this.limitChecks.check(
                LimitChecks.Kind.ARRAY_NEW_FIXED_OPERANDS,
                count,
                this.limits.maxArrayNewFixed(),
                instruction.offset());
        this.reporter.tick(Math.min(count, checker.availableValueCount()) + 1L);
        checker.applyRepeated(
                instruction.name(),
                TypeContext.unpack(array.element().storage()),
                (int) Math.min(count, Integer.MAX_VALUE),
                this.types.reference(typeIndex, false));
    }

    /**
     * Checks an array operation backed by a data segment.
     *
     * @param checker current checker
     * @param instruction decoded instruction
     * @param initialize whether an existing array is initialized
     */
    private void arrayNewData(@NotNull final OperatorChecker checker,
            @NotNull final DecodedInstruction instruction,
            final boolean initialize) {
        final long typeIndex = instruction.immediate(0);
        final long data = instruction.immediate(1);
        final ArrayType array = array(instruction.name(), typeIndex);
        dataIndex(instruction.name(), data);
        requireMutableIfInitialize(instruction, typeIndex, array, initialize);
        final ValType unpacked = TypeContext.unpack(array.element().storage());
        if (!(unpacked instanceof NumType) && !(unpacked instanceof VecType)) {
            throw failure(
                    instruction.name(),
                    "the element type of type " + typeIndex + " is not numeric or vector");
        }
        if (initialize) {
            apply(
                    checker,
                    instruction.name(),
                    List.of(this.types.reference(typeIndex, true), NumType.I32, NumType.I32, NumType.I32),
                    List.of());
        } else {
            apply(
                    checker,
                    instruction.name(),
                    List.of(NumType.I32, NumType.I32),
                    List.of(this.types.reference(typeIndex, false)));
        }
    }

    /**
     * Checks an array operation backed by an element segment.
     *
     * @param checker current checker
     * @param instruction decoded instruction
     * @param initialize whether an existing array is initialized
     */
    private void arrayNewElement(@NotNull final OperatorChecker checker,
            @NotNull final DecodedInstruction instruction,
            final boolean initialize) {
        final long typeIndex = instruction.immediate(0);
        final long elementIndex = instruction.immediate(1);
        final ArrayType array = array(instruction.name(), typeIndex);
        requireMutableIfInitialize(instruction, typeIndex, array, initialize);
        final RefType element = element(instruction.name(), elementIndex);
        if (!(array.element().storage() instanceof final StorageType.Value value)
                || !(value.type() instanceof final RefType arrayReference)
                || !this.types.matches(element, arrayReference)) {
            throw failure(
                    instruction.name(),
                    "element type " + element + " of element segment " + elementIndex
                            + " does not match the element type of type " + typeIndex);
        }
        if (initialize) {
            apply(
                    checker,
                    instruction.name(),
                    List.of(this.types.reference(typeIndex, true), NumType.I32, NumType.I32, NumType.I32),
                    List.of());
        } else {
            apply(
                    checker,
                    instruction.name(),
                    List.of(NumType.I32, NumType.I32),
                    List.of(this.types.reference(typeIndex, false)));
        }
    }

    /**
     * Requires a mutable array element for an initialization operation.
     *
     * @param instruction decoded instruction
     * @param typeIndex array type index
     * @param array resolved array type
     * @param initialize whether mutability is required
     */
    private static void requireMutableIfInitialize(@NotNull final DecodedInstruction instruction,
            final long typeIndex,
            @NotNull final ArrayType array,
            final boolean initialize) {
        if (initialize && array.element().mutability() == Mutability.CONST) {
            throw failure(instruction.name(), "the element of type " + typeIndex + " is immutable");
        }
    }

    /**
     * Checks an array read variant.
     *
     * @param checker current checker
     * @param instruction decoded instruction
     */
    private void arrayGet(@NotNull final OperatorChecker checker,
            @NotNull final DecodedInstruction instruction) {
        final long typeIndex = instruction.immediate(0);
        final ArrayType array = array(instruction.name(), typeIndex);
        checkPackedAccess(instruction, array.element().storage(), typeIndex, -1);
        apply(
                checker,
                instruction.name(),
                List.of(this.types.reference(typeIndex, true), NumType.I32),
                List.of(TypeContext.unpack(array.element().storage())));
    }

    /**
     * Checks an array element write.
     *
     * @param checker current checker
     * @param instruction decoded instruction
     */
    private void arraySet(@NotNull final OperatorChecker checker,
            @NotNull final DecodedInstruction instruction) {
        final long typeIndex = instruction.immediate(0);
        final ArrayType array = mutableArray(instruction.name(), typeIndex);
        apply(
                checker,
                instruction.name(),
                List.of(
                        this.types.reference(typeIndex, true),
                        NumType.I32,
                        TypeContext.unpack(array.element().storage())),
                List.of());
    }

    /**
     * Checks an array fill.
     *
     * @param checker current checker
     * @param instruction decoded instruction
     */
    private void arrayFill(@NotNull final OperatorChecker checker,
            @NotNull final DecodedInstruction instruction) {
        final long typeIndex = instruction.immediate(0);
        final ArrayType array = mutableArray(instruction.name(), typeIndex);
        apply(
                checker,
                instruction.name(),
                List.of(
                        this.types.reference(typeIndex, true),
                        NumType.I32,
                        TypeContext.unpack(array.element().storage()),
                        NumType.I32),
                List.of());
    }

    /**
     * Checks array-to-array copy.
     *
     * @param checker current checker
     * @param instruction decoded instruction
     */
    private void arrayCopy(@NotNull final OperatorChecker checker,
            @NotNull final DecodedInstruction instruction) {
        final long destinationIndex = instruction.immediate(0);
        final long sourceIndex = instruction.immediate(1);
        final ArrayType destination = mutableArray(instruction.name(), destinationIndex);
        final ArrayType source = array(instruction.name(), sourceIndex);
        if (!matchesStorage(source.element().storage(), destination.element().storage())) {
            throw failure(
                    instruction.name(),
                    "element type of type " + sourceIndex
                            + " does not match the element type of type " + destinationIndex);
        }
        apply(
                checker,
                instruction.name(),
                List.of(
                        this.types.reference(destinationIndex, true),
                        NumType.I32,
                        this.types.reference(sourceIndex, true),
                        NumType.I32,
                        NumType.I32),
                List.of());
    }

    /**
     * Tests storage compatibility for array copy.
     *
     * @param source source storage
     * @param destination destination storage
     * @return whether source values may be stored in the destination
     */
    private boolean matchesStorage(@NotNull final StorageType source,
            @NotNull final StorageType destination) {
        if (source instanceof final StorageType.Packed sourcePacked
                && destination instanceof final StorageType.Packed destinationPacked) {
            return sourcePacked.type() == destinationPacked.type();
        }
        return source instanceof final StorageType.Value sourceValue
                && destination instanceof final StorageType.Value destinationValue
                && this.types.matches(sourceValue.type(), destinationValue.type());
    }

    /**
     * Checks {@code ref.test}.
     *
     * @param checker current checker
     * @param instruction decoded instruction
     */
    private void refTest(@NotNull final OperatorChecker checker,
            @NotNull final DecodedInstruction instruction) {
        final RefType target = referenceType(instruction);
        apply(
                checker,
                instruction.name(),
                List.of(new RefType(true, this.types.topOf(target.heapType()))),
                List.of(NumType.I32));
    }

    /**
     * Checks {@code ref.cast}.
     *
     * @param checker current checker
     * @param instruction decoded instruction
     */
    private void refCast(@NotNull final OperatorChecker checker,
            @NotNull final DecodedInstruction instruction) {
        final RefType target = referenceType(instruction);
        apply(
                checker,
                instruction.name(),
                List.of(new RefType(true, this.types.topOf(target.heapType()))),
                List.of(target));
    }

    /**
     * Checks one cast branch and its two encoded reference types.
     *
     * @param checker current checker
     * @param instruction decoded instruction
     * @throws IllegalStateException if decoded cast metadata is inconsistent
     */
    private void branchOnCast(@NotNull final OperatorChecker checker,
            @NotNull final DecodedInstruction instruction) {
        final int depth = label(checker, instruction, instruction.immediate(1));
        if (instruction.types().size() != 2
                || !(instruction.types().get(0) instanceof final RefType source)
                || !(instruction.types().get(1) instanceof final RefType target)) {
            throw new IllegalStateException("decoded cast branch has invalid type metadata");
        }
        checkType(instruction.name(), source);
        checkType(instruction.name(), target);
        this.reporter.tick(checker.labelTypes(depth).size() + 2L);
        checker.branchOnCast(instruction.name(), depth, source, target, instruction.code() == 25);
    }

    /**
     * Resolves the single reference type attached to a reference instruction.
     *
     * @param instruction decoded instruction
     * @return checked reference type
     * @throws IllegalStateException if decoded reference metadata is inconsistent
     */
    @NotNull
    private RefType referenceType(@NotNull final DecodedInstruction instruction) {
        if (instruction.types().size() != 1
                || !(instruction.types().getFirst() instanceof final RefType reference)) {
            throw new IllegalStateException("decoded reference instruction has invalid type metadata");
        }
        checkType(instruction.name(), reference);
        return reference;
    }

    /**
     * Resolves a structure type index.
     *
     * @param instruction canonical instruction name
     * @param index raw unsigned type index
     * @return resolved structure type
     */
    @NotNull
    private StructType structure(@NotNull final String instruction, final long index) {
        if (index < 0 || index >= this.types.size()) {
            throw failure(instruction, "unknown type " + unsigned(index));
        }
        final StructType structure = this.types.structType(index);
        if (structure == null) {
            throw failure(instruction, "type " + index + " is not a struct type");
        }
        return structure;
    }

    /**
     * Resolves an array type index.
     *
     * @param instruction canonical instruction name
     * @param index raw unsigned type index
     * @return resolved array type
     */
    @NotNull
    private ArrayType array(@NotNull final String instruction, final long index) {
        if (index < 0 || index >= this.types.size()) {
            throw failure(instruction, "unknown type " + unsigned(index));
        }
        final ArrayType array = this.types.arrayType(index);
        if (array == null) {
            throw failure(instruction, "type " + index + " is not an array type");
        }
        return array;
    }

    /**
     * Resolves an array and requires a mutable element.
     *
     * @param instruction canonical instruction name
     * @param index raw unsigned type index
     * @return resolved mutable array type
     */
    @NotNull
    private ArrayType mutableArray(@NotNull final String instruction, final long index) {
        final ArrayType array = array(instruction, index);
        if (array.element().mutability() == Mutability.CONST) {
            throw failure(instruction, "the element of type " + index + " is immutable");
        }
        return array;
    }

    /**
     * Resolves a table index.
     *
     * @param instruction canonical instruction name
     * @param index raw unsigned table index
     * @return resolved table type
     */
    @NotNull
    private TableType table(@NotNull final String instruction, final long index) {
        final TableType table = this.context.table(index);
        if (table == null) {
            throw failure(instruction, "unknown table " + unsigned(index));
        }
        return table;
    }

    /**
     * Resolves a memory index.
     *
     * @param instruction canonical instruction name
     * @param index raw unsigned memory index
     * @return resolved memory type
     */
    @NotNull
    private MemoryType memory(@NotNull final String instruction, final long index) {
        final MemoryType memory = this.context.memory(index);
        if (memory == null) {
            throw failure(instruction, "unknown memory " + unsigned(index));
        }
        return memory;
    }

    /**
     * Resolves an element-segment index.
     *
     * @param instruction canonical instruction name
     * @param index raw unsigned element index
     * @return resolved segment type
     */
    @NotNull
    private RefType element(@NotNull final String instruction, final long index) {
        final RefType element = this.context.elementType(index);
        if (element == null) {
            throw failure(instruction, "unknown element segment " + unsigned(index));
        }
        return element;
    }

    /**
     * Checks a data-segment index.
     *
     * @param instruction canonical instruction name
     * @param index raw unsigned data index
     */
    private void dataIndex(@NotNull final String instruction, final long index) {
        if (index < 0 || index >= this.context.dataCount()) {
            throw failure(instruction, "unknown data segment " + unsigned(index));
        }
    }

    /**
     * Checks an element-segment index.
     *
     * @param instruction canonical instruction name
     * @param index raw unsigned element index
     */
    private void elementIndex(@NotNull final String instruction, final long index) {
        element(instruction, index);
    }

    /**
     * Checks one value type for an undefined indexed heap reference.
     *
     * @param instruction canonical instruction name
     * @param type candidate type
     */
    private void checkType(@NotNull final String instruction, @NotNull final ValType type) {
        final long unknown = this.types.checkValType(type, this.types.size());
        if (unknown >= 0) {
            throw failure(instruction, "unknown type " + unsigned(unknown));
        }
    }

    /**
     * Applies a signature and charges every checked operand and result type.
     *
     * @param checker current checker
     * @param instruction canonical instruction name
     * @param params operand types
     * @param results result types
     */
    private void apply(@NotNull final OperatorChecker checker,
            @NotNull final String instruction,
            @NotNull final List<ValType> params,
            @NotNull final List<ValType> results) {
        this.reporter.tick((long) params.size() + results.size());
        checker.apply(instruction, params, results);
    }

    /**
     * Returns the address value type of table or memory limits.
     *
     * @param limits decoded limits
     * @return {@code i32} or {@code i64}
     */
    @NotNull
    private static ValType address(@NotNull final Limits limits) {
        return limits.address() == AddressType.I32 ? NumType.I32 : NumType.I64;
    }

    /**
     * Returns the common copy-length address type.
     *
     * @param first first limits
     * @param second second limits
     * @return {@code i64} only when both address spaces are 64-bit
     */
    @NotNull
    private static ValType minimumAddress(@NotNull final Limits first,
            @NotNull final Limits second) {
        return first.address() == AddressType.I64 && second.address() == AddressType.I64
                ? NumType.I64
                : NumType.I32;
    }

    /**
     * Returns a fresh list with one value appended.
     *
     * @param values initial values
     * @param last final value
     * @return immutable concatenation
     */
    @NotNull
    private static List<ValType> append(@NotNull final List<ValType> values,
            @NotNull final ValType last) {
        final List<ValType> result = new ArrayList<>(values.size() + 1);
        result.addAll(values);
        result.add(last);
        return List.copyOf(result);
    }

    /**
     * Maps a decoder-owned handle to its raw unsigned type index.
     *
     * @param handle decoded type handle
     * @return raw index or {@code -1}
     */
    private long typeIndex(@NotNull final de.splatgames.aether.nodes.wasm.handle.TypeHandle handle) {
        return this.types.typeIndex(handle);
    }

    /**
     * Reports whether an instruction belongs to the constant-expression instruction set.
     *
     * @param instruction decoded instruction
     * @return whether the instruction is constant
     */
    private static boolean constantInstruction(@NotNull final DecodedInstruction instruction) {
        if (instruction.prefix() == 0) {
            return instruction.code() == 0x0B
                    || instruction.code() >= 0x41 && instruction.code() <= 0x44
                    || instruction.code() == 0x23
                    || instruction.code() == 0xD0
                    || instruction.code() == 0xD2
                    || extendedConstant(instruction);
        }
        if (instruction.prefix() == 0xFD) {
            return instruction.code() == 12;
        }
        return instruction.prefix() == 0xFB
                && (instruction.code() == 0
                || instruction.code() == 1
                || instruction.code() == 6
                || instruction.code() == 7
                || instruction.code() == 8
                || instruction.code() == 26
                || instruction.code() == 27
                || instruction.code() == 28);
    }

    /**
     * Reports whether an instruction is one of the extended integer constant operators.
     *
     * @param instruction decoded instruction
     * @return whether EXTENDED_CONST is required
     */
    private static boolean extendedConstant(@NotNull final DecodedInstruction instruction) {
        final String name = instruction.name();
        return name.equals("i32.add")
                || name.equals("i32.sub")
                || name.equals("i32.mul")
                || name.equals("i64.add")
                || name.equals("i64.sub")
                || name.equals("i64.mul");
    }

    /**
     * Creates a bounded expression-local validation failure.
     *
     * @param instruction canonical instruction name
     * @param detail stable detail without instruction prefix
     * @return stackless failure to throw
     */
    @NotNull
    private static ValidationFailure failure(@NotNull final String instruction,
            @NotNull final String detail) {
        return new ValidationFailure(instruction + ": " + detail);
    }

    /**
     * Renders a raw unsigned index without locale-sensitive formatting.
     *
     * @param value raw unsigned value
     * @return decimal text
     */
    @NotNull
    private static String unsigned(final long value) {
        return value < 0 ? Long.toUnsignedString(value) : Long.toString(value);
    }
}
