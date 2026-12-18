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

package de.splatgames.aether.nodes.runtime.code;

import de.splatgames.aether.nodes.runtime.GuestCallSite;
import de.splatgames.aether.nodes.runtime.frame.Frame;
import de.splatgames.aether.nodes.runtime.frame.SlotScope;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * Builds immutable typed closure code over activation frames and execution contexts.
 *
 * <h2>Step accounting</h2>
 * A while loop charges one step before every condition evaluation, including the final false test. A do-while loop
 * charges one step before every body execution. Blocks, conditionals, calls, loads, stores, conversions, returns and
 * completion creation add no steps of their own; a language may charge inside its supplied child code. A loop therefore
 * remains bounded even when its condition or body performs no other charged operation.
 *
 * <h2>Completions and labels</h2>
 * Break and continue labels are either {@link Frame#NO_LABEL} for the innermost loop or a non-negative language-defined
 * value. A loop consumes a matching completion, resets the frame label to {@code NO_LABEL}, and propagates unmatched
 * completions without changing the label. Resetting prevents a consumed labelled exit from affecting a later unlabelled
 * exit. Return completions always propagate unchanged.
 *
 * <h2>Slots and captures</h2>
 * Factory slot arguments are validated in {@code 0..65535}; capture depths are validated in {@code 1..65535}. These
 * checks catch compiler mistakes while guest code is compiled. Array bounds and a short parent chain still fail at
 * execution if code is used with an incompatible frame.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=codesCountingLoop :
 * final SlotScope scope = SlotScope.function("counter");
 * scope.declare("i", null, SlotKind.PRIMITIVE);
 * scope.close();
 * final Frame frame = new Frame(scope.layout(), null);
 * final ExecutionContext context = ExecutionContext.builder()
 *         .limits(ExecutionLimits.UNLIMITED)
 *         .build();
 * final StatementCode loop = Codes.whileLoop(
 *         Codes.localLessThan(0, 10L),
 *         Codes.incrementLocal(0, 1L));
 * final Completion completion = loop.execute(frame, context);
 * return completion + " i=" + frame.getLong(0) + " steps=" + context.stepsUsed();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Native stack</h2>
 * Composite closures call child closures on the Java stack. Guest nesting therefore consumes stack in proportion to
 * code nesting. Deep or untrusted programs should run through
 * {@link de.splatgames.aether.nodes.runtime.Evaluator}, whose evaluation thread has a larger configured stack and
 * converts native stack exhaustion to a call-depth abort.
 *
 * <h2>Thread safety</h2>
 * Every factory snapshots mutable inputs, validates all construction arguments immediately and returns a new code
 * object. Products retain only their construction arguments and do not mutate their own state. They may be shared when
 * supplied child code is safe to share; frames and execution contexts remain confined to their evaluation thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see StatementCode
 * @see de.splatgames.aether.nodes.runtime.frame.FrameLayout
 */
public final class Codes {

    /**
     * Prevents construction of the stateless factory container.
     */
    private Codes() {
    }

    /**
     * Builds a sequential statement block from a defensive array snapshot.
     *
     * <p>Statements run in order until one returns a completion other than {@link Completion#NORMAL}. An empty block
     * returns {@code NORMAL}. A child returning {@code null} violates the code contract and causes a
     * {@link NullPointerException} naming its index.
     *
     * @param statements the statements to snapshot in execution order
     * @return a new sequential block
     * @throws NullPointerException if {@code statements} or one of its elements is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static StatementCode block(@NotNull final StatementCode @NotNull ... statements) {
        Objects.requireNonNull(statements, "statements");
        final StatementCode[] snapshot = statements.clone();
        validateStatements(snapshot);
        return blockValidated(snapshot);
    }

    /**
     * Builds a sequential statement block from one list snapshot.
     *
     * <p>The list is read exactly once through {@link List#toArray(Object[])} and is never indexed. Statements run in
     * order until one returns a completion other than {@link Completion#NORMAL}. Later changes to the source list do
     * not affect the block.
     *
     * @param statements the statements to snapshot in execution order
     * @return a new sequential block
     * @throws NullPointerException if {@code statements} or one of its snapshotted elements is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static StatementCode block(@NotNull final List<? extends StatementCode> statements) {
        Objects.requireNonNull(statements, "statements");
        final StatementCode[] snapshot = statements.toArray(new StatementCode[0]);
        validateStatements(snapshot);
        return blockValidated(snapshot);
    }

    /**
     * Builds an unlabelled pre-test loop.
     *
     * @param condition the condition evaluated after each step charge
     * @param body the body executed while the condition is true
     * @return a new loop targeting {@link Frame#NO_LABEL}
     * @throws NullPointerException if {@code condition} or {@code body} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static StatementCode whileLoop(@NotNull final BooleanCode condition, @NotNull final StatementCode body) {
        return whileLoop(Frame.NO_LABEL, condition, body);
    }

    /**
     * Builds a labelled pre-test loop.
     *
     * <p>One step is charged before every condition evaluation. A matching continue clears the completion label and
     * starts the next iteration. A matching break clears the label and completes normally. Unmatched loop completions
     * and returns propagate unchanged.
     *
     * @param label {@link Frame#NO_LABEL} or a non-negative target label
     * @param condition the condition evaluated after each step charge
     * @param body the body executed while the condition is true
     * @return a new labelled loop
     * @throws NullPointerException if {@code condition} or {@code body} is {@code null}
     * @throws IllegalArgumentException if {@code label} is below {@link Frame#NO_LABEL}
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static StatementCode whileLoop(final int label,
                                          @NotNull final BooleanCode condition,
                                          @NotNull final StatementCode body) {
        validateLabel(label);
        Objects.requireNonNull(condition, "condition");
        Objects.requireNonNull(body, "body");
        return (frame, context) -> {
            while (true) {
                context.step();
                if (!condition.executeBoolean(frame, context)) {
                    return Completion.NORMAL;
                }
                final Completion completion = Objects.requireNonNull(
                        body.execute(frame, context), "body returned null");
                switch (completion) {
                    case NORMAL -> {
                    }
                    case CONTINUE -> {
                        if (ownsCompletion(frame, label)) {
                            frame.completionLabel(Frame.NO_LABEL);
                        } else {
                            return Completion.CONTINUE;
                        }
                    }
                    case BREAK -> {
                        if (ownsCompletion(frame, label)) {
                            frame.completionLabel(Frame.NO_LABEL);
                            return Completion.NORMAL;
                        }
                        return Completion.BREAK;
                    }
                    case RETURN -> {
                        return Completion.RETURN;
                    }
                }
            }
        };
    }

    /**
     * Builds an unlabelled post-test loop.
     *
     * @param body the body executed before the first condition test
     * @param condition the condition evaluated after each normally completed or consumed-continue body
     * @return a new loop targeting {@link Frame#NO_LABEL}
     * @throws NullPointerException if {@code body} or {@code condition} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static StatementCode doWhileLoop(@NotNull final StatementCode body,
                                            @NotNull final BooleanCode condition) {
        return doWhileLoop(Frame.NO_LABEL, body, condition);
    }

    /**
     * Builds a labelled post-test loop.
     *
     * <p>One step is charged before every body execution. A matching continue clears the completion label and then
     * evaluates the condition. A matching break clears the label and completes normally. Unmatched loop completions and
     * returns propagate unchanged.
     *
     * @param label {@link Frame#NO_LABEL} or a non-negative target label
     * @param body the body executed before each condition test
     * @param condition the condition evaluated after each normally completed or consumed-continue body
     * @return a new labelled loop
     * @throws NullPointerException if {@code body} or {@code condition} is {@code null}
     * @throws IllegalArgumentException if {@code label} is below {@link Frame#NO_LABEL}
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static StatementCode doWhileLoop(final int label,
                                            @NotNull final StatementCode body,
                                            @NotNull final BooleanCode condition) {
        validateLabel(label);
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(condition, "condition");
        return (frame, context) -> {
            while (true) {
                context.step();
                final Completion completion = Objects.requireNonNull(
                        body.execute(frame, context), "body returned null");
                switch (completion) {
                    case NORMAL -> {
                    }
                    case CONTINUE -> {
                        if (ownsCompletion(frame, label)) {
                            frame.completionLabel(Frame.NO_LABEL);
                        } else {
                            return Completion.CONTINUE;
                        }
                    }
                    case BREAK -> {
                        if (ownsCompletion(frame, label)) {
                            frame.completionLabel(Frame.NO_LABEL);
                            return Completion.NORMAL;
                        }
                        return Completion.BREAK;
                    }
                    case RETURN -> {
                        return Completion.RETURN;
                    }
                }
                if (!condition.executeBoolean(frame, context)) {
                    return Completion.NORMAL;
                }
            }
        };
    }

    /**
     * Builds a conditional statement without an else branch.
     *
     * @param condition the condition evaluated once
     * @param thenCode the statement executed when the condition is true
     * @return a new conditional that returns {@code NORMAL} for a false condition
     * @throws NullPointerException if {@code condition} or {@code thenCode} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static StatementCode ifThen(@NotNull final BooleanCode condition,
                                       @NotNull final StatementCode thenCode) {
        Objects.requireNonNull(condition, "condition");
        Objects.requireNonNull(thenCode, "thenCode");
        return (frame, context) -> condition.executeBoolean(frame, context)
                ? Objects.requireNonNull(thenCode.execute(frame, context), "thenCode returned null")
                : Completion.NORMAL;
    }

    /**
     * Builds a conditional statement with two branches.
     *
     * @param condition the condition evaluated once
     * @param thenCode the statement executed when the condition is true
     * @param otherwise the statement executed when the condition is false
     * @return a new conditional that preserves the selected branch's completion
     * @throws NullPointerException if any argument is {@code null}
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static StatementCode ifThenElse(@NotNull final BooleanCode condition,
                                           @NotNull final StatementCode thenCode,
                                           @NotNull final StatementCode otherwise) {
        Objects.requireNonNull(condition, "condition");
        Objects.requireNonNull(thenCode, "thenCode");
        Objects.requireNonNull(otherwise, "otherwise");
        return (frame, context) -> condition.executeBoolean(frame, context)
                ? Objects.requireNonNull(thenCode.execute(frame, context), "thenCode returned null")
                : Objects.requireNonNull(otherwise.execute(frame, context), "otherwise returned null");
    }

    /**
     * Builds a statement that evaluates and discards one object expression.
     *
     * @param expression the expression to evaluate
     * @return a new normally completing evaluation statement
     * @throws NullPointerException if {@code expression} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static StatementCode evaluate(@NotNull final ObjectCode expression) {
        Objects.requireNonNull(expression, "expression");
        return (frame, context) -> {
            expression.execute(frame, context);
            return Completion.NORMAL;
        };
    }

    /**
     * Builds an object-return statement.
     *
     * @param expression the expression whose nullable result is stored in the object return register
     * @return a new statement that returns {@link Completion#RETURN}
     * @throws NullPointerException if {@code expression} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static StatementCode returnValue(@NotNull final ObjectCode expression) {
        Objects.requireNonNull(expression, "expression");
        return (frame, context) -> {
            frame.returnValue(expression.execute(frame, context));
            return Completion.RETURN;
        };
    }

    /**
     * Builds a primitive-return statement.
     *
     * @param expression the expression whose result is stored in the primitive return register
     * @return a new statement that returns {@link Completion#RETURN}
     * @throws NullPointerException if {@code expression} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static StatementCode returnLong(@NotNull final LongCode expression) {
        Objects.requireNonNull(expression, "expression");
        return (frame, context) -> {
            frame.returnLong(expression.executeLong(frame, context));
            return Completion.RETURN;
        };
    }

    /**
     * Builds a break completion that always writes its target label.
     *
     * @param label {@link Frame#NO_LABEL} or a non-negative target label
     * @return a new break statement
     * @throws IllegalArgumentException if {@code label} is below {@link Frame#NO_LABEL}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static StatementCode breakLoop(final int label) {
        validateLabel(label);
        return (frame, context) -> {
            frame.completionLabel(label);
            return Completion.BREAK;
        };
    }

    /**
     * Builds a continue completion that always writes its target label.
     *
     * @param label {@link Frame#NO_LABEL} or a non-negative target label
     * @return a new continue statement
     * @throws IllegalArgumentException if {@code label} is below {@link Frame#NO_LABEL}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static StatementCode continueLoop(final int label) {
        validateLabel(label);
        return (frame, context) -> {
            frame.completionLabel(label);
            return Completion.CONTINUE;
        };
    }

    /**
     * Builds an object expression that brackets its body with one shadow-stack guest call.
     *
     * <p>Call entry occurs before the cleanup {@code try} block, so a rejected entry is never followed by an unmatched
     * exit. A successful body's exit runs even when the body throws. The same frame is passed through; a body that
     * needs a callee frame creates it itself. The body must leave call depth as it found it.
     *
     * @param site the reusable guest call-site descriptor
     * @param body the expression executed inside the entered call
     * @return a new call expression
     * @throws NullPointerException if {@code site} or {@code body} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static ObjectCode call(@NotNull final GuestCallSite site, @NotNull final ObjectCode body) {
        Objects.requireNonNull(site, "site");
        Objects.requireNonNull(body, "body");
        return (frame, context) -> {
            context.enterCall(site);
            try {
                return body.execute(frame, context);
            } finally {
                context.exitCall();
            }
        };
    }

    /**
     * Builds an object expression that returns one constant reference.
     *
     * @param value the constant value, including {@code null}
     * @return a new constant expression
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static ObjectCode constant(@Nullable final Object value) {
        return (frame, context) -> value;
    }

    /**
     * Builds a primitive expression that returns one constant {@code long}.
     *
     * @param value the constant value
     * @return a new constant primitive expression
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static LongCode constantLong(final long value) {
        return (frame, context) -> value;
    }

    /**
     * Builds an expression that reads one local object slot.
     *
     * @param slot the object-slot number in {@code 0..65535}
     * @return a new local object load
     * @throws IllegalArgumentException if {@code slot} is outside {@code 0..65535}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static ObjectCode local(final int slot) {
        validateSlot(slot);
        return (frame, context) -> frame.get(slot);
    }

    /**
     * Builds an expression that reads one local primitive slot.
     *
     * @param slot the primitive-slot number in {@code 0..65535}
     * @return a new local primitive load
     * @throws IllegalArgumentException if {@code slot} is outside {@code 0..65535}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static LongCode localLong(final int slot) {
        validateSlot(slot);
        return (frame, context) -> frame.getLong(slot);
    }

    /**
     * Builds an expression that reads one captured object slot from an enclosing frame.
     *
     * @param depth the number of parent links in {@code 1..65535}
     * @param slot the enclosing frame's object-slot number in {@code 0..65535}
     * @return a new captured object load
     * @throws IllegalArgumentException if {@code depth} or {@code slot} is outside its supported range
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static ObjectCode captured(final int depth, final int slot) {
        validateDepth(depth);
        validateSlot(slot);
        return (frame, context) -> frame.parent(depth).get(slot);
    }

    /**
     * Builds a statement that evaluates an expression and writes a local object slot.
     *
     * @param slot the object-slot number in {@code 0..65535}
     * @param value the expression producing the nullable value to store
     * @return a new normally completing object assignment
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code slot} is outside {@code 0..65535}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static StatementCode assignLocal(final int slot, @NotNull final ObjectCode value) {
        validateSlot(slot);
        Objects.requireNonNull(value, "value");
        return (frame, context) -> {
            frame.set(slot, value.execute(frame, context));
            return Completion.NORMAL;
        };
    }

    /**
     * Builds a statement that evaluates an expression and writes a local primitive slot.
     *
     * @param slot the primitive-slot number in {@code 0..65535}
     * @param value the expression producing the value to store
     * @return a new normally completing primitive assignment
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code slot} is outside {@code 0..65535}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static StatementCode assignLocalLong(final int slot, @NotNull final LongCode value) {
        validateSlot(slot);
        Objects.requireNonNull(value, "value");
        return (frame, context) -> {
            frame.setLong(slot, value.executeLong(frame, context));
            return Completion.NORMAL;
        };
    }

    /**
     * Builds a primitive-slot comparison against a constant.
     *
     * @param slot the primitive-slot number in {@code 0..65535}
     * @param constant the right-hand constant
     * @return a new expression testing {@code frame.getLong(slot) < constant}
     * @throws IllegalArgumentException if {@code slot} is outside {@code 0..65535}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static BooleanCode localLessThan(final int slot, final long constant) {
        validateSlot(slot);
        return (frame, context) -> frame.getLong(slot) < constant;
    }

    /**
     * Builds a wrapping increment of one local primitive slot.
     *
     * @param slot the primitive-slot number in {@code 0..65535}
     * @param delta the signed amount added with Java {@code long} wrapping semantics
     * @return a new normally completing increment statement
     * @throws IllegalArgumentException if {@code slot} is outside {@code 0..65535}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static StatementCode incrementLocal(final int slot, final long delta) {
        validateSlot(slot);
        return (frame, context) -> {
            frame.setLong(slot, frame.getLong(slot) + delta);
            return Completion.NORMAL;
        };
    }

    /**
     * Boxes a primitive {@code long} expression.
     *
     * @param expression the unboxed expression
     * @return a new object expression returning {@link Long#valueOf(long)}
     * @throws NullPointerException if {@code expression} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static ObjectCode boxed(@NotNull final LongCode expression) {
        Objects.requireNonNull(expression, "expression");
        return (frame, context) -> Long.valueOf(expression.executeLong(frame, context));
    }

    /**
     * Boxes a primitive {@code double} expression.
     *
     * @param expression the unboxed expression
     * @return a new object expression returning {@link Double#valueOf(double)}
     * @throws NullPointerException if {@code expression} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static ObjectCode boxedDouble(@NotNull final DoubleCode expression) {
        Objects.requireNonNull(expression, "expression");
        return (frame, context) -> Double.valueOf(expression.executeDouble(frame, context));
    }

    /**
     * Boxes a primitive boolean expression.
     *
     * @param expression the unboxed expression
     * @return a new object expression returning {@link Boolean#valueOf(boolean)}
     * @throws NullPointerException if {@code expression} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static ObjectCode boxedBoolean(@NotNull final BooleanCode expression) {
        Objects.requireNonNull(expression, "expression");
        return (frame, context) -> Boolean.valueOf(expression.executeBoolean(frame, context));
    }

    /**
     * Builds a block around an already snapshotted and validated statement array.
     *
     * @param statements the private validated snapshot
     * @return a new sequential block
     */
    @NotNull
    private static StatementCode blockValidated(@NotNull final StatementCode[] statements) {
        return (frame, context) -> {
            for (int index = 0; index < statements.length; index++) {
                final Completion completion = statements[index].execute(frame, context);
                if (completion == null) {
                    throw new NullPointerException("statements[" + index + "] returned null");
                }
                if (completion != Completion.NORMAL) {
                    return completion;
                }
            }
            return Completion.NORMAL;
        };
    }

    /**
     * Validates every element of a private statement snapshot.
     *
     * @param statements the private snapshot to validate
     * @throws NullPointerException if an element is {@code null}
     */
    private static void validateStatements(@NotNull final StatementCode[] statements) {
        for (int index = 0; index < statements.length; index++) {
            Objects.requireNonNull(statements[index], "statements[" + index + "]");
        }
    }

    /**
     * Reports whether the current completion label belongs to one loop.
     *
     * @param frame the frame containing the completion-label register
     * @param label the loop's validated label
     * @return {@code true} for an unlabelled completion or this loop's label
     */
    private static boolean ownsCompletion(@NotNull final Frame frame, final int label) {
        final int completionLabel = frame.completionLabel();
        return completionLabel == Frame.NO_LABEL || completionLabel == label;
    }

    /**
     * Validates a break or continue label at code-construction time.
     *
     * @param label the candidate label
     * @throws IllegalArgumentException if {@code label} is below {@link Frame#NO_LABEL}
     */
    private static void validateLabel(final int label) {
        if (label < Frame.NO_LABEL) {
            throw new IllegalArgumentException("label must be -1 or non-negative: " + label);
        }
    }

    /**
     * Validates a slot number at code-construction time.
     *
     * @param slot the candidate slot
     * @throws IllegalArgumentException if {@code slot} is outside {@code 0..65535}
     */
    private static void validateSlot(final int slot) {
        if (slot < 0 || slot >= SlotScope.MAX_SLOTS) {
            throw new IllegalArgumentException("slot must be in 0..65535: " + slot);
        }
    }

    /**
     * Validates a captured-frame depth at code-construction time.
     *
     * @param depth the candidate depth
     * @throws IllegalArgumentException if {@code depth} is outside {@code 1..65535}
     */
    private static void validateDepth(final int depth) {
        if (depth < 1 || depth > SlotScope.MAX_FUNCTION_DEPTH) {
            throw new IllegalArgumentException("depth must be in 1..65535: " + depth);
        }
    }
}
