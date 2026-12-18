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

package de.splatgames.aether.nodes.wasm.internal;

import de.splatgames.aether.nodes.wasm.type.AbsHeapType;
import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.RefType;
import de.splatgames.aether.nodes.wasm.type.ValType;
import de.splatgames.aether.nodes.wasm.type.VecType;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Applies the WebAssembly operand and control-stack validation algorithm to resolved value types.
 *
 * <p>The checker has no knowledge of symbolic handles, binary encodings, labels or feature profiles. Every operation
 * validates against a non-mutating view before changing values, frames or local initialization, so a failure leaves the
 * checker unchanged. {@link ValType.Bottom} represents a polymorphic value available at the height of an unreachable
 * frame and normally matches every expected type without invoking the supplied subtype relation. A reference whose heap
 * type is unknown because it was popped from a polymorphic stack is also reported as {@code Bottom}. It matches only
 * reference types.
 *
 * <p>Tail calls and throws terminate the current path. Typed reference operations preserve the distinction between an
 * unconstrained bottom value and the non-null reference bottom. Repeated operands are checked without allocation in
 * proportion to their immediate count, hierarchy conversions preserve nullability, and cast branches validate both
 * branch and fall-through refinements. Catch clauses are checked by {@link #checkCatch(int,
 * String, int, List)} before {@link #enter(String, FrameKind, List, List, String)} opens a {@link FrameKind#TRY_TABLE}
 * frame because their labels resolve outside the new frame.
 *
 * <h2>Thread safety</h2>
 * Instances are mutable, confined to one function body's encoding or validation thread and not thread-safe.
 *
 * <h2>Performance</h2>
 * Operations cost the number of values they consume or produce. Branch tables cost the number of targets multiplied by
 * the carried-value arity. Local lookup costs {@code O(log R)} for {@code R} declaration runs, while local storage is
 * proportional to those runs and to non-defaultable locals actually initialized rather than to the total local count.
 * Stack and label inspection return defensive copies.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class OperatorChecker {

    /**
     * Tests assignability between two resolved, non-bottom value types.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    public interface Subtyping {

        /**
         * Tests whether an actual type can be used where an expected type is required.
         *
         * @param sub the actual non-bottom type
         * @param sup the expected type
         * @return {@code true} when {@code sub} matches {@code sup}
         */
        boolean matches(@NotNull final ValType sub, @NotNull final ValType sup);
    }

    /**
     * Creates the exception used for a failed validation operation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    public interface Failures {

        /**
         * Creates one failure without changing the checker.
         *
         * @param detail stable failure detail
         * @param instruction canonical instruction name
         * @param expected expected operand sequence in stack order
         * @param actual current innermost-frame values in bottom-first order
         * @return the exception to throw
         */
        @NotNull
        RuntimeException failure(@NotNull final String detail,
                @NotNull final String instruction,
                @NotNull final List<ValType> expected,
                @NotNull final List<ValType> actual);
    }

    /**
     * Identifies the validation role of a control frame.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum FrameKind {
        /**
         * The outer function frame.
         */
        FUNCTION,
        /**
         * A forward-target block frame.
         */
        BLOCK,
        /**
         * A backward-target loop frame.
         */
        LOOP,
        /**
         * A conditional frame whose then branch is active.
         */
        IF,
        /**
         * A conditional frame whose else branch is active.
         */
        ELSE,
        /**
         * A {@code try_table} frame whose label carries its results.
         */
        TRY_TABLE
    }

    /**
     * Resolved subtype relation supplied by the module type system.
     */
    @NotNull
    private final Subtyping subtyping;

    /**
     * Exception factory supplied by the caller.
     */
    @NotNull
    private final Failures failures;

    /**
     * Initial capacity of the parallel local-declaration run arrays.
     */
    private static final int INITIAL_LOCAL_RUN_CAPACITY = 8;

    /**
     * Local type for each run of consecutive equal declarations.
     */
    private ValType @NotNull [] localRunTypes = new ValType[INITIAL_LOCAL_RUN_CAPACITY];

    /**
     * Exclusive cumulative local index at the end of each declaration run.
     */
    private long @NotNull [] localRunEnds = new long[INITIAL_LOCAL_RUN_CAPACITY];

    /**
     * Number of occupied declaration runs.
     */
    private int localRunCount;

    /**
     * Combined number of parameters and declared locals.
     */
    private long localCount;

    /**
     * Number of leading locals that are initialized parameters.
     */
    private final long paramCount;

    /**
     * Non-defaultable, non-parameter locals initialized on the current control path.
     */
    @NotNull
    private final Set<Long> initializedLocals = new HashSet<>();

    /**
     * Indices first initialized since their enclosing frame opened.
     */
    @NotNull
    private final List<Long> initializationLog = new ArrayList<>();

    /**
     * Global operand storage partitioned by control-frame heights.
     */
    @NotNull
    private final ArrayList<ValType> values = new ArrayList<>();

    /**
     * Reserved operand capacity maintained by geometric growth.
     */
    private int valueCapacity;

    /**
     * Positions whose {@code Bottom} value denotes the non-null reference bottom.
     */
    @NotNull
    private final BitSet referenceBottoms = new BitSet();

    /**
     * Open control frames from the function outwards to the innermost frame.
     */
    @NotNull
    private final List<ControlFrame> frames = new ArrayList<>();

    /**
     * Whether the function frame has been successfully finished.
     */
    private boolean finished;

    /**
     * Creates a checker with one function frame and initialized parameter locals.
     *
     * @param subtyping resolved value-type assignability
     * @param failures exception factory
     * @param params function parameter types
     * @param results function result types
     * @param bodyDescription bounded description of the function body
     * @throws NullPointerException if an argument or list element is {@code null}
     */
    public OperatorChecker(@NotNull final Subtyping subtyping,
            @NotNull final Failures failures,
            @NotNull final List<ValType> params,
            @NotNull final List<ValType> results,
            @NotNull final String bodyDescription) {
        this.subtyping = Objects.requireNonNull(subtyping, "subtyping");
        this.failures = Objects.requireNonNull(failures, "failures");
        final List<ValType> parameterCopy = List.copyOf(params);
        final List<ValType> resultCopy = List.copyOf(results);
        Objects.requireNonNull(bodyDescription, "bodyDescription");
        rejectBottom(parameterCopy, "function parameter");
        rejectBottom(resultCopy, "function result");
        this.frames.add(new ControlFrame(
                FrameKind.FUNCTION, List.of(), resultCopy, 0, 0, bodyDescription, false));
        this.paramCount = parameterCopy.size();
        for (final ValType parameter : parameterCopy) {
            appendLocalRun(parameter, 1, true);
        }
    }

    /**
     * Resets a checker created without parameters or locals for another constant expression.
     *
     * <p>Retaining the checker avoids creating operand and control storage for every initializer item. The method is
     * intentionally unavailable after local declarations because their lifetime is the function body.
     *
     * @param results expected constant-expression results
     * @param bodyDescription bounded description used in a failure detail
     * @throws NullPointerException if an argument or result element is {@code null}
     * @throws IllegalArgumentException if {@code results} contains the stack-only bottom marker
     * @throws IllegalStateException if the checker has parameters or declared locals
     */
    public void resetEmptyParameters(@NotNull final List<ValType> results,
            @NotNull final String bodyDescription) {
        if (this.paramCount != 0 || this.localCount != 0) {
            throw new IllegalStateException("only a checker without parameters or locals can be reset");
        }
        final List<ValType> resultCopy = List.copyOf(results);
        Objects.requireNonNull(bodyDescription, "bodyDescription");
        rejectBottom(resultCopy, "function result");
        this.initializedLocals.clear();
        this.initializationLog.clear();
        this.values.clear();
        this.referenceBottoms.clear();
        this.frames.clear();
        this.frames.add(new ControlFrame(
                FrameKind.FUNCTION, List.of(), resultCopy, 0, 0, bodyDescription, false));
        this.finished = false;
    }

    /**
     * Declares the next function local.
     *
     * @param type the non-bottom local type
     * @return the zero-based index following all earlier parameters and locals
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if {@code type} is the stack-only bottom marker
     * @throws IllegalStateException if the checker is finished or the returned index would exceed
     *         {@link Integer#MAX_VALUE}
     */
    public int declareLocal(@NotNull final ValType type) {
        requireOpen();
        requireDeclarableType(type);
        if (this.localCount > Integer.MAX_VALUE) {
            throw new IllegalStateException("the next local index exceeds 2147483647: " + this.localCount);
        }
        final int index = (int) this.localCount;
        appendLocalRun(type, 1, false);
        return index;
    }

    /**
     * Declares consecutive function locals without expanding the run into individual entries.
     *
     * @param type the non-bottom local type
     * @param count the unsigned 32-bit number of locals to declare
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if {@code type} is the stack-only bottom marker or {@code count} is outside the
     *         unsigned 32-bit range
     * @throws IllegalStateException if the checker is finished or the combined local count overflows a {@code long}
     */
    public void declareLocals(@NotNull final ValType type,
            @Range(from = 0, to = 4_294_967_295L) final long count) {
        requireOpen();
        requireDeclarableType(type);
        if (count < 0 || count > 0xFFFF_FFFFL) {
            throw new IllegalArgumentException("local count must be between 0 and 4294967295: " + count);
        }
        if (count == 0) {
            return;
        }
        if (this.localCount > Long.MAX_VALUE - count) {
            throw new IllegalStateException("combined local count exceeds " + Long.MAX_VALUE);
        }
        appendLocalRun(type, count, false);
    }

    /**
     * Returns the combined number of parameters and declared locals.
     *
     * @return the current local count
     * @throws IllegalStateException if the checker is finished
     */
    @Range(from = 0, to = Long.MAX_VALUE)
    public long localCount() {
        requireOpen();
        return this.localCount;
    }

    /**
     * Returns one declared local type by searching the declaration-run ends.
     *
     * @param index the zero-based combined local index
     * @return the declared non-bottom type
     * @throws IllegalArgumentException if {@code index} is outside the local space
     * @throws IllegalStateException if the checker is finished
     */
    @NotNull
    public ValType localType(final long index) {
        requireOpen();
        final int run = requireLocalIndex(index);
        return this.localRunTypes[run];
    }

    /**
     * Checks a local read and pushes its declared type.
     *
     * @param index the zero-based combined local index
     * @throws IllegalArgumentException if {@code index} is outside the local space
     * @throws RuntimeException if a non-defaultable local has not been initialized
     * @throws IllegalStateException if the checker is finished
     */
    public void localGet(final long index) {
        requireOpen();
        final int run = requireLocalIndex(index);
        final ValType type = this.localRunTypes[run];
        if (index >= this.paramCount && !type.isDefaultable() && !this.initializedLocals.contains(index)) {
            throw failure(
                    "local.get of the uninitialized non-defaultable local " + index,
                    "local.get", List.of());
        }
        push(type);
    }

    /**
     * Checks a local write, consumes the value and records initialization for frame reset.
     *
     * @param index the zero-based combined local index
     * @throws IllegalArgumentException if {@code index} is outside the local space
     * @throws RuntimeException if the top operand does not match the local type
     * @throws IllegalStateException if the checker is finished
     */
    public void localSet(final long index) {
        requireOpen();
        final int run = requireLocalIndex(index);
        final ValType type = this.localRunTypes[run];
        final List<ValType> expected = List.of(type);
        validateOperands("local.set", expected);
        consume(expected.size());
        initialize(index, type);
    }

    /**
     * Checks a local write while retaining one value of the declared type.
     *
     * @param index the zero-based combined local index
     * @throws IllegalArgumentException if {@code index} is outside the local space
     * @throws RuntimeException if the top operand does not match the local type
     * @throws IllegalStateException if the checker is finished
     */
    public void localTee(final long index) {
        requireOpen();
        final int run = requireLocalIndex(index);
        final ValType type = this.localRunTypes[run];
        final List<ValType> expected = List.of(type);
        validateOperands("local.tee", expected);
        consume(expected.size());
        initialize(index, type);
        push(type);
    }

    /**
     * Applies an ordinary fixed operand and result signature.
     *
     * @param instruction canonical instruction name
     * @param params operand types in stack order
     * @param results result types in stack order
     * @throws NullPointerException if an argument or list element is {@code null}
     * @throws RuntimeException if operands underflow or do not match
     * @throws IllegalStateException if the checker is finished
     */
    public void apply(@NotNull final String instruction,
            @NotNull final List<ValType> params,
            @NotNull final List<ValType> results) {
        requireOpen();
        Objects.requireNonNull(instruction, "instruction");
        final List<ValType> parameterCopy = List.copyOf(params);
        final List<ValType> resultCopy = List.copyOf(results);
        validateOperands(instruction, parameterCopy);
        consume(parameterCopy.size());
        pushAll(resultCopy);
    }

    /**
     * Consumes a repeated operand type and pushes one result without allocating in proportion to the immediate count.
     *
     * <p>At most the explicit operands and sixteen expected values are inspected or retained. Missing operands on an
     * unreachable frame are supplied by the polymorphic stack.
     *
     * @param instruction canonical instruction name
     * @param operand repeated operand type
     * @param count logical operand count
     * @param result result type
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code count} is negative or an operand or result is bottom
     * @throws RuntimeException if reachable operands underflow or do not match
     * @throws IllegalStateException if the checker is finished
     */
    public void applyRepeated(@NotNull final String instruction,
            @NotNull final ValType operand,
            @Range(from = 0, to = Integer.MAX_VALUE) final int count,
            @NotNull final ValType result) {
        requireOpen();
        Objects.requireNonNull(instruction, "instruction");
        Objects.requireNonNull(operand, "operand");
        Objects.requireNonNull(result, "result");
        if (count < 0) {
            throw new IllegalArgumentException("count must be non-negative, but was " + count);
        }
        rejectBottom(List.of(operand), "operand");
        rejectBottom(List.of(result), "result");
        final List<ValType> expected = Collections.nCopies(Math.min(count, 16), operand);
        validateAvailable(instruction, count, expected);
        final int available = this.values.size() - currentFrame().height();
        for (int distance = 0; distance < Math.min(count, available); distance++) {
            if (!matchesAt(distance, operand)) {
                throw failure("operand type mismatch", instruction, expected);
            }
        }
        consume(count);
        push(result);
    }

    /**
     * Converts a reference between the external and internal hierarchies while preserving concrete nullability.
     *
     * <p>A polymorphic or reference-bottom operand produces a non-null result, matching the reference-pop rule.
     *
     * @param instruction canonical conversion instruction name
     * @param from source hierarchy root
     * @param to destination hierarchy root
     * @throws NullPointerException if an argument is {@code null}
     * @throws RuntimeException if the operand underflows or does not belong to the source hierarchy
     * @throws IllegalStateException if the checker is finished
     */
    public void convertReference(@NotNull final String instruction,
            @NotNull final AbsHeapType from,
            @NotNull final AbsHeapType to) {
        requireOpen();
        Objects.requireNonNull(instruction, "instruction");
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        final RefType expectedType = new RefType(true, from);
        final List<ValType> expected = List.of(expectedType);
        validateAvailable(instruction, 1, expected);
        final ValType actual = peek(0);
        if (actual == ValType.Bottom.INSTANCE) {
            consume(1);
            push(new RefType(false, to));
            return;
        }
        if (!(actual instanceof final RefType reference) || !matches(actual, expectedType)) {
            throw failure("operand type mismatch", instruction, expected);
        }
        consume(1);
        push(new RefType(reference.nullable(), to));
    }

    /**
     * Checks a cast branch and restores its narrowed fall-through stack.
     *
     * @param instruction {@code br_on_cast} or {@code br_on_cast_fail}
     * @param depth zero-based target-label depth
     * @param source source reference type encoded by the instruction
     * @param target target reference type encoded by the instruction
     * @param onFailure whether the branch is taken when the cast fails
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code depth} is negative
     * @throws RuntimeException if the label, cast relation, carried values or operands are invalid
     * @throws IllegalStateException if the checker is finished
     */
    public void branchOnCast(@NotNull final String instruction,
            final int depth,
            @NotNull final RefType source,
            @NotNull final RefType target,
            final boolean onFailure) {
        requireOpen();
        Objects.requireNonNull(instruction, "instruction");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(target, "target");
        final List<ValType> labelTypes = requireLabel(instruction, depth);
        if (!this.subtyping.matches(target, source)) {
            throw failure(
                    instruction + " needs a target type that matches its source type",
                    instruction,
                    List.of(source));
        }
        if (labelTypes.isEmpty()) {
            throw failure(
                    instruction + " targets a label that carries no values",
                    instruction,
                    List.of());
        }
        final ValType lastLabelType = labelTypes.getLast();
        if (!(lastLabelType instanceof final RefType labelReference)) {
            throw failure(
                    instruction + " targets a label whose last type is not a reference",
                    instruction,
                    labelTypes);
        }
        final RefType difference = difference(source, target);
        final RefType branchType = onFailure ? difference : target;
        final RefType fallType = onFailure ? target : difference;
        if (!this.subtyping.matches(branchType, labelReference)) {
            throw failure(
                    instruction + " sends " + branchType + " to a label that expects " + lastLabelType,
                    instruction,
                    labelTypes);
        }
        final List<ValType> prefix = labelTypes.subList(0, labelTypes.size() - 1);
        final List<ValType> expected = new ArrayList<>(prefix);
        expected.add(source);
        validateOperands(instruction, expected);
        consume(expected.size());
        pushAll(prefix);
        push(fallType);
    }

    /**
     * Computes the fall-through complement used by cast branches.
     *
     * @param source source reference type
     * @param target target reference type
     * @return the source without null when the target accepts null, otherwise the source unchanged
     */
    @NotNull
    private static RefType difference(@NotNull final RefType source, @NotNull final RefType target) {
        return target.nullable() ? new RefType(false, source.heapType()) : source;
    }

    /**
     * Checks a tail call, verifies its results against the calling function and terminates the current path.
     *
     * @param instruction canonical tail-call instruction name
     * @param params callee parameters followed by any table-index or function-reference operand
     * @param results callee result types
     * @throws NullPointerException if an argument or list element is {@code null}
     * @throws IllegalArgumentException if a result type is the stack-only bottom marker
     * @throws RuntimeException if operands do not match or the callee results do not match the function results
     * @throws IllegalStateException if the checker is finished
     */
    public void returnCall(@NotNull final String instruction,
            @NotNull final List<ValType> params,
            @NotNull final List<ValType> results) {
        requireOpen();
        Objects.requireNonNull(instruction, "instruction");
        final List<ValType> parameterCopy = List.copyOf(params);
        final List<ValType> resultCopy = List.copyOf(results);
        validateOperands(instruction, parameterCopy);
        rejectBottom(resultCopy, "callee result");
        final List<ValType> functionResults = this.frames.getFirst().endTypes();
        boolean resultMatch = resultCopy.size() == functionResults.size();
        if (resultMatch) {
            for (int index = 0; index < resultCopy.size(); index++) {
                if (!matches(resultCopy.get(index), functionResults.get(index))) {
                    resultMatch = false;
                    break;
                }
            }
        }
        if (!resultMatch) {
            throw failure(
                    instruction + " needs callee results that match the results of the calling function",
                    instruction,
                    functionResults,
                    resultCopy);
        }
        consume(parameterCopy.size());
        makeUnreachable();
    }

    /**
     * Checks the operands of an instruction that terminates the current path.
     *
     * @param instruction canonical instruction name
     * @param params operand types in stack order
     * @throws NullPointerException if an argument or list element is {@code null}
     * @throws RuntimeException if operands underflow or do not match
     * @throws IllegalStateException if the checker is finished
     */
    public void terminate(@NotNull final String instruction, @NotNull final List<ValType> params) {
        requireOpen();
        Objects.requireNonNull(instruction, "instruction");
        final List<ValType> parameterCopy = List.copyOf(params);
        validateOperands(instruction, parameterCopy);
        consume(parameterCopy.size());
        makeUnreachable();
    }

    /**
     * Consumes one operand of any type.
     *
     * @throws RuntimeException if a reachable frame has no operand
     * @throws IllegalStateException if the checker is finished
     */
    public void drop() {
        requireOpen();
        validateAvailable("drop", 1, List.of());
        consume(1);
    }

    /**
     * Checks an untyped numeric or vector selection.
     *
     * @throws RuntimeException if operands underflow, the condition is not {@code i32}, the values belong to an
     *         unsupported category or their concrete types differ
     * @throws IllegalStateException if the checker is finished
     */
    public void select() {
        requireOpen();
        validateAvailable("select", 3, List.of());
        if (!matchesAt(0, NumType.I32)) {
            throw failure("operand type mismatch", "select", List.of(NumType.I32));
        }
        final ValType first = peek(1);
        final ValType second = peek(2);
        final boolean numeric = isNumericAt(1) && isNumericAt(2);
        final boolean vector = isVectorAt(1) && isVectorAt(2);
        if (!numeric && !vector) {
            throw failure(
                    "select without a type requires two numeric or two vector operands",
                    "select", List.of());
        }
        if (first != ValType.Bottom.INSTANCE && second != ValType.Bottom.INSTANCE && !first.equals(second)) {
            throw failure("select operands have different types", "select", List.of());
        }
        final ValType result = first == ValType.Bottom.INSTANCE ? second : first;
        consume(3);
        push(result);
    }

    /**
     * Checks a typed selection.
     *
     * @param type selected value type
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws RuntimeException if operands underflow or do not match {@code [type type i32]}
     * @throws IllegalStateException if the checker is finished
     */
    public void select(@NotNull final ValType type) {
        requireOpen();
        Objects.requireNonNull(type, "type");
        final List<ValType> expected = List.of(type, type, NumType.I32);
        validateOperands("select", expected);
        consume(expected.size());
        push(type);
    }

    /**
     * Checks {@code ref.as_non_null} and replaces a nullable reference with its non-null form.
     *
     * <p>A value drawn from a polymorphic stack becomes the non-null reference bottom, which matches every reference
     * type but no numeric or vector type.
     *
     * @throws RuntimeException if the operand is missing or is a concrete non-reference type
     * @throws IllegalStateException if the checker is finished
     */
    public void refAsNonNull() {
        requireOpen();
        validateAvailable("ref.as_non_null", 1, List.of());
        final ValType actual = peek(0);
        if (actual != ValType.Bottom.INSTANCE && !(actual instanceof RefType)) {
            throw failure("ref.as_non_null requires a reference operand", "ref.as_non_null", List.of());
        }
        consume(1);
        if (actual instanceof final RefType reference) {
            push(new RefType(false, reference.heapType()));
        } else {
            pushReferenceBottom();
        }
    }

    /**
     * Checks {@code ref.is_null}, accepting every reference and bottom.
     *
     * @throws RuntimeException if the operand is missing or is a concrete non-reference type
     * @throws IllegalStateException if the checker is finished
     */
    public void refIsNull() {
        requireOpen();
        validateAvailable("ref.is_null", 1, List.of());
        final ValType actual = peek(0);
        if (actual != ValType.Bottom.INSTANCE && !(actual instanceof RefType)) {
            throw failure("ref.is_null requires a reference operand", "ref.is_null", List.of());
        }
        consume(1);
        push(NumType.I32);
    }

    /**
     * Makes the remainder of the innermost frame polymorphically unreachable.
     *
     * @throws IllegalStateException if the checker is finished
     */
    public void unreachable() {
        requireOpen();
        makeUnreachable();
    }

    /**
     * Enters a block, loop, conditional or {@code try_table} control frame after consuming its inputs.
     *
     * @param instruction canonical opening instruction name
     * @param kind {@link FrameKind#BLOCK}, {@link FrameKind#LOOP}, {@link FrameKind#IF} or
     *         {@link FrameKind#TRY_TABLE}
     * @param params frame parameter types
     * @param results frame result types
     * @param description bounded frame description used in failures
     * @throws NullPointerException if an argument or list element is {@code null}
     * @throws IllegalArgumentException if {@code kind} is not a valid enterable frame kind
     * @throws RuntimeException if operands underflow or do not match
     * @throws IllegalStateException if the checker is finished
     */
    public void enter(@NotNull final String instruction,
            @NotNull final FrameKind kind,
            @NotNull final List<ValType> params,
            @NotNull final List<ValType> results,
            @NotNull final String description) {
        requireOpen();
        Objects.requireNonNull(instruction, "instruction");
        Objects.requireNonNull(kind, "kind");
        final List<ValType> parameterCopy = List.copyOf(params);
        final List<ValType> resultCopy = List.copyOf(results);
        Objects.requireNonNull(description, "description");
        if (kind != FrameKind.BLOCK && kind != FrameKind.LOOP && kind != FrameKind.IF
                && kind != FrameKind.TRY_TABLE) {
            throw new IllegalArgumentException("cannot enter a " + kind + " control frame");
        }
        final List<ValType> expected = new ArrayList<>(parameterCopy);
        if (kind == FrameKind.IF) {
            expected.add(NumType.I32);
        }
        validateOperands(instruction, expected);
        consume(expected.size());
        final int height = this.values.size();
        this.frames.add(new ControlFrame(
                kind,
                parameterCopy,
                resultCopy,
                height,
                this.initializationLog.size(),
                description,
                false));
        pushAll(parameterCopy);
    }

    /**
     * Closes the innermost non-function frame and pushes its declared results.
     *
     * @return the kind of frame that was closed
     * @throws RuntimeException if the frame ends with the wrong values or a one-armed conditional has mismatched
     *         parameter and result types
     * @throws IllegalStateException if the function frame is innermost or the checker is finished
     */
    @NotNull
    public FrameKind exit() {
        requireOpen();
        if (this.frames.size() == 1) {
            throw new IllegalStateException("exit() cannot close the function frame; use finish()");
        }
        final ControlFrame frame = currentFrame();
        validateFrameEnd(frame, "end");
        if (frame.kind() == FrameKind.IF && !sameShape(frame.startTypes(), frame.endTypes())) {
            throw failure(
                    frame.description() + " has no else branch, so its parameters must match its results",
                    "end", frame.endTypes(), frame.startTypes());
        }
        closeFrame(frame);
        return frame.kind();
    }

    /**
     * Ends a conditional's then branch and starts its else branch with the same frame signature.
     *
     * @param description bounded description of the new else branch
     * @throws NullPointerException if {@code description} is {@code null}
     * @throws RuntimeException if the innermost frame is not an unfinished conditional or its then branch has the wrong
     *         result stack
     * @throws IllegalStateException if the checker is finished
     */
    public void elseBranch(@NotNull final String description) {
        requireOpen();
        Objects.requireNonNull(description, "description");
        final ControlFrame frame = currentFrame();
        if (frame.kind() != FrameKind.IF) {
            throw failure(
                    "else requires an if without else as the innermost structured instruction",
                    "else", List.of());
        }
        validateFrameEnd(frame, "else");
        truncate(frame.height());
        resetInitializations(frame.initializationHeight());
        this.frames.set(
                this.frames.size() - 1,
                new ControlFrame(
                        FrameKind.ELSE,
                        frame.startTypes(),
                        frame.endTypes(),
                        frame.height(),
                        frame.initializationHeight(),
                        description,
                        false));
        pushAll(frame.startTypes());
    }

    /**
     * Checks an unconditional branch and marks the current frame unreachable.
     *
     * @param depth zero for the innermost label
     * @throws IllegalArgumentException if {@code depth} is negative
     * @throws RuntimeException if the target is not open or carried values do not match
     * @throws IllegalStateException if the checker is finished
     */
    public void branch(final int depth) {
        requireOpen();
        final List<ValType> labelTypes = requireLabel("br", depth);
        validateOperands("br", labelTypes);
        consume(labelTypes.size());
        makeUnreachable();
    }

    /**
     * Checks a conditional branch and restores the target's declared label types on the fall-through path.
     *
     * @param depth zero for the innermost label
     * @throws IllegalArgumentException if {@code depth} is negative
     * @throws RuntimeException if the target is not open or operands do not match
     * @throws IllegalStateException if the checker is finished
     */
    public void branchIf(final int depth) {
        requireOpen();
        final List<ValType> labelTypes = requireLabel("br_if", depth);
        final List<ValType> expected = new ArrayList<>(labelTypes);
        expected.add(NumType.I32);
        validateOperands("br_if", expected);
        consume(expected.size());
        pushAll(labelTypes);
    }

    /**
     * Checks {@code br_on_null} and preserves the non-null fall-through reference.
     *
     * @param depth zero for the target label
     * @throws IllegalArgumentException if {@code depth} is negative
     * @throws RuntimeException if the target is not open, operands do not match or the top value is not a reference
     * @throws IllegalStateException if the checker is finished
     */
    public void branchOnNull(final int depth) {
        requireOpen();
        final List<ValType> labelTypes = requireLabel("br_on_null", depth);
        validateAvailable("br_on_null", 1, List.of());
        final ValType reference = peek(0);
        if (reference != ValType.Bottom.INSTANCE && !(reference instanceof RefType)) {
            throw failure("br_on_null requires a reference operand", "br_on_null", List.of());
        }
        validateAvailable("br_on_null", labelTypes.size() + 1, labelTypes);
        for (int index = labelTypes.size() - 1; index >= 0; index--) {
            final int distance = labelTypes.size() - index;
            if (!matchesAt(distance, labelTypes.get(index))) {
                throw failure("operand type mismatch", "br_on_null", labelTypes);
            }
        }
        consume(labelTypes.size() + 1);
        pushAll(labelTypes);
        if (reference instanceof final RefType type) {
            push(new RefType(false, type.heapType()));
        } else {
            pushReferenceBottom();
        }
    }

    /**
     * Checks {@code br_on_non_null} and removes the nullable reference on the fall-through path.
     *
     * @param depth zero for the target label
     * @throws IllegalArgumentException if {@code depth} is negative
     * @throws RuntimeException if the target is not open, carries no values, ends in a non-reference or operands do not
     *         match
     * @throws IllegalStateException if the checker is finished
     */
    public void branchOnNonNull(final int depth) {
        requireOpen();
        final List<ValType> labelTypes = requireLabel("br_on_non_null", depth);
        if (labelTypes.isEmpty()) {
            throw failure("br_on_non_null targets a label that carries no values", "br_on_non_null", List.of());
        }
        final ValType last = labelTypes.getLast();
        if (!(last instanceof final RefType reference)) {
            throw failure(
                    "br_on_non_null targets a label whose last type is not a reference",
                    "br_on_non_null",
                    labelTypes);
        }
        final List<ValType> expected = new ArrayList<>(labelTypes);
        expected.set(expected.size() - 1, new RefType(true, reference.heapType()));
        validateOperands("br_on_non_null", expected);
        consume(expected.size());
        pushAll(labelTypes.subList(0, labelTypes.size() - 1));
    }

    /**
     * Checks one {@code try_table} catch payload against a label in the enclosing context.
     *
     * @param index zero-based clause index used in failure details
     * @param clause canonical clause name
     * @param depth zero for the innermost enclosing label
     * @param payload clause payload types
     * @throws NullPointerException if {@code clause}, {@code payload} or a payload element is {@code null}
     * @throws IllegalArgumentException if {@code index} or {@code depth} is negative, or a payload type is bottom
     * @throws RuntimeException if the target is not open or the payload does not match its label
     * @throws IllegalStateException if the checker is finished
     */
    public void checkCatch(
            @Range(from = 0, to = Integer.MAX_VALUE) final int index,
            @NotNull final String clause,
            final int depth,
            @NotNull final List<ValType> payload) {
        requireOpen();
        if (index < 0) {
            throw new IllegalArgumentException("catch index must not be negative: " + index);
        }
        Objects.requireNonNull(clause, "clause");
        final List<ValType> payloadCopy = List.copyOf(payload);
        final List<ValType> labelTypes = requireLabel("try_table", depth);
        rejectBottom(payloadCopy, "catch payload");
        boolean payloadMatches = payloadCopy.size() == labelTypes.size();
        if (payloadMatches) {
            for (int payloadIndex = 0; payloadIndex < payloadCopy.size(); payloadIndex++) {
                if (!matches(payloadCopy.get(payloadIndex), labelTypes.get(payloadIndex))) {
                    payloadMatches = false;
                    break;
                }
            }
        }
        if (!payloadMatches) {
            throw failure(
                    "catch clause " + index + " (" + clause + ") does not match its target label",
                    "try_table",
                    labelTypes,
                    payloadCopy);
        }
    }

    /**
     * Checks a branch table against one shared carried-value sequence.
     *
     * @param depths zero-based target depths, copied before validation
     * @param defaultDepth zero-based default target depth
     * @throws NullPointerException if {@code depths} is {@code null}
     * @throws IllegalArgumentException if a depth is negative
     * @throws RuntimeException if a target is not open, target arities differ or operands do not match every target
     * @throws IllegalStateException if the checker is finished
     */
    public void branchTable(@NotNull final int @NotNull [] depths, final int defaultDepth) {
        final int[] copy = Objects.requireNonNull(depths, "depths").clone();
        branchTable(copy, copy.length, defaultDepth);
    }

    /**
     * Checks a prefix of reusable branch depths against one shared carried-value sequence.
     *
     * <p>The caller retains ownership of {@code depths} and may reuse it after return.
     *
     * @param depths reusable zero-based target depths
     * @param depthCount number of leading targets to check
     * @param defaultDepth zero-based default target depth
     * @throws NullPointerException if {@code depths} is {@code null}
     * @throws IllegalArgumentException if {@code depthCount} is outside the array bounds or a depth is negative
     * @throws RuntimeException if a target is not open, target arities differ or operands do not match every target
     * @throws IllegalStateException if the checker is finished
     */
    public void branchTable(@NotNull final int @NotNull [] depths,
            final int depthCount,
            final int defaultDepth) {
        requireOpen();
        Objects.requireNonNull(depths, "depths");
        if (depthCount < 0 || depthCount > depths.length) {
            throw new IllegalArgumentException("branch table depth count is outside the array bounds: " + depthCount);
        }
        final List<ValType> defaultTypes = requireLabel("br_table", defaultDepth);
        for (int index = 0; index < depthCount; index++) {
            final int depth = depths[index];
            final List<ValType> target = requireLabel("br_table", depth);
            if (target.size() != defaultTypes.size()) {
                throw failure(
                        "br_table target " + depth + " carries " + target.size()
                                + " values, but the default target carries " + defaultTypes.size(),
                        "br_table", defaultTypes);
            }
        }
        for (int index = 0; index < depthCount; index++) {
            final List<ValType> expected = new ArrayList<>(requireLabel("br_table", depths[index]));
            expected.add(NumType.I32);
            validateOperands("br_table", expected);
        }
        final List<ValType> defaultExpected = new ArrayList<>(defaultTypes);
        defaultExpected.add(NumType.I32);
        validateOperands("br_table", defaultExpected);
        consume(defaultExpected.size());
        makeUnreachable();
    }

    /**
     * Checks a function return and marks the innermost frame unreachable.
     *
     * @throws RuntimeException if returned values do not match the function results
     * @throws IllegalStateException if the checker is finished
     */
    public void returnValue() {
        requireOpen();
        final List<ValType> results = this.frames.getFirst().endTypes();
        validateOperands("return", results);
        consume(results.size());
        makeUnreachable();
    }

    /**
     * Closes and validates the outer function frame.
     *
     * @throws RuntimeException if the final operand stack does not match the function results
     * @throws IllegalStateException if structured frames remain open or the checker is already finished
     */
    public void finish() {
        requireOpen();
        if (this.frames.size() != 1) {
            throw new IllegalStateException(
                    "finish() with " + this.frames.size() + " structured instructions still open");
        }
        final ControlFrame frame = currentFrame();
        validateFrameEnd(frame, "end");
        truncate(frame.height());
        resetInitializations(frame.initializationHeight());
        this.frames.clear();
        this.finished = true;
    }

    /**
     * Returns the number of open control frames, including the function frame.
     *
     * @return at least one while the checker is open
     * @throws IllegalStateException if the checker is finished
     */
    @Range(from = 1, to = Integer.MAX_VALUE)
    public int frameCount() {
        requireOpen();
        return this.frames.size();
    }

    /**
     * Returns the kind of an open frame by label depth.
     *
     * @param depth zero for the innermost frame
     * @return the frame kind
     * @throws IllegalArgumentException if {@code depth} is negative or not open
     * @throws IllegalStateException if the checker is finished
     */
    @NotNull
    public FrameKind frameKind(final int depth) {
        requireOpen();
        return frameAtDepth(depth).kind();
    }

    /**
     * Returns a defensive copy of a label's carried value types.
     *
     * @param depth zero for the innermost label
     * @return loop parameters or the target's result types
     * @throws IllegalArgumentException if {@code depth} is negative or not open
     * @throws IllegalStateException if the checker is finished
     */
    @NotNull
    public @Unmodifiable List<ValType> labelTypes(final int depth) {
        requireOpen();
        return List.copyOf(labelTypes(frameAtDepth(depth)));
    }

    /**
     * Returns an unmodifiable snapshot of the innermost frame's explicit values.
     *
     * @return bottom-first values above the current frame height
     * @throws IllegalStateException if the checker is finished
     */
    @NotNull
    public @Unmodifiable List<ValType> stack() {
        requireOpen();
        return actualStack();
    }

    /**
     * Returns the number of explicit operand values across all open control frames.
     *
     * @return the current absolute operand-stack height
     * @throws IllegalStateException if the checker is finished
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int height() {
        requireOpen();
        return this.values.size();
    }

    /**
     * Returns the explicit operand values available to the innermost control frame.
     *
     * <p>Values below that frame are unavailable to its instructions, and missing operands in an unreachable frame are
     * supplied polymorphically rather than stored here.
     *
     * @return the explicit innermost-frame operand count
     * @throws IllegalStateException if the checker is finished
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int availableValueCount() {
        requireOpen();
        return this.values.size() - currentFrame().height();
    }

    /**
     * Reports whether the innermost frame is in the polymorphic unreachable state.
     *
     * @return {@code true} when an unconditional control transfer has occurred
     * @throws IllegalStateException if the checker is finished
     */
    public boolean isUnreachable() {
        requireOpen();
        return currentFrame().unreachable();
    }

    /**
     * Requires a live checker before every public operation.
     *
     * @throws IllegalStateException if the checker is finished
     */
    private void requireOpen() {
        if (this.finished) {
            throw new IllegalStateException("the operator checker is finished");
        }
    }

    /**
     * Rejects bottom from declared input positions.
     *
     * @param types declared types
     * @param role diagnostic role
     * @throws IllegalArgumentException if a declared type is the stack-only bottom marker
     */
    private static void rejectBottom(@NotNull final List<ValType> types, @NotNull final String role) {
        for (int index = 0; index < types.size(); index++) {
            if (types.get(index) == ValType.Bottom.INSTANCE) {
                throw new IllegalArgumentException(role + ' ' + index + " is the stack-only bottom type");
            }
        }
    }

    /**
     * Rejects a null or stack-only local declaration type.
     *
     * @param type candidate declaration type
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if {@code type} is the stack-only bottom marker
     */
    private static void requireDeclarableType(@NotNull final ValType type) {
        Objects.requireNonNull(type, "type");
        if (type == ValType.Bottom.INSTANCE) {
            throw new IllegalArgumentException("bot is not a declarable local type");
        }
    }

    /**
     * Appends or extends one run in the compressed local table.
     *
     * @param type non-bottom local type
     * @param count positive run length
     * @param mergeParameterRun whether an adjacent parameter run may be extended
     */
    private void appendLocalRun(@NotNull final ValType type,
            final long count,
            final boolean mergeParameterRun) {
        final int last = this.localRunCount - 1;
        final long end = this.localCount + count;
        if (last >= 0 && this.localRunTypes[last].equals(type)
                && (mergeParameterRun || this.localRunEnds[last] > this.paramCount)) {
            this.localRunEnds[last] = end;
        } else {
            ensureLocalRunCapacity();
            this.localRunTypes[this.localRunCount] = type;
            this.localRunEnds[this.localRunCount] = end;
            this.localRunCount++;
        }
        this.localCount = end;
    }

    /**
     * Grows both local-run arrays before adding one entry when they are full.
     */
    private void ensureLocalRunCapacity() {
        if (this.localRunCount != this.localRunTypes.length) {
            return;
        }
        final int capacity = this.localRunTypes.length * 2;
        this.localRunTypes = Arrays.copyOf(this.localRunTypes, capacity);
        this.localRunEnds = Arrays.copyOf(this.localRunEnds, capacity);
    }

    /**
     * Finds the declaration run containing one local index.
     *
     * @param index candidate local index
     * @return the run whose exclusive end is the first greater than {@code index}
     * @throws IllegalArgumentException if {@code index} is outside the declared locals
     */
    private int requireLocalIndex(final long index) {
        if (index < 0 || index >= this.localCount) {
            throw new IllegalArgumentException(
                    "local index " + index + " is outside 0.." + (this.localCount - 1));
        }
        int low = 0;
        int high = this.localRunCount - 1;
        while (low < high) {
            final int middle = low + (high - low) / 2;
            if (index < this.localRunEnds[middle]) {
                high = middle;
            } else {
                low = middle + 1;
            }
        }
        return low;
    }

    /**
     * Marks one non-defaultable non-parameter local initialized within the current control scope.
     *
     * @param index valid local index
     * @param type declared local type
     */
    private void initialize(final long index, @NotNull final ValType type) {
        if (index >= this.paramCount && !type.isDefaultable() && this.initializedLocals.add(index)) {
            this.initializationLog.add(index);
        }
    }

    /**
     * Validates a complete operand sequence without changing the stack.
     *
     * @param instruction failing instruction name
     * @param expected expected operands in stack order
     */
    private void validateOperands(@NotNull final String instruction,
            @NotNull final List<ValType> expected) {
        validateAvailable(instruction, expected.size(), expected);
        for (int index = expected.size() - 1; index >= 0; index--) {
            final int distance = expected.size() - 1 - index;
            if (!matchesAt(distance, expected.get(index))) {
                throw failure("operand type mismatch", instruction, expected);
            }
        }
    }

    /**
     * Checks whether the innermost frame supplies a requested number of operands.
     *
     * @param instruction failing instruction name
     * @param count requested operand count
     * @param expected expected operands for a failure
     */
    private void validateAvailable(@NotNull final String instruction,
            final int count,
            @NotNull final List<ValType> expected) {
        final ControlFrame frame = currentFrame();
        final int available = this.values.size() - frame.height();
        if (!frame.unreachable() && available < count) {
            throw failure("operand stack underflow", instruction, expected);
        }
    }

    /**
     * Returns one explicit or polymorphic operand by distance from the top.
     *
     * @param distance zero for the top operand
     * @return an explicit type or bottom at an unreachable frame's height
     */
    @NotNull
    private ValType peek(final int distance) {
        final ControlFrame frame = currentFrame();
        final int index = this.values.size() - 1 - distance;
        if (index >= frame.height()) {
            return this.values.get(index);
        }
        return ValType.Bottom.INSTANCE;
    }

    /**
     * Removes available explicit values corresponding to a checked pop count.
     *
     * @param count checked logical pop count
     */
    private void consume(final int count) {
        final int oldSize = this.values.size();
        final int available = oldSize - currentFrame().height();
        final int physical = Math.min(count, available);
        final int newSize = oldSize - physical;
        this.referenceBottoms.clear(newSize, oldSize);
        this.values.subList(newSize, oldSize).clear();
    }

    /**
     * Pushes one explicit operand with geometric backing-array growth.
     *
     * @param type operand type
     */
    private void push(@NotNull final ValType type) {
        ensureOperandCapacity(1);
        this.values.add(type);
    }

    /**
     * Pushes explicit operands in stack order with one capacity check.
     *
     * @param types operand types in stack order
     */
    private void pushAll(@NotNull final List<? extends ValType> types) {
        ensureOperandCapacity(types.size());
        this.values.addAll(types);
    }

    /**
     * Reserves operand storage by powers of two to bound cumulative growth allocation.
     *
     * @param additional number of values about to be appended
     */
    private void ensureOperandCapacity(final int additional) {
        final int required = Math.addExact(this.values.size(), additional);
        if (required <= this.valueCapacity) {
            return;
        }
        int next = Math.max(16, this.valueCapacity);
        while (next < required) {
            next = (int) Math.min((long) Integer.MAX_VALUE, (long) next * 2);
        }
        this.values.ensureCapacity(next);
        this.valueCapacity = next;
    }

    /**
     * Pushes the non-null reference whose heap type is bottom.
     */
    private void pushReferenceBottom() {
        push(ValType.Bottom.INSTANCE);
        this.referenceBottoms.set(this.values.size() - 1);
    }

    /**
     * Reports whether one explicit operand position is the reference bottom.
     *
     * @param distance zero for the top operand
     * @return {@code true} only for a marked explicit bottom value
     */
    private boolean isReferenceBottom(final int distance) {
        final int index = this.values.size() - 1 - distance;
        return index >= currentFrame().height() && this.referenceBottoms.get(index);
    }

    /**
     * Tests one operand position against an expected type while preserving reference-bottom restrictions.
     *
     * @param distance zero for the top operand
     * @param expected required type
     * @return whether the value matches
     */
    private boolean matchesAt(final int distance, @NotNull final ValType expected) {
        final ValType actual = peek(distance);
        if (actual != ValType.Bottom.INSTANCE) {
            return this.subtyping.matches(actual, expected);
        }
        return !isReferenceBottom(distance) || expected instanceof RefType;
    }

    /**
     * Tests one actual value against an expected type.
     *
     * @param actual explicit or bottom actual type
     * @param expected required type
     * @return whether the value matches
     */
    private boolean matches(@NotNull final ValType actual, @NotNull final ValType expected) {
        return actual == ValType.Bottom.INSTANCE || this.subtyping.matches(actual, expected);
    }

    /**
     * Reports whether one operand belongs to the numeric selection category.
     *
     * @param distance zero for the top operand
     * @return whether the operand is numeric or an unmarked bottom
     */
    private boolean isNumericAt(final int distance) {
        final ValType type = peek(distance);
        return !isReferenceBottom(distance) && (type == ValType.Bottom.INSTANCE || type instanceof NumType);
    }

    /**
     * Reports whether one operand belongs to the vector selection category.
     *
     * @param distance zero for the top operand
     * @return whether the operand is vector or an unmarked bottom
     */
    private boolean isVectorAt(final int distance) {
        final ValType type = peek(distance);
        return !isReferenceBottom(distance) && (type == ValType.Bottom.INSTANCE || type instanceof VecType);
    }

    /**
     * Truncates the current frame and marks it unreachable.
     */
    private void makeUnreachable() {
        final ControlFrame frame = currentFrame();
        truncate(frame.height());
        frame.unreachable(true);
    }

    /**
     * Returns one checked branch label's carried types.
     *
     * @param instruction branch instruction name
     * @param depth candidate target depth
     * @return immutable carried types
     * @throws IllegalArgumentException if {@code depth} is negative
     */
    @NotNull
    private List<ValType> requireLabel(@NotNull final String instruction, final int depth) {
        if (depth < 0) {
            throw new IllegalArgumentException("label depth must not be negative: " + depth);
        }
        if (depth >= this.frames.size()) {
            throw failure(
                    instruction + " targets label depth " + depth + ", but only " + this.frames.size()
                            + " labels are open",
                    instruction,
                    List.of());
        }
        return labelTypes(this.frames.get(this.frames.size() - 1 - depth));
    }

    /**
     * Returns one frame by validated inspection depth.
     *
     * @param depth zero for the innermost frame
     * @return the open frame
     * @throws IllegalArgumentException if {@code depth} is outside the open frames
     */
    @NotNull
    private ControlFrame frameAtDepth(final int depth) {
        if (depth < 0 || depth >= this.frames.size()) {
            throw new IllegalArgumentException(
                    "frame depth " + depth + " is outside 0.." + (this.frames.size() - 1));
        }
        return this.frames.get(this.frames.size() - 1 - depth);
    }

    /**
     * Selects loop starts or non-loop ends as label types.
     *
     * @param frame target frame
     * @return immutable carried types
     */
    @NotNull
    private static List<ValType> labelTypes(@NotNull final ControlFrame frame) {
        return frame.kind() == FrameKind.LOOP ? frame.startTypes() : frame.endTypes();
    }

    /**
     * Validates an exact frame-end stack without changing it.
     *
     * @param frame innermost frame
     * @param instruction instruction closing the frame
     */
    private void validateFrameEnd(@NotNull final ControlFrame frame,
            @NotNull final String instruction) {
        final List<ValType> expected = frame.endTypes();
        final boolean enough = frame.unreachable()
                || this.values.size() - frame.height() >= expected.size();
        boolean matches = enough;
        if (matches) {
            for (int index = expected.size() - 1; index >= 0; index--) {
                final int distance = expected.size() - 1 - index;
                if (!matchesAt(distance, expected.get(index))) {
                    matches = false;
                    break;
                }
            }
        }
        final int physicalPops = Math.min(expected.size(), this.values.size() - frame.height());
        final int remaining = this.values.size() - physicalPops;
        if (!matches || remaining != frame.height()) {
            throw failure(
                    frame.description() + " ends with the wrong operand stack",
                    instruction, expected);
        }
    }

    /**
     * Compares start and end types for a one-armed conditional.
     *
     * @param start conditional parameter types
     * @param end conditional result types
     * @return whether arity and pointwise subtyping match
     */
    private boolean sameShape(@NotNull final List<ValType> start,
            @NotNull final List<ValType> end) {
        if (start.size() != end.size()) {
            return false;
        }
        for (int index = 0; index < start.size(); index++) {
            if (!matches(start.get(index), end.get(index))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Commits a validated frame close.
     *
     * @param frame innermost validated frame
     */
    private void closeFrame(@NotNull final ControlFrame frame) {
        truncate(frame.height());
        resetInitializations(frame.initializationHeight());
        this.frames.removeLast();
        pushAll(frame.endTypes());
    }

    /**
     * Restores local initialization to a frame's opening checkpoint.
     *
     * @param height initialization-log checkpoint
     */
    private void resetInitializations(final int height) {
        for (int index = this.initializationLog.size() - 1; index >= height; index--) {
            this.initializedLocals.remove(this.initializationLog.remove(index));
        }
    }

    /**
     * Truncates explicit operands to one absolute height.
     *
     * @param height retained value count
     */
    private void truncate(final int height) {
        final int oldSize = this.values.size();
        this.referenceBottoms.clear(height, oldSize);
        this.values.subList(height, oldSize).clear();
    }

    /**
     * Returns the innermost open frame.
     *
     * @return current frame
     */
    @NotNull
    private ControlFrame currentFrame() {
        return this.frames.getLast();
    }

    /**
     * Returns a defensive snapshot of the innermost frame values.
     *
     * @return explicit values in bottom-first order
     */
    @NotNull
    private List<ValType> actualStack() {
        final int height = currentFrame().height();
        return List.copyOf(this.values.subList(height, this.values.size()));
    }

    /**
     * Creates a failure with the current innermost-frame stack.
     *
     * @param detail stable detail
     * @param instruction instruction name
     * @param expected expected operands
     * @return exception supplied by the caller
     */
    @NotNull
    private RuntimeException failure(@NotNull final String detail,
            @NotNull final String instruction,
            @NotNull final List<ValType> expected) {
        return failure(detail, instruction, expected, actualStack());
    }

    /**
     * Creates a failure with an explicit actual sequence.
     *
     * @param detail stable detail
     * @param instruction instruction name
     * @param expected expected operands
     * @param actual explicit actual sequence
     * @return exception supplied by the caller
     */
    @NotNull
    private RuntimeException failure(@NotNull final String detail,
            @NotNull final String instruction,
            @NotNull final List<ValType> expected,
            @NotNull final List<ValType> actual) {
        return Objects.requireNonNull(
                this.failures.failure(detail, instruction, List.copyOf(expected), List.copyOf(actual)),
                "failure returned by failures");
    }

    /**
     * Stores one open validation frame and its local-initialization checkpoint.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ControlFrame {

        /**
         * Frame role.
         */
        @NotNull
        private final FrameKind kind;

        /**
         * Declared frame parameters.
         */
        @NotNull
        private final List<ValType> startTypes;

        /**
         * Declared frame results.
         */
        @NotNull
        private final List<ValType> endTypes;

        /**
         * Absolute operand height below this frame.
         */
        private final int height;

        /**
         * Initialization-log checkpoint at frame entry.
         */
        private final int initializationHeight;

        /**
         * Bounded contextual description.
         */
        @NotNull
        private final String description;

        /**
         * Whether the current frame position is polymorphically unreachable.
         */
        private boolean unreachable;

        /**
         * Creates one fully resolved control frame.
         *
         * @param kind frame role
         * @param startTypes declared parameters
         * @param endTypes declared results
         * @param height absolute operand height
         * @param initializationHeight local-initialization checkpoint
         * @param description bounded contextual description
         * @param unreachable initial reachability state
         * @throws NullPointerException if a reference argument or type element is {@code null}
         */
        private ControlFrame(@NotNull final FrameKind kind,
                @NotNull final List<ValType> startTypes,
                @NotNull final List<ValType> endTypes,
                final int height,
                final int initializationHeight,
                @NotNull final String description,
                final boolean unreachable) {
            this.kind = Objects.requireNonNull(kind, "kind");
            this.startTypes = List.copyOf(startTypes);
            this.endTypes = List.copyOf(endTypes);
            this.height = height;
            this.initializationHeight = initializationHeight;
            this.description = Objects.requireNonNull(description, "description");
            this.unreachable = unreachable;
        }

        /**
         * Returns the frame role.
         *
         * @return frame kind
         */
        @NotNull
        private FrameKind kind() {
            return this.kind;
        }

        /**
         * Returns immutable frame parameters.
         *
         * @return start types
         */
        @NotNull
        private List<ValType> startTypes() {
            return this.startTypes;
        }

        /**
         * Returns immutable frame results.
         *
         * @return end types
         */
        @NotNull
        private List<ValType> endTypes() {
            return this.endTypes;
        }

        /**
         * Returns the absolute operand height.
         *
         * @return retained value count below this frame
         */
        private int height() {
            return this.height;
        }

        /**
         * Returns the local-initialization checkpoint.
         *
         * @return initialization-log height
         */
        private int initializationHeight() {
            return this.initializationHeight;
        }

        /**
         * Returns the bounded frame description.
         *
         * @return failure context
         */
        @NotNull
        private String description() {
            return this.description;
        }

        /**
         * Reports the current reachability state.
         *
         * @return whether the frame is unreachable
         */
        private boolean unreachable() {
            return this.unreachable;
        }

        /**
         * Changes the current reachability state.
         *
         * @param value new unreachable flag
         */
        private void unreachable(final boolean value) {
            this.unreachable = value;
        }
    }
}
