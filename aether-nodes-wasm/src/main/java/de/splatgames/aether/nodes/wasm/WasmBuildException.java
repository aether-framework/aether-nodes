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

package de.splatgames.aether.nodes.wasm;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.wasm.internal.DebugNames;
import de.splatgames.aether.nodes.wasm.type.ValType;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.io.Serial;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.StringJoiner;

/**
 * Reports an invalid WebAssembly module construction operation.
 *
 * <p>The message identifies the violated rule and, when available, the function, instruction-stream offset,
 * instruction, expected and actual stacks, and latest source mark. Limit failures additionally expose their structured
 * diagnostics.
 * The offset is relative to the first instruction byte and therefore excludes the locals vector.
 *
 * <p>Stack, mark and diagnostic context is transient because those value models are not serializable. After Java
 * deserialization the scalar context and message remain available while stack and diagnostic accessors return empty
 * lists and {@link #lastMark()} returns {@code null}. Instances are thread-safe after construction.
 *
 * <p>Its bounded stack rendering mirrors {@code StackText}; a formatting rule changed in one is changed in the other.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class WasmBuildException extends RuntimeException {

    /**
     * Serialization version for the stable scalar exception shape.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Debug name of the function whose body failed, when applicable.
     */
    @Nullable
    private final String functionName;

    /**
     * Instruction-stream offset, or {@code -1} outside a body.
     */
    private final int bodyOffset;

    /**
     * WebAssembly text name of the failing instruction, when applicable.
     */
    @Nullable
    private final String instruction;

    /**
     * Expected operand stack; absent after deserialization.
     */
    @Nullable
    private final transient List<ValType> expectedStack;

    /**
     * Actual operand stack; absent after deserialization.
     */
    @Nullable
    private final transient List<ValType> actualStack;

    /**
     * Latest source mark before the failure; absent after deserialization.
     */
    @Nullable
    private final transient Span lastMark;

    /**
     * Structured web-engine limit errors; absent after deserialization.
     */
    @Nullable
    private final transient List<Diagnostic> diagnostics;

    /**
     * Creates one exception with an already composed message and copied transient context.
     *
     * @param message the complete stable exception message
     * @param functionName the optional function debug name
     * @param bodyOffset the instruction-stream offset, or {@code -1}
     * @param instruction the optional WebAssembly text instruction name
     * @param expectedStack the expected stack snapshot
     * @param actualStack the actual stack snapshot
     * @param lastMark the optional latest source span
     * @param diagnostics the structured limit diagnostics
     * @throws NullPointerException if a required argument or list element is {@code null}
     */
    private WasmBuildException(@NotNull final String message,
            @Nullable final String functionName,
            final int bodyOffset,
            @Nullable final String instruction,
            @NotNull final List<ValType> expectedStack,
            @NotNull final List<ValType> actualStack,
            @Nullable final Span lastMark,
            @NotNull final List<Diagnostic> diagnostics) {
        super(Objects.requireNonNull(message, "message"));
        this.functionName = functionName;
        this.bodyOffset = bodyOffset;
        this.instruction = instruction;
        this.expectedStack = List.copyOf(expectedStack);
        this.actualStack = List.copyOf(actualStack);
        this.lastMark = lastMark;
        this.diagnostics = List.copyOf(diagnostics);
    }

    /**
     * Creates a context-free build failure.
     *
     * @param detail the complete failure detail
     * @return the new exception
     * @throws NullPointerException if {@code detail} is {@code null}
     */
    @ApiStatus.Internal
    @NotNull
    @Contract("_ -> new")
    public static WasmBuildException of(@NotNull final String detail) {
        return new WasmBuildException(
                Objects.requireNonNull(detail, "detail"), null, -1, null, List.of(), List.of(), null, List.of());
    }

    /**
     * Creates a function-body failure outside a particular instruction's stack check.
     *
     * @param detail the failure detail
     * @param functionName the arbitrary function debug name
     * @param bodyOffset the instruction-stream offset, or {@code -1} when unavailable
     * @param lastMark the optional latest source span
     * @return the new exception
     * @throws NullPointerException if {@code detail} or {@code functionName} is {@code null}
     */
    @ApiStatus.Internal
    @NotNull
    @Contract("_, _, _, _ -> new")
    public static WasmBuildException inBody(@NotNull final String detail,
            @NotNull final String functionName,
            final int bodyOffset,
            @Nullable final Span lastMark) {
        Objects.requireNonNull(detail, "detail");
        Objects.requireNonNull(functionName, "functionName");
        final String message = compose(detail, functionName, bodyOffset, null, List.of(), List.of(), lastMark);
        return new WasmBuildException(
                message, functionName, bodyOffset, null, List.of(), List.of(), lastMark, List.of());
    }

    /**
     * Creates a function-body failure for one checked instruction.
     *
     * @param detail the failure detail
     * @param functionName the optional arbitrary function debug name
     * @param bodyOffset the instruction-stream offset, or {@code -1} when unavailable
     * @param instruction the WebAssembly text instruction name
     * @param expected the expected stack, bottom first
     * @param actual the actual stack, bottom first
     * @param lastMark the optional latest source span
     * @return the new exception
     * @throws NullPointerException if a required argument or stack element is {@code null}
     */
    @ApiStatus.Internal
    @NotNull
    @Contract("_, _, _, _, _, _, _ -> new")
    public static WasmBuildException atInstruction(@NotNull final String detail,
            @Nullable final String functionName,
            final int bodyOffset,
            @NotNull final String instruction,
            @NotNull final List<ValType> expected,
            @NotNull final List<ValType> actual,
            @Nullable final Span lastMark) {
        Objects.requireNonNull(detail, "detail");
        Objects.requireNonNull(instruction, "instruction");
        final List<ValType> expectedCopy = List.copyOf(expected);
        final List<ValType> actualCopy = List.copyOf(actual);
        final String message = compose(
                detail, functionName, bodyOffset, instruction, expectedCopy, actualCopy, lastMark);
        return new WasmBuildException(
                message, functionName, bodyOffset, instruction, expectedCopy, actualCopy, lastMark, List.of());
    }

    /**
     * Creates a failed-build exception carrying web-engine limit diagnostics.
     *
     * @param errors the non-empty ordered error diagnostics
     * @return the new exception
     * @throws NullPointerException if {@code errors} or an element is {@code null}
     * @throws IllegalArgumentException if {@code errors} is empty
     */
    @ApiStatus.Internal
    @NotNull
    @Contract("_ -> new")
    public static WasmBuildException limits(@NotNull final List<Diagnostic> errors) {
        final List<Diagnostic> copy = List.copyOf(errors);
        if (copy.isEmpty()) {
            throw new IllegalArgumentException("limit errors must not be empty");
        }
        final int additional = copy.size() - 1;
        final String suffix = additional == 0
                ? ""
                : " (and " + additional + " more web engine limit violations)";
        final String detail = copy.getFirst().message().toPlainString() + suffix;
        return new WasmBuildException(detail, null, -1, null, List.of(), List.of(), null, copy);
    }

    /**
     * Returns the function debug name associated with the failure.
     *
     * @return the arbitrary unescaped name, or {@code null} outside a function body
     */
    @Nullable
    public String functionName() {
        return this.functionName;
    }

    /**
     * Returns the instruction-stream byte offset associated with the failure.
     *
     * @return the offset from the first instruction byte, or {@code -1} outside a body
     */
    public int bodyOffset() {
        return this.bodyOffset;
    }

    /**
     * Returns the WebAssembly text name of the failing instruction.
     *
     * @return the instruction name, or {@code null} when no instruction stack check failed
     */
    @Nullable
    public String instruction() {
        return this.instruction;
    }

    /**
     * Returns the expected operand stack in bottom-first order.
     *
     * @return an unmodifiable snapshot, empty for non-instruction failures and after deserialization
     */
    @NotNull
    public @Unmodifiable List<ValType> expectedStack() {
        if (this.expectedStack == null) {
            return List.of();
        }
        return this.expectedStack;
    }

    /**
     * Returns the actual operand stack in bottom-first order.
     *
     * @return an unmodifiable snapshot, empty for non-instruction failures and after deserialization
     */
    @NotNull
    public @Unmodifiable List<ValType> actualStack() {
        if (this.actualStack == null) {
            return List.of();
        }
        return this.actualStack;
    }

    /**
     * Returns the latest source mark preceding the failure.
     *
     * @return the source span, or {@code null} when none was recorded or after deserialization
     */
    @Nullable
    public Span lastMark() {
        return this.lastMark;
    }

    /**
     * Returns structured web-engine limit errors carried by the failure.
     *
     * @return the unmodifiable errors, empty for ordinary failures and after deserialization
     */
    @NotNull
    public @Unmodifiable List<Diagnostic> diagnostics() {
        if (this.diagnostics == null) {
            return List.of();
        }
        return this.diagnostics;
    }

    /**
     * Composes stable context parts around a build-failure detail.
     *
     * @param detail the main detail
     * @param functionName the optional function name
     * @param bodyOffset the optional non-negative offset
     * @param instruction the optional instruction name
     * @param expected the expected stack
     * @param actual the actual stack
     * @param lastMark the optional latest mark
     * @return the complete message
     */
    @NotNull
    private static String compose(@NotNull final String detail,
            @Nullable final String functionName,
            final int bodyOffset,
            @Nullable final String instruction,
            @NotNull final List<ValType> expected,
            @NotNull final List<ValType> actual,
            @Nullable final Span lastMark) {
        final List<String> parts = new ArrayList<>();
        if (functionName != null) {
            parts.add("function " + DebugNames.render(functionName));
        }
        if (bodyOffset >= 0) {
            parts.add("offset " + bodyOffset);
        }
        if (instruction != null) {
            parts.add("instruction " + instruction);
            parts.add("expected " + renderStack(expected));
            parts.add("actual " + renderStack(actual));
        }
        if (lastMark != null) {
            parts.add("last mark " + lastMark);
        }
        if (parts.isEmpty()) {
            return detail;
        }
        return detail + " (" + String.join(", ", parts) + ")";
    }

    /**
     * Renders at most the top sixteen stack entries while preserving bottom-first order.
     *
     * @param stack the stack to render
     * @return the bounded bracketed rendering
     */
    @ApiStatus.Internal
    @NotNull
    public static String renderStack(@NotNull final List<ValType> stack) {
        final int first = Math.max(0, stack.size() - 16);
        final StringJoiner values = new StringJoiner(" ");
        for (int index = first; index < stack.size(); index++) {
            values.add(stack.get(index).toString());
        }
        if (first > 0) {
            return "[... " + values + "]";
        }
        return "[" + values + "]";
    }
}
