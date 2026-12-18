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

package de.splatgames.aether.nodes.analysis.graph;

import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes pattern construction and policy compilation against a bounded reference matcher.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PathPolicyFuzzTest {

    /**
     * Maximum decoded combinator operations.
     */
    private static final int MAX_OPERATIONS = 64;

    /**
     * Maximum number of patterns retained on the decoder stack.
     */
    private static final int MAX_STACK_DEPTH = 32;

    /**
     * All 341 label paths of length zero through four.
     */
    @NotNull
    private static final List<List<TestLabels.Label4>> EXHAUSTIVE_PATHS = exhaustivePaths();

    @FuzzTest
    @DisplayName("bounded pattern programs agree with the reference matcher and compile deterministically")
    void fuzzPolicies(@NotNull final byte[] data) {
        try {
            verifyProgram(data);
        } catch (final IllegalArgumentException exception) {
            final String message = exception.getMessage();
            if (message == null
                    || !message.startsWith("path pattern too large: ")
                    && !message.startsWith("path pattern needs more than 1024 DFA states: ")) {
                throw new AssertionError("unexpected IllegalArgumentException", exception);
            }
        }
    }

    @Test
    @DisplayName("committed fuzz seeds decode to their intended pattern and limit shapes")
    void seedsDecodeToTheirShapes() {
        final byte[] lexical = bytes(
                0x02, 0x01, 0x05, 0x62, 0x07, 0x03, 0xFF,
                0x03, 0x00, 0x00, 0x01, 0x02, 0x01, 0x00);
        final Program lexicalProgram = Decoder.decode(lexical);
        final byte[] stateLimit = bytes(
                0x00, 0x32, 0x05, 0x11, 0x03, 0x32, 0x08, 0x03,
                0x08, 0x03, 0x08, 0x03, 0x08, 0x03, 0x03, 0xFF);
        final byte[] sizeLimit = sizeLimitSeed();
        final byte[] duplicateShare = bytes(0x00, 0x32, 0x08, 0x03, 0x05, 0xFF);

        assertAll(
                () -> assertThat(Decoder.decode(new byte[0]).pattern()).hasToString("()"),
                () -> assertThat(lexicalProgram.pattern()).hasToString("A* (B | C)?"),
                () -> assertThat(lexicalProgram.paths()).containsExactly(
                        List.of(TestLabels.Label4.A, TestLabels.Label4.A, TestLabels.Label4.B),
                        List.of(TestLabels.Label4.B, TestLabels.Label4.A)),
                () -> assertThat(Decoder.decode(duplicateShare).pattern())
                        .hasToString("((A | B) (A | B))*"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> compile(stateLimit))
                        .withMessageStartingWith("path pattern needs more than 1024 DFA states: "),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> Decoder.decode(sizeLimit))
                        .withMessageStartingWith("path pattern too large: "));
    }

    /**
     * Verifies all deterministic and language-equivalence invariants for one byte program.
     *
     * @param data the fuzz input
     */
    private static void verifyProgram(@NotNull final byte[] data) {
        final Program first = Decoder.decode(data);
        final ResolutionPolicy<TestLabels.Label4> policy = policy(first.pattern());
        if (policy.stateCount() < 1 || policy.stateCount() > ResolutionPolicy.MAX_STATES) {
            throw new AssertionError("state count outside policy limits: " + policy.stateCount());
        }
        for (final List<TestLabels.Label4> path : first.paths()) {
            assertMatchesReference(first.pattern(), policy, path);
        }
        for (final List<TestLabels.Label4> path : EXHAUSTIVE_PATHS) {
            assertMatchesReference(first.pattern(), policy, path);
        }
        PathAutomatonCompilerTest.assertAllStatesCoReachable(policy);

        final Program second = Decoder.decode(data);
        final ResolutionPolicy<TestLabels.Label4> repeated = policy(second.pattern());
        if (!first.pattern().equals(second.pattern())
                || first.pattern().hashCode() != second.pattern().hashCode()
                || !policy.automatonTable().equals(repeated.automatonTable())) {
            throw new AssertionError("repeated decoding or compilation was not deterministic");
        }
    }

    /**
     * Compares one DFA result with the structural reference matcher.
     *
     * @param pattern the source pattern
     * @param policy its compiled policy
     * @param path the path to match
     */
    private static void assertMatchesReference(@NotNull final PathPattern<TestLabels.Label4> pattern,
            @NotNull final ResolutionPolicy<TestLabels.Label4> policy,
            @NotNull final List<TestLabels.Label4> path) {
        final boolean expected = referenceAccepts(pattern, path);
        final boolean actual = policy.accepts(path);
        if (actual != expected) {
            throw new AssertionError(
                    "DFA/reference mismatch for " + pattern + " on " + path + ": " + actual + " != " + expected);
        }
    }

    /**
     * Compiles a decoded seed program with the standard four-label order.
     *
     * @param data the encoded program
     * @return the compiled policy
     */
    @NotNull
    private static ResolutionPolicy<TestLabels.Label4> compile(@NotNull final byte[] data) {
        return policy(Decoder.decode(data).pattern());
    }

    /**
     * Compiles one four-label pattern with the default label order.
     *
     * @param pattern the pattern to compile
     * @return the compiled policy
     */
    @NotNull
    private static ResolutionPolicy<TestLabels.Label4> policy(@NotNull final PathPattern<TestLabels.Label4> pattern) {
        return ResolutionPolicy.of(
                TestLabels.Label4.class,
                pattern,
                LabelOrder.builder(TestLabels.Label4.class).build());
    }

    /**
     * Matches a path by interpreting the construction tree with identity memoisation.
     *
     * @param pattern the pattern to interpret
     * @param path the complete label path
     * @return {@code true} when the pattern can consume the complete path
     */
    private static boolean referenceAccepts(@NotNull final PathPattern<TestLabels.Label4> pattern,
            @NotNull final List<TestLabels.Label4> path) {
        final IdentityHashMap<PathPattern<TestLabels.Label4>, List<Set<Integer>>> memo = new IdentityHashMap<>();
        return matchEnds(pattern, path, 0, memo).contains(path.size());
    }

    /**
     * Returns all end indexes reachable by matching one node from {@code start}.
     *
     * @param pattern the node to interpret
     * @param path the complete path
     * @param start the starting path index
     * @param memo identity-keyed results by node and start index
     * @return reachable end indexes
     */
    @NotNull
    private static Set<Integer> matchEnds(@NotNull final PathPattern<TestLabels.Label4> pattern,
            @NotNull final List<TestLabels.Label4> path,
            final int start,
            @NotNull final IdentityHashMap<PathPattern<TestLabels.Label4>, List<Set<Integer>>> memo) {
        List<Set<Integer>> byStart = memo.get(pattern);
        if (byStart == null) {
            byStart = new ArrayList<>(Collections.nCopies(path.size() + 1, null));
            memo.put(pattern, byStart);
        }
        final Set<Integer> known = byStart.get(start);
        if (known != null) {
            return known;
        }
        final LinkedHashSet<Integer> result = new LinkedHashSet<>();
        switch (pattern.kind()) {
            case PathPattern.EMPTY -> result.add(start);
            case PathPattern.SET -> {
                if (start < path.size() && pattern.labels().contains(path.get(start))) {
                    result.add(start + 1);
                }
            }
            case PathPattern.THEN -> {
                final PathPattern<TestLabels.Label4> left = Objects.requireNonNull(pattern.left());
                final PathPattern<TestLabels.Label4> right = Objects.requireNonNull(pattern.right());
                for (final int middle : matchEnds(left, path, start, memo)) {
                    result.addAll(matchEnds(right, path, middle, memo));
                }
            }
            case PathPattern.OR -> {
                result.addAll(matchEnds(Objects.requireNonNull(pattern.left()), path, start, memo));
                result.addAll(matchEnds(Objects.requireNonNull(pattern.right()), path, start, memo));
            }
            case PathPattern.STAR -> result.addAll(repetitionEnds(
                    Objects.requireNonNull(pattern.left()), path, Set.of(start), memo));
            case PathPattern.PLUS -> {
                final PathPattern<TestLabels.Label4> operand = Objects.requireNonNull(pattern.left());
                final Set<Integer> first = matchEnds(operand, path, start, memo);
                result.addAll(repetitionEnds(operand, path, first, memo));
            }
            case PathPattern.OPTIONAL -> {
                result.add(start);
                result.addAll(matchEnds(Objects.requireNonNull(pattern.left()), path, start, memo));
            }
            default -> throw new AssertionError("unknown path-pattern kind " + pattern.kind());
        }
        final Set<Integer> stored = Set.copyOf(result);
        byStart.set(start, stored);
        return stored;
    }

    /**
     * Computes a finite closure under repeated matches of one operand.
     *
     * @param operand the repeated operand
     * @param path the complete path
     * @param starts initial reachable indexes
     * @param memo identity-keyed node results
     * @return every index reachable after zero or more further repetitions
     */
    @NotNull
    private static Set<Integer> repetitionEnds(@NotNull final PathPattern<TestLabels.Label4> operand,
            @NotNull final List<TestLabels.Label4> path,
            @NotNull final Set<Integer> starts,
            @NotNull final IdentityHashMap<PathPattern<TestLabels.Label4>, List<Set<Integer>>> memo) {
        final LinkedHashSet<Integer> result = new LinkedHashSet<>(starts);
        final ArrayDeque<Integer> work = new ArrayDeque<>(starts);
        while (!work.isEmpty()) {
            final int current = work.removeFirst();
            for (final int end : matchEnds(operand, path, current, memo)) {
                if (result.add(end)) {
                    work.addLast(end);
                }
            }
        }
        return result;
    }

    /**
     * Builds all label paths with lengths from zero through four.
     *
     * @return 341 immutable paths in length-major order
     */
    @NotNull
    private static List<List<TestLabels.Label4>> exhaustivePaths() {
        final ArrayList<List<TestLabels.Label4>> result = new ArrayList<>();
        List<List<TestLabels.Label4>> frontier = List.of(List.of());
        result.addAll(frontier);
        for (int length = 1; length <= 4; length++) {
            final ArrayList<List<TestLabels.Label4>> next = new ArrayList<>();
            for (final List<TestLabels.Label4> prefix : frontier) {
                for (final TestLabels.Label4 label : TestLabels.Label4.values()) {
                    final ArrayList<TestLabels.Label4> path = new ArrayList<>(prefix);
                    path.add(label);
                    next.add(List.copyOf(path));
                }
            }
            frontier = List.copyOf(next);
            result.addAll(frontier);
        }
        return List.copyOf(result);
    }

    /**
     * Converts unsigned hexadecimal literals to a byte array.
     *
     * @param values values from zero through 255
     * @return their low bytes
     */
    @NotNull
    private static byte[] bytes(final int... values) {
        final byte[] result = new byte[values.length];
        for (int index = 0; index < values.length; index++) {
            result[index] = (byte) values[index];
        }
        return result;
    }

    /**
     * Creates the committed pattern-size-limit seed.
     *
     * @return one label followed by twelve duplicate-and-concatenate pairs
     */
    @NotNull
    private static byte[] sizeLimitSeed() {
        final byte[] result = new byte[2 + 24 + 1];
        result[0] = 0x00;
        result[1] = 0x01;
        int cursor = 2;
        for (int repetition = 0; repetition < 12; repetition++) {
            result[cursor++] = 0x08;
            result[cursor++] = 0x03;
        }
        result[cursor] = (byte) 0xFF;
        return result;
    }

    /**
     * Carries one decoded pattern and its trailing path examples.
     *
     * @param pattern the folded path pattern
     * @param paths the decoded paths
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Program(@NotNull PathPattern<TestLabels.Label4> pattern,
            @NotNull List<List<TestLabels.Label4>> paths) {
    }

    /**
     * Decodes a bounded front-to-back byte program without loading Jazzer's driver implementation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Decoder {

        /**
         * Input bytes consumed by this decoder.
         */
        @NotNull
        private final byte[] data;

        /**
         * Current front-to-back cursor.
         */
        private int cursor;

        /**
         * Requested number of trailing path examples.
         */
        private final int pathCount;

        /**
         * Starts decoding a defensive copy of one fuzz input.
         *
         * @param data the input bytes
         */
        private Decoder(@NotNull final byte[] data) {
            this.data = data.clone();
            if (this.data.length == 0) {
                this.pathCount = 0;
                this.cursor = 0;
            } else {
                this.pathCount = Byte.toUnsignedInt(this.data[0]) & 0x0F;
                this.cursor = 1;
            }
        }

        /**
         * Decodes one complete bounded program.
         *
         * @param data the input bytes
         * @return the pattern and all complete or truncated paths
         */
        @NotNull
        private static Program decode(@NotNull final byte[] data) {
            return new Decoder(data).decode();
        }

        /**
         * Runs operation decoding, folds the stack and consumes trailing paths.
         *
         * @return the decoded program
         */
        @NotNull
        private Program decode() {
            final ArrayList<PathPattern<TestLabels.Label4>> stack = new ArrayList<>();
            int operations = 0;
            while (this.cursor < this.data.length && operations < MAX_OPERATIONS) {
                final int instruction = Byte.toUnsignedInt(this.data[this.cursor++]);
                if (instruction == 0xFF) {
                    break;
                }
                operations++;
                this.apply(stack, instruction & 0x0F, instruction >>> 4 & 0x0F);
            }
            PathPattern<TestLabels.Label4> pattern = PathPattern.empty();
            if (!stack.isEmpty()) {
                pattern = stack.get(0);
                for (int index = 1; index < stack.size(); index++) {
                    pattern = pattern.then(stack.get(index));
                }
            }
            final ArrayList<List<TestLabels.Label4>> paths = new ArrayList<>();
            for (int index = 0; index < this.pathCount && this.cursor < this.data.length; index++) {
                final int requested = Byte.toUnsignedInt(this.data[this.cursor++]) & 0x07;
                final ArrayList<TestLabels.Label4> path = new ArrayList<>();
                for (int element = 0; element < requested && this.cursor < this.data.length; element++) {
                    final int ordinal = Byte.toUnsignedInt(this.data[this.cursor++]) & 0x03;
                    path.add(TestLabels.Label4.values()[ordinal]);
                }
                paths.add(List.copyOf(path));
            }
            return new Program(pattern, List.copyOf(paths));
        }

        /**
         * Applies one decoded operation when its operands and stack capacity permit it.
         *
         * @param stack the pattern operand stack
         * @param operation the low-nibble operation selector
         * @param argument the high-nibble argument
         */
        private void apply(@NotNull final ArrayList<PathPattern<TestLabels.Label4>> stack,
                final int operation,
                final int argument) {
            switch (operation) {
                case 0 -> this.push(stack, PathPattern.empty());
                case 1 -> this.push(stack, PathPattern.label(TestLabels.Label4.values()[argument & 3]));
                case 2 -> this.pushMask(stack, argument);
                case 3 -> this.binary(stack, true);
                case 4 -> this.binary(stack, false);
                case 5 -> this.unary(stack, PathPattern.STAR);
                case 6 -> this.unary(stack, PathPattern.PLUS);
                case 7 -> this.unary(stack, PathPattern.OPTIONAL);
                case 8 -> {
                    if (!stack.isEmpty() && stack.size() < MAX_STACK_DEPTH) {
                        stack.add(stack.getLast());
                    }
                }
                default -> {
                    // Unknown operation nibbles are explicit no-ops.
                }
            }
        }

        /**
         * Pushes a value when the bounded stack has room.
         *
         * @param stack the pattern stack
         * @param pattern the value to push
         */
        private void push(@NotNull final ArrayList<PathPattern<TestLabels.Label4>> stack,
                @NotNull final PathPattern<TestLabels.Label4> pattern) {
            if (stack.size() < MAX_STACK_DEPTH) {
                stack.add(pattern);
            }
        }

        /**
         * Pushes an any-of pattern for a nonzero four-bit mask.
         *
         * @param stack the pattern stack
         * @param mask the four-bit label mask
         */
        private void pushMask(@NotNull final ArrayList<PathPattern<TestLabels.Label4>> stack,
                final int mask) {
            if (mask == 0 || stack.size() >= MAX_STACK_DEPTH) {
                return;
            }
            final ArrayList<TestLabels.Label4> labels = new ArrayList<>();
            for (final TestLabels.Label4 label : TestLabels.Label4.values()) {
                if ((mask & 1 << label.ordinal()) != 0) {
                    labels.add(label);
                }
            }
            stack.add(PathPattern.anyOf(labels.toArray(TestLabels.Label4[]::new)));
        }

        /**
         * Replaces the top two operands with concatenation or union.
         *
         * @param stack the pattern stack
         * @param concatenate whether to concatenate instead of union
         */
        private void binary(@NotNull final ArrayList<PathPattern<TestLabels.Label4>> stack,
                final boolean concatenate) {
            if (stack.size() < 2) {
                return;
            }
            final PathPattern<TestLabels.Label4> right = stack.removeLast();
            final PathPattern<TestLabels.Label4> left = stack.removeLast();
            stack.add(concatenate ? left.then(right) : left.or(right));
        }

        /**
         * Replaces the top operand with one postfix operation.
         *
         * @param stack the pattern stack
         * @param kind the postfix node-kind constant
         */
        private void unary(@NotNull final ArrayList<PathPattern<TestLabels.Label4>> stack,
                final byte kind) {
            if (stack.isEmpty()) {
                return;
            }
            final PathPattern<TestLabels.Label4> operand = stack.removeLast();
            final PathPattern<TestLabels.Label4> result = switch (kind) {
                case PathPattern.STAR -> operand.star();
                case PathPattern.PLUS -> operand.plus();
                case PathPattern.OPTIONAL -> operand.optional();
                default -> throw new AssertionError("unknown postfix kind " + kind);
            };
            stack.add(result);
        }
    }
}
