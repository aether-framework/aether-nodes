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

package de.splatgames.aether.nodes.process.isolation.internal.worker;

import de.splatgames.aether.nodes.json.rpc.transport.TransportLimits;
import de.splatgames.aether.nodes.process.isolation.IsolationProtocol;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Holds validated process arguments that affect worker resource bounds.
 *
 * @param evaluationStackBytes requested evaluation-thread stack size in bytes
 * @param maxFrameBytes maximum received protocol frame size in bytes
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record WorkerArguments(long evaluationStackBytes, int maxFrameBytes) {

    /**
     * Smallest accepted evaluation stack request.
     */
    static final long MIN_EVALUATION_STACK_BYTES = 65_536L;

    /**
     * Largest accepted evaluation stack request: 16 GiB.
     */
    static final long MAX_EVALUATION_STACK_BYTES = 17_179_869_184L;

    /**
     * Smallest accepted protocol frame limit.
     */
    static final int MIN_FRAME_BYTES = 1_024;

    /**
     * Validates direct record construction.
     *
     * @throws IllegalArgumentException if either component lies outside its accepted range
     */
    @SuppressWarnings("RequireJavadocComplete")
    public WorkerArguments {
        if (evaluationStackBytes < MIN_EVALUATION_STACK_BYTES
                || evaluationStackBytes > MAX_EVALUATION_STACK_BYTES) {
            throw new IllegalArgumentException(
                    "evaluationStackBytes must be in [65536, 17179869184], but was " + evaluationStackBytes);
        }
        if (maxFrameBytes < MIN_FRAME_BYTES) {
            throw new IllegalArgumentException("maxFrameBytes must be in [1024, 2147483647], but was " + maxFrameBytes);
        }
    }

    /**
     * Parses optional decimal stack and frame limits.
     *
     * <p>Each option may occur at most once. Values contain ASCII digits only: signs, separators and empty values are
     * rejected. Unknown arguments are rejected rather than ignored.
     *
     * @param args worker command-line arguments
     * @return validated argument values with protocol defaults for absent options
     * @throws NullPointerException if {@code args} or an element is {@code null}
     * @throws IllegalArgumentException if an option is unknown, duplicated, malformed or out of range
     */
    @NotNull
    public static WorkerArguments parse(@NotNull final String @NotNull [] args) {
        Objects.requireNonNull(args, "args");
        long evaluationStack = IsolationProtocol.DEFAULT_EVALUATION_STACK_BYTES;
        int maxFrame = TransportLimits.DEFAULT_MAX_MESSAGE_BYTES;
        boolean stackSeen = false;
        boolean frameSeen = false;
        for (int index = 0; index < args.length; index++) {
            final String argument = Objects.requireNonNull(args[index], "args[" + index + "]");
            if (argument.startsWith(IsolationProtocol.EVALUATION_STACK_ARGUMENT)) {
                if (stackSeen) {
                    throw new IllegalArgumentException("duplicate argument " + argument);
                }
                stackSeen = true;
                final String value = argument.substring(IsolationProtocol.EVALUATION_STACK_ARGUMENT.length());
                evaluationStack = parseDecimal(argument, value);
                if (evaluationStack < MIN_EVALUATION_STACK_BYTES
                        || evaluationStack > MAX_EVALUATION_STACK_BYTES) {
                    throw new IllegalArgumentException("argument out of range: " + argument);
                }
            } else if (argument.startsWith(IsolationProtocol.MAX_FRAME_ARGUMENT)) {
                if (frameSeen) {
                    throw new IllegalArgumentException("duplicate argument " + argument);
                }
                frameSeen = true;
                final String value = argument.substring(IsolationProtocol.MAX_FRAME_ARGUMENT.length());
                final long parsed = parseDecimal(argument, value);
                if (parsed < MIN_FRAME_BYTES || parsed > Integer.MAX_VALUE) {
                    throw new IllegalArgumentException("argument out of range: " + argument);
                }
                maxFrame = (int) parsed;
            } else {
                throw new IllegalArgumentException("unknown worker argument: " + argument);
            }
        }
        return new WorkerArguments(evaluationStack, maxFrame);
    }

    /**
     * Parses one non-empty unsigned ASCII decimal value.
     *
     * @param argument complete argument used in failures
     * @param value decimal suffix
     * @return parsed non-negative long
     * @throws IllegalArgumentException if the suffix is empty, contains a non-digit or overflows
     */
    private static long parseDecimal(@NotNull final String argument, @NotNull final String value) {
        if (value.isEmpty()) {
            throw new IllegalArgumentException("missing decimal value: " + argument);
        }
        long parsed = 0;
        for (int index = 0; index < value.length(); index++) {
            final char character = value.charAt(index);
            if (character < '0' || character > '9') {
                throw new IllegalArgumentException("invalid decimal value: " + argument);
            }
            final int digit = character - '0';
            if (parsed > (Long.MAX_VALUE - digit) / 10) {
                throw new IllegalArgumentException("decimal value is too large: " + argument);
            }
            parsed = parsed * 10 + digit;
        }
        return parsed;
    }
}
