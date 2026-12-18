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

package de.splatgames.aether.nodes.kit.jvmsig.print;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.kit.jvmsig.model.ArrayType;
import de.splatgames.aether.nodes.kit.jvmsig.model.ClassType;
import de.splatgames.aether.nodes.kit.jvmsig.model.JvmType;
import de.splatgames.aether.nodes.kit.jvmsig.model.PrimitiveType;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeArgument;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeVariable;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Objects;

/**
 * Reads the JVMS method-signature grammar iteratively and reports the first malformed range.
 *
 * <p>The JDK parser is recursive and accepts void in parameter and array-component positions. This reader uses an
 * explicit task stack, rejects those non-JVMS forms, consumes every UTF-16 unit at most once, and checks cancellation
 * before work and after each block of 256 consumed units.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SignatureReader {

    /**
     * Stable reason used for an absent opening method delimiter.
     */
    @NotNull
    private static final String EXPECTED_OPEN = "expected `(`";

    /**
     * Stable reason used for an absent or empty identifier.
     */
    @NotNull
    private static final String EXPECTED_IDENTIFIER = "expected an identifier";

    /**
     * Stable reason used after a formal type-parameter name.
     */
    @NotNull
    private static final String EXPECTED_COLON = "expected `:`";

    /**
     * Stable reason used when no legal type starts at the current unit.
     */
    @NotNull
    private static final String EXPECTED_TYPE = "expected a type signature";

    /**
     * Stable reason used after a class segment.
     */
    @NotNull
    private static final String EXPECTED_CLASS_END = "expected `.` or `;`";

    /**
     * Stable reason used after a type-variable identifier.
     */
    @NotNull
    private static final String EXPECTED_SEMICOLON = "expected `;`";

    /**
     * Stable reason used for non-throws suffix text.
     */
    @NotNull
    private static final String TRAILING_TEXT = "unexpected text after the signature";

    /**
     * Stable reason used whenever an expectation reaches end of input.
     */
    @NotNull
    private static final String UNEXPECTED_END = "unexpected end of signature";

    /**
     * Stable reason used for void in a JavaTypeSignature position.
     */
    @NotNull
    private static final String VOID_POSITION = "`V` is only allowed as the return type";

    /**
     * Stable reason used when an array run exceeds the JVM rank limit.
     */
    @NotNull
    private static final String ARRAY_DEPTH = "array type has more than 255 dimensions";

    /**
     * Stable reason used for an array in a throws signature.
     */
    @NotNull
    private static final String THROWN_TYPE = "a thrown type must be a class type or a type variable";

    /**
     * Complete input retained without normalization.
     */
    @NotNull
    private final String input;

    /**
     * Cooperative cancellation token.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Current UTF-16 offset.
     */
    private int position;

    /**
     * Number of units consumed since the last cancellation check.
     */
    private int consumedSinceCancellation;

    /**
     * First failure, or {@code null} while reading remains successful.
     */
    @Nullable
    private ReadFailure failure;

    /**
     * Creates one single-use reader.
     *
     * @param input complete method-signature string
     * @param cancellation cancellation token
     * @throws NullPointerException if an argument is {@code null}
     */
    private SignatureReader(@NotNull final String input, @NotNull final Cancellation cancellation) {
        this.input = Objects.requireNonNull(input, "input");
        this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
    }

    /**
     * Reads a complete method signature or returns its first failure.
     *
     * @param input complete method-signature string
     * @param cancellation cancellation token
     * @return exclusive success-or-failure result
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @throws IllegalStateException if an accepted grammar shape violates an internal model invariant
     */
    @NotNull
    static ReadResult read(@NotNull final String input, @NotNull final Cancellation cancellation) {
        final SignatureReader reader = new SignatureReader(input, cancellation);
        reader.cancellation.checkCancelled();
        try {
            final ReadMethod method = reader.readMethod();
            if (reader.failure != null) {
                return ReadResult.failure(reader.failure);
            }
            return ReadResult.success(Objects.requireNonNull(method, "read method"));
        } catch (final IllegalArgumentException exception) {
            throw new IllegalStateException("internal error while reading a JVM signature", exception);
        }
    }

    /**
     * Reads formal parameters, descriptor parameters, result, throws signatures, and end of input.
     *
     * @return successful method shape, or {@code null} after failure
     */
    @Nullable
    private ReadMethod readMethod() {
        final List<ReadTypeParameter> typeParameters = this.readTypeParameters();
        if (this.failure != null || !this.expect('(', EXPECTED_OPEN)) {
            return null;
        }
        final List<JvmType> parameters = new ArrayList<>();
        while (this.failure == null && !this.atEnd() && this.current() != ')') {
            final JvmType parameter = this.readType(Op.PARSE_JAVA);
            if (parameter != null) {
                parameters.add(parameter);
            }
        }
        if (this.failure != null || !this.expect(')', EXPECTED_TYPE)) {
            return null;
        }
        final JvmType result = this.readType(Op.PARSE_RESULT);
        if (result == null) {
            return null;
        }
        final List<JvmType> exceptions = new ArrayList<>();
        while (!this.atEnd() && this.current() == '^') {
            this.consume();
            if (this.atEnd()) {
                this.fail(UNEXPECTED_END, this.position, this.position);
                return null;
            }
            if (this.current() == '[') {
                this.failAtCurrent(THROWN_TYPE);
                return null;
            }
            final JvmType exception = this.readType(Op.PARSE_REFERENCE);
            if (exception == null) {
                return null;
            }
            exceptions.add(exception);
        }
        if (!this.atEnd()) {
            this.failAtCurrent(TRAILING_TEXT);
            return null;
        }
        return new ReadMethod(typeParameters, parameters, result, exceptions);
    }

    /**
     * Reads an optional non-empty formal type-parameter list.
     *
     * @return parameters in signature order
     */
    @NotNull
    private List<ReadTypeParameter> readTypeParameters() {
        if (this.atEnd() || this.current() != '<') {
            return List.of();
        }
        this.consume();
        final List<ReadTypeParameter> parameters = new ArrayList<>();
        while (this.failure == null && !this.atEnd() && this.current() != '>') {
            final String name = this.readIdentifier();
            if (name == null || !this.expect(':', EXPECTED_COLON)) {
                return List.of();
            }
            final JvmType classBound;
            if (!this.atEnd() && this.current() == ':') {
                classBound = null;
            } else {
                classBound = this.readType(Op.PARSE_REFERENCE);
                if (classBound == null) {
                    return List.of();
                }
            }
            final List<JvmType> interfaceBounds = new ArrayList<>();
            while (!this.atEnd() && this.current() == ':') {
                this.consume();
                final JvmType bound = this.readType(Op.PARSE_REFERENCE);
                if (bound == null) {
                    return List.of();
                }
                interfaceBounds.add(bound);
            }
            parameters.add(new ReadTypeParameter(name, classBound, interfaceBounds));
        }
        if (this.atEnd()) {
            this.fail(UNEXPECTED_END, this.position, this.position);
        } else if (parameters.isEmpty()) {
            this.failAtCurrent(EXPECTED_IDENTIFIER);
        } else {
            this.consume();
        }
        return List.copyOf(parameters);
    }

    /**
     * Reads one type with an explicit command and value stack.
     *
     * @param initial root parse mode
     * @return resolved type, or {@code null} after failure
     * @throws IllegalStateException if the task and value stacks become inconsistent
     */
    @Nullable
    private JvmType readType(@NotNull final Op initial) {
        final Deque<Task> tasks = new ArrayDeque<>();
        final Deque<JvmType> values = new ArrayDeque<>();
        tasks.push(new Task(initial, null, 0));
        while (!tasks.isEmpty() && this.failure == null) {
            final Task task = tasks.pop();
            switch (task.operation()) {
                case PARSE_JAVA, PARSE_RESULT, PARSE_REFERENCE ->
                        this.parseTypeStart(task.operation(), tasks, values);
                case WRAP_ARRAY -> {
                    final JvmType component = values.pop();
                    values.push(ArrayType.of(component, task.number()));
                }
                case CONTINUE_CLASS -> this.continueClass(
                        Objects.requireNonNull(task.classBuild(), "class build"), tasks, values);
                case PARSE_ARGUMENT -> this.parseArgument(
                        Objects.requireNonNull(task.classBuild(), "class build"), tasks);
                case ADD_EXACT, ADD_EXTENDS, ADD_SUPER -> this.addArgument(task, values);
                case AFTER_ARGUMENT -> this.afterArgument(
                        Objects.requireNonNull(task.classBuild(), "class build"), tasks);
            }
        }
        if (this.failure != null) {
            return null;
        }
        if (values.size() != 1) {
            throw new IllegalStateException("signature reader produced " + values.size() + " type values");
        }
        return values.pop();
    }

    /**
     * Reads one primitive, variable, class, or array prefix for a pending type.
     *
     * @param mode Java, result, or reference-only mode
     * @param tasks explicit task stack
     * @param values completed type values
     */
    private void parseTypeStart(@NotNull final Op mode,
            @NotNull final Deque<Task> tasks,
            @NotNull final Deque<JvmType> values) {
        if (this.atEnd()) {
            this.fail(UNEXPECTED_END, this.position, this.position);
            return;
        }
        if (this.current() == '[') {
            final int start = this.position;
            while (!this.atEnd() && this.current() == '[') {
                this.consume();
            }
            final int dimensions = this.position - start;
            if (dimensions > 255) {
                this.fail(ARRAY_DEPTH, start, this.position);
                return;
            }
            tasks.push(new Task(Op.WRAP_ARRAY, null, dimensions));
            tasks.push(new Task(Op.PARSE_JAVA, null, 0));
            return;
        }
        final char character = this.current();
        if (character == 'V') {
            if (mode == Op.PARSE_RESULT) {
                this.consume();
                values.push(PrimitiveType.VOID);
            } else if (mode == Op.PARSE_JAVA) {
                this.failAtCurrent(VOID_POSITION);
            } else {
                this.failAtCurrent(EXPECTED_TYPE);
            }
            return;
        }
        final PrimitiveType primitive = primitive(character);
        if (primitive != null) {
            if (mode == Op.PARSE_REFERENCE) {
                this.failAtCurrent(EXPECTED_TYPE);
            } else {
                this.consume();
                values.push(primitive);
            }
            return;
        }
        if (character == 'T') {
            this.consume();
            final String name = this.readIdentifier();
            if (name == null || !this.expect(';', EXPECTED_SEMICOLON)) {
                return;
            }
            values.push(new TypeVariable(name, ConstantDescs.CD_Object));
            return;
        }
        if (character == 'L') {
            this.consume();
            final String first = this.readIdentifier();
            if (first == null) {
                return;
            }
            final StringBuilder internalName = new StringBuilder(first);
            while (!this.atEnd() && this.current() == '/') {
                this.consume();
                final String segment = this.readIdentifier();
                if (segment == null) {
                    return;
                }
                internalName.append('/').append(segment);
            }
            final ClassBuild build = new ClassBuild(internalName.toString());
            tasks.push(new Task(Op.CONTINUE_CLASS, build, 0));
            return;
        }
        this.failAtCurrent(EXPECTED_TYPE);
    }

    /**
     * Continues a class segment through arguments, a member suffix, or its semicolon.
     *
     * @param build mutable class-chain assembly
     * @param tasks explicit task stack
     * @param values completed type values
     */
    private void continueClass(@NotNull final ClassBuild build,
            @NotNull final Deque<Task> tasks,
            @NotNull final Deque<JvmType> values) {
        if (this.atEnd()) {
            this.fail(UNEXPECTED_END, this.position, this.position);
            return;
        }
        switch (this.current()) {
            case '<' -> {
                if (build.hasArgumentGroup()) {
                    this.failAtCurrent(EXPECTED_CLASS_END);
                    return;
                }
                build.beginArgumentGroup();
                this.consume();
                if (this.atEnd()) {
                    this.fail(UNEXPECTED_END, this.position, this.position);
                } else if (this.current() == '>') {
                    this.failAtCurrent(EXPECTED_TYPE);
                } else {
                    tasks.push(new Task(Op.AFTER_ARGUMENT, build, 0));
                    tasks.push(new Task(Op.PARSE_ARGUMENT, build, 0));
                }
            }
            case '.' -> {
                build.completeSegment();
                this.consume();
                final String member = this.readIdentifier();
                if (member != null) {
                    build.member(member);
                    tasks.push(new Task(Op.CONTINUE_CLASS, build, 0));
                }
            }
            case ';' -> {
                build.completeSegment();
                this.consume();
                values.push(build.result());
            }
            default -> this.failAtCurrent(EXPECTED_CLASS_END);
        }
    }

    /**
     * Starts one exact or wildcard class type argument.
     *
     * @param build receiving class segment
     * @param tasks explicit task stack
     */
    private void parseArgument(@NotNull final ClassBuild build, @NotNull final Deque<Task> tasks) {
        if (this.atEnd()) {
            this.fail(UNEXPECTED_END, this.position, this.position);
            return;
        }
        switch (this.current()) {
            case '*' -> {
                this.consume();
                build.argument(TypeArgument.unbounded());
            }
            case '+' -> {
                this.consume();
                tasks.push(new Task(Op.ADD_EXTENDS, build, 0));
                tasks.push(new Task(Op.PARSE_REFERENCE, null, 0));
            }
            case '-' -> {
                this.consume();
                tasks.push(new Task(Op.ADD_SUPER, build, 0));
                tasks.push(new Task(Op.PARSE_REFERENCE, null, 0));
            }
            default -> {
                tasks.push(new Task(Op.ADD_EXACT, build, 0));
                tasks.push(new Task(Op.PARSE_REFERENCE, null, 0));
            }
        }
    }

    /**
     * Moves one completed nested type into its receiving argument list.
     *
     * @param task argument-completion task
     * @param values completed type values
     * @throws IllegalStateException if the task is not an argument-completion operation
     */
    private void addArgument(@NotNull final Task task, @NotNull final Deque<JvmType> values) {
        final JvmType type = values.pop();
        final TypeArgument argument = switch (task.operation()) {
            case ADD_EXACT -> TypeArgument.exact(type);
            case ADD_EXTENDS -> TypeArgument.extendsBound(type);
            case ADD_SUPER -> TypeArgument.superBound(type);
            default -> throw new IllegalStateException("not an argument completion: " + task.operation());
        };
        Objects.requireNonNull(task.classBuild(), "class build").argument(argument);
    }

    /**
     * Chooses another argument or resumes the class after the closing angle bracket.
     *
     * @param build receiving class segment
     * @param tasks explicit task stack
     */
    private void afterArgument(@NotNull final ClassBuild build, @NotNull final Deque<Task> tasks) {
        if (this.atEnd()) {
            this.fail(UNEXPECTED_END, this.position, this.position);
            return;
        }
        if (this.current() == '>') {
            this.consume();
            tasks.push(new Task(Op.CONTINUE_CLASS, build, 0));
        } else {
            tasks.push(new Task(Op.AFTER_ARGUMENT, build, 0));
            tasks.push(new Task(Op.PARSE_ARGUMENT, build, 0));
        }
    }

    /**
     * Reads one non-empty JVMS identifier without consuming its delimiter.
     *
     * @return identifier text, or {@code null} after failure
     */
    @Nullable
    private String readIdentifier() {
        final int start = this.position;
        while (!this.atEnd() && !isIdentifierDelimiter(this.current())) {
            this.consume();
        }
        if (this.position == start) {
            if (this.atEnd()) {
                this.fail(UNEXPECTED_END, this.position, this.position);
            } else {
                this.failAtCurrent(EXPECTED_IDENTIFIER);
            }
            return null;
        }
        return this.input.substring(start, this.position);
    }

    /**
     * Consumes one required delimiter or records a failure at the current position.
     *
     * @param expected required UTF-16 unit
     * @param reason reason used when another unit is present
     * @return whether the unit was consumed
     */
    private boolean expect(final char expected, @NotNull final String reason) {
        if (this.atEnd()) {
            this.fail(UNEXPECTED_END, this.position, this.position);
            return false;
        }
        if (this.current() != expected) {
            this.failAtCurrent(reason);
            return false;
        }
        this.consume();
        return true;
    }

    /**
     * Consumes one UTF-16 unit and checks cancellation after each complete block of 256 units.
     */
    private void consume() {
        this.position++;
        this.consumedSinceCancellation++;
        if (this.consumedSinceCancellation == 256) {
            this.cancellation.checkCancelled();
            this.consumedSinceCancellation = 0;
        }
    }

    /**
     * Records a reason over the current code point, preserving surrogate-pair spans.
     *
     * @param reason stable failure reason
     */
    private void failAtCurrent(@NotNull final String reason) {
        final int end = !this.atEnd() && Character.isHighSurrogate(this.current())
                && this.position + 1 < this.input.length()
                && Character.isLowSurrogate(this.input.charAt(this.position + 1))
                ? this.position + 2 : Math.min(this.position + 1, this.input.length());
        this.fail(reason, this.position, end);
    }

    /**
     * Stores the first failure.
     *
     * @param reason stable failure reason
     * @param start inclusive offset
     * @param end exclusive offset
     */
    private void fail(@NotNull final String reason, final int start, final int end) {
        if (this.failure == null) {
            this.failure = new ReadFailure(start, end, reason);
        }
    }

    /**
     * Returns the current UTF-16 unit.
     *
     * @return unit at {@link #position}
     */
    private char current() {
        return this.input.charAt(this.position);
    }

    /**
     * Reports whether every unit has been consumed.
     *
     * @return whether the cursor equals input length
     */
    private boolean atEnd() {
        return this.position == this.input.length();
    }

    /**
     * Maps one base-type signature unit to its model constant.
     *
     * @param character candidate descriptor unit
     * @return primitive constant, or {@code null}
     */
    @Nullable
    private static PrimitiveType primitive(final char character) {
        return switch (character) {
            case 'B' -> PrimitiveType.BYTE;
            case 'C' -> PrimitiveType.CHAR;
            case 'D' -> PrimitiveType.DOUBLE;
            case 'F' -> PrimitiveType.FLOAT;
            case 'I' -> PrimitiveType.INT;
            case 'J' -> PrimitiveType.LONG;
            case 'S' -> PrimitiveType.SHORT;
            case 'Z' -> PrimitiveType.BOOLEAN;
            default -> null;
        };
    }

    /**
     * Tests the exact delimiter set of a JVMS signature identifier.
     *
     * @param character candidate UTF-16 unit
     * @return whether the unit terminates an identifier
     */
    private static boolean isIdentifierDelimiter(final char character) {
        return character == '.' || character == ';' || character == '[' || character == '/'
                || character == '<' || character == '>' || character == ':';
    }

    /**
     * Enumerates parser tasks placed on the explicit work stack.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Op {

        /**
         * Parses a JavaTypeSignature and rejects void with the dedicated reason.
         */
        PARSE_JAVA,

        /**
         * Parses a Result, including void.
         */
        PARSE_RESULT,

        /**
         * Parses only a ReferenceTypeSignature.
         */
        PARSE_REFERENCE,

        /**
         * Wraps the next completed value in an array.
         */
        WRAP_ARRAY,

        /**
         * Continues one open class type.
         */
        CONTINUE_CLASS,

        /**
         * Parses one class type argument.
         */
        PARSE_ARGUMENT,

        /**
         * Adds an invariant argument.
         */
        ADD_EXACT,

        /**
         * Adds an upper-bounded argument.
         */
        ADD_EXTENDS,

        /**
         * Adds a lower-bounded argument.
         */
        ADD_SUPER,

        /**
         * Selects the next action after one argument.
         */
        AFTER_ARGUMENT
    }

    /**
     * Stores one work-stack command and its optional class assembly context.
     *
     * @param operation command kind
     * @param classBuild class assembly context, or {@code null}
     * @param number integer payload used by array wrapping
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Task(@NotNull Op operation, @Nullable ClassBuild classBuild, int number) {

        /**
         * Validates the operation reference.
         *
         * @throws NullPointerException if {@code operation} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Task {
            Objects.requireNonNull(operation, "operation");
        }
    }

    /**
     * Incrementally assembles one class signature across parameterized member segments.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ClassBuild {

        /**
         * Complete binary internal name through the current segment.
         */
        @NotNull
        private final StringBuilder internalName;

        /**
         * Arguments collected for the current segment.
         */
        @NotNull
        private final List<TypeArgument> arguments = new ArrayList<>();

        /**
         * Last completed class segment.
         */
        @Nullable
        private ClassType current;

        /**
         * Whether the current class segment already opened its one permitted argument group.
         */
        private boolean argumentGroupRead;

        /**
         * Starts the first class segment.
         *
         * @param internalName slash-separated package and first class segment
         * @throws NullPointerException if {@code internalName} is {@code null}
         */
        private ClassBuild(@NotNull final String internalName) {
            this.internalName = new StringBuilder(Objects.requireNonNull(internalName, "internalName"));
        }

        /**
         * Appends one type argument to the current segment.
         *
         * @param argument exact or wildcard argument
         * @throws NullPointerException if {@code argument} is {@code null}
         */
        private void argument(@NotNull final TypeArgument argument) {
            this.arguments.add(Objects.requireNonNull(argument, "argument"));
        }

        /**
         * Reports whether the current segment already opened its type-argument group.
         *
         * @return whether another group would violate the class-type grammar
         */
        private boolean hasArgumentGroup() {
            return this.argumentGroupRead;
        }

        /**
         * Marks the current segment as having opened its only type-argument group.
         */
        private void beginArgumentGroup() {
            this.argumentGroupRead = true;
        }

        /**
         * Freezes the current segment, retaining an outer only when generic information exists.
         */
        private void completeSegment() {
            final ClassDesc descriptor = ClassDesc.ofDescriptor("L" + this.internalName + ";");
            this.current = new ClassType(
                    this.current != null && this.current.isGeneric() ? this.current : null,
                    descriptor,
                    this.arguments);
            this.arguments.clear();
        }

        /**
         * Starts an immediate member segment after the previous segment has been completed.
         *
         * @param name member signature identifier
         * @throws NullPointerException if {@code name} is {@code null}
         */
        private void member(@NotNull final String name) {
            this.internalName.append('$').append(Objects.requireNonNull(name, "name"));
            this.argumentGroupRead = false;
        }

        /**
         * Returns the completed class type.
         *
         * @return final segment model
         */
        @NotNull
        private ClassType result() {
            return Objects.requireNonNull(this.current, "completed class type");
        }
    }
}
