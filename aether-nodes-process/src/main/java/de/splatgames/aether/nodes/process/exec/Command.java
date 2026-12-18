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

package de.splatgames.aether.nodes.process.exec;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Objects;

/**
 * Describes one immutable external-program invocation independently of execution limits and output routing.
 *
 * <p>A program name is resolved at start. A name containing a platform separator is treated as a path; another name is
 * searched in either the explicit search path or the parent's current {@code PATH}. The default working directory is a
 * fresh temporary directory per run, the default environment is {@link ProcessEnvironment#minimal()}, and default input
 * is {@link Stdin#empty()}. Arguments and path lists are defensively copied.
 *
 * <p>Selected argument indices can be redacted from {@link #toString()} and Nodes-generated diagnostic fields. Literal
 * occurrences in child stderr notes are also replaced. The JDK's own {@code java.lang.ProcessBuilder} logger is
 * independent and can expose arguments at trace level. Values deliberately retain identity equality. Instances are
 * immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Exec
 */
public final class Command {

    /**
     * Maximum bounded debug text length.
     */
    private static final int MAX_TO_STRING = 1_024;

    /**
     * Unresolved program name or path.
     */
    @NotNull
    private final String program;

    /**
     * Immutable argument list excluding the program.
     */
    @NotNull
    private final List<String> arguments;

    /**
     * Optional explicit working directory.
     */
    @Nullable
    private final Path directory;

    /**
     * Child environment policy.
     */
    @NotNull
    private final ProcessEnvironment environment;

    /**
     * Complete standard-input source.
     */
    @NotNull
    private final Stdin stdin;

    /**
     * Optional explicit resolver path.
     */
    @Nullable
    private final List<Path> searchPath;

    /**
     * Whether a trusted Windows batch script may be launched through {@code cmd.exe}.
     */
    private final boolean windowsShellScriptAllowed;

    /**
     * Redacted argument indices.
     */
    @NotNull
    private final BitSet redacted;

    /**
     * Creates one immutable command from already validated snapshots.
     *
     * @param program unresolved program
     * @param arguments immutable argument list
     * @param directory optional working directory
     * @param environment environment policy
     * @param stdin standard-input source
     * @param searchPath optional resolver path
     * @param windowsShellScriptAllowed whether Windows batch-script launch is allowed
     * @param redacted argument indices
     */
    private Command(@NotNull final String program,
            @NotNull final List<String> arguments,
            @Nullable final Path directory,
            @NotNull final ProcessEnvironment environment,
            @NotNull final Stdin stdin,
            @Nullable final List<Path> searchPath,
            final boolean windowsShellScriptAllowed,
            @NotNull final BitSet redacted) {
        this.program = program;
        this.arguments = arguments;
        this.directory = directory;
        this.environment = environment;
        this.stdin = stdin;
        this.searchPath = searchPath;
        this.windowsShellScriptAllowed = windowsShellScriptAllowed;
        this.redacted = (BitSet) redacted.clone();
    }

    /**
     * Creates a command from a program and varargs argument list.
     *
     * @param program the non-empty program name or path without NUL
     * @param arguments arguments without NUL
     * @return a new command with default directory, environment, input, and search path
     * @throws NullPointerException if {@code program}, {@code arguments}, or an element is {@code null}
     * @throws IllegalArgumentException if the program is empty or a program or argument contains NUL
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static Command of(@NotNull final String program, @NotNull final String @NotNull ... arguments) {
        Objects.requireNonNull(arguments, "arguments");
        final List<String> copied = new ArrayList<>(arguments.length);
        for (int index = 0; index < arguments.length; index++) {
            copied.add(requireArgument(arguments[index], index));
        }
        return create(program, copied);
    }

    /**
     * Creates a command from a program and list argument snapshot.
     *
     * @param program the non-empty program name or path without NUL
     * @param arguments arguments without NUL
     * @return a new command with default directory, environment, input, and search path
     * @throws NullPointerException if {@code program}, {@code arguments}, or an element is {@code null}
     * @throws IllegalArgumentException if the program is empty or a program or argument contains NUL
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static Command of(@NotNull final String program, @NotNull final List<String> arguments) {
        Objects.requireNonNull(arguments, "arguments");
        final List<String> copied = new ArrayList<>(arguments.size());
        for (int index = 0; index < arguments.size(); index++) {
            copied.add(requireArgument(arguments.get(index), index));
        }
        return create(program, copied);
    }

    /**
     * Returns a copy using an explicit working directory.
     *
     * <p>The directory must exist in the default file system when execution starts. A directory from another file
     * system settles the execution as {@link ExecOutcome.FailedToStart} with {@link StartFailure#IO_ERROR}.
     *
     * @param directory directory selected for execution
     * @return a new immutable command
     * @throws NullPointerException if {@code directory} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public Command withDirectory(@NotNull final Path directory) {
        return new Command(
                this.program,
                this.arguments,
                Objects.requireNonNull(directory, "directory"),
                this.environment,
                this.stdin,
                this.searchPath,
                this.windowsShellScriptAllowed,
                this.redacted);
    }

    /**
     * Returns a copy using a different child environment policy.
     *
     * @param environment policy resolved at each start
     * @return a new immutable command
     * @throws NullPointerException if {@code environment} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public Command withEnvironment(@NotNull final ProcessEnvironment environment) {
        return new Command(
                this.program,
                this.arguments,
                this.directory,
                Objects.requireNonNull(environment, "environment"),
                this.stdin,
                this.searchPath,
                this.windowsShellScriptAllowed,
                this.redacted);
    }

    /**
     * Returns a copy using a different complete standard-input source.
     *
     * @param stdin child input policy
     * @return a new immutable command
     * @throws NullPointerException if {@code stdin} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public Command withStdin(@NotNull final Stdin stdin) {
        return new Command(
                this.program,
                this.arguments,
                this.directory,
                this.environment,
                Objects.requireNonNull(stdin, "stdin"),
                this.searchPath,
                this.windowsShellScriptAllowed,
                this.redacted);
    }

    /**
     * Returns a copy whose bare program name is searched in the supplied directories in order.
     *
     * <p>Relative and empty entries are retained in the command snapshot but skipped by {@link ProgramResolver};
     * callers
     * should normally supply absolute paths.
     *
     * @param directories resolver directories in search order
     * @return a new immutable command
     * @throws NullPointerException if {@code directories} or an element is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public Command withSearchPath(@NotNull final List<Path> directories) {
        Objects.requireNonNull(directories, "directories");
        final List<Path> copied = new ArrayList<>(directories.size());
        for (final Path directory : directories) {
            copied.add(Objects.requireNonNull(directory, "directories contains null"));
        }
        return new Command(
                this.program,
                this.arguments,
                this.directory,
                this.environment,
                this.stdin,
                List.copyOf(copied),
                this.windowsShellScriptAllowed,
                this.redacted);
    }

    /**
     * Returns a copy that permits a trusted Windows batch script to run through {@code cmd.exe}.
     *
     * <p>Windows re-parses a {@code .bat} or {@code .cmd} command line in {@code cmd.exe}, so ordinary process quoting
     * cannot make an untrusted script safe. Even after opting in, the resolved script path or an argument containing
     * {@code "}, {@code %}, {@code ^}, {@code &}, {@code |}, {@code <}, {@code >}, {@code !}, carriage return, or line
     * feed settles as {@link ExecOutcome.FailedToStart} with {@link StartFailure#ARGUMENT_REJECTED} and {@code AN0780}.
     * Other whitespace, {@code *}, and {@code ?} values are quoted so a trusted script can read them through
     * {@code %~1}. A trusted script command line longer than 8,191 UTF-16 units settles as
     * {@link StartFailure#COMMAND_TOO_LONG}, because {@code cmd.exe} has a shorter limit than Windows process creation.
     * Starting {@code cmd.exe} itself is never refused and receives no metacharacter protection. The option has no
     * effect off Windows.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=allowWindowsShellScript :
     * final Command command = Command.of(script, "hello world")
     *         .allowWindowsShellScript();
     * return command;
     * }
     * <!-- @formatter:on -->
     *
     * @return a new immutable command with Windows batch-script launch enabled
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public Command allowWindowsShellScript() {
        return new Command(
                this.program,
                this.arguments,
                this.directory,
                this.environment,
                this.stdin,
                this.searchPath,
                true,
                this.redacted);
    }

    /**
     * Reports whether trusted Windows batch-script launch is enabled.
     *
     * @return {@code true} only after {@link #allowWindowsShellScript()}
     */
    @Contract(pure = true)
    public boolean windowsShellScriptAllowed() {
        return this.windowsShellScriptAllowed;
    }

    /**
     * Returns a copy that hides one argument from Nodes command strings and diagnostic fields.
     *
     * @param index zero-based argument index, excluding the program
     * @return a new immutable command
     * @throws IllegalArgumentException if {@code index} is outside the argument list
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public Command withRedactedArgument(
            @Range(from = 0, to = Integer.MAX_VALUE) final int index) {
        this.requireIndex(index);
        final BitSet copied = (BitSet) this.redacted.clone();
        copied.set(index);
        return new Command(
                this.program,
                this.arguments,
                this.directory,
                this.environment,
                this.stdin,
                this.searchPath,
                this.windowsShellScriptAllowed,
                copied);
    }

    /**
     * Returns the unresolved program name or path.
     *
     * @return the exact non-empty program spelling
     */
    @NotNull
    @Contract(pure = true)
    public String program() {
        return this.program;
    }

    /**
     * Returns the immutable arguments excluding the program.
     *
     * @return the argument snapshot in launch order
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<String> arguments() {
        return this.arguments;
    }

    /**
     * Returns the explicit working directory selection.
     *
     * @return the selected path, or {@code null} for a fresh temporary directory per run
     */
    @Nullable
    @Contract(pure = true)
    public Path directory() {
        return this.directory;
    }

    /**
     * Returns the child environment policy resolved at start.
     *
     * @return the immutable policy, {@link ProcessEnvironment#minimal()} by default
     */
    @NotNull
    @Contract(pure = true)
    public ProcessEnvironment environment() {
        return this.environment;
    }

    /**
     * Returns the complete standard-input selection.
     *
     * @return the immutable source, {@link Stdin#empty()} by default
     */
    @NotNull
    @Contract(pure = true)
    public Stdin stdin() {
        return this.stdin;
    }

    /**
     * Returns the explicit bare-name search path.
     *
     * @return the immutable ordered directories, or {@code null} to read the parent's {@code PATH} at start
     */
    @Nullable
    @Contract(pure = true)
    public @Unmodifiable List<Path> searchPath() {
        return this.searchPath;
    }

    /**
     * Reports whether one argument is hidden from Nodes strings and diagnostic fields.
     *
     * @param index zero-based argument index, excluding the program
     * @return {@code true} when the argument is redacted
     * @throws IllegalArgumentException if {@code index} is outside the argument list
     */
    @Contract(pure = true)
    public boolean isRedacted(@Range(from = 0, to = Integer.MAX_VALUE) final int index) {
        this.requireIndex(index);
        return this.redacted.get(index);
    }

    /**
     * Returns a bounded command line with selected arguments replaced by {@code <redacted>}.
     *
     * @return text of at most 1,024 UTF-16 units that never includes redacted values
     */
    @NotNull
    @Override
    public String toString() {
        final StringBuilder text = new StringBuilder("Command[").append(this.program);
        if (text.length() > MAX_TO_STRING - 3) {
            text.setLength(MAX_TO_STRING - 3);
            return text.append("...").toString();
        }
        for (int index = 0; index < this.arguments.size(); index++) {
            text.append(' ').append(this.redacted.get(index) ? "<redacted>" : this.arguments.get(index));
            if (text.length() > MAX_TO_STRING - 3) {
                text.setLength(MAX_TO_STRING - 3);
                return text.append("...").toString();
            }
        }
        return text.append(']').toString();
    }

    /**
     * Validates the program and completes default fields.
     *
     * @param program unresolved program
     * @param arguments validated copied arguments
     * @return a new default command
     * @throws NullPointerException if {@code program} is {@code null}
     * @throws IllegalArgumentException if {@code program} is empty or contains NUL
     */
    @NotNull
    private static Command create(@NotNull final String program, @NotNull final List<String> arguments) {
        Objects.requireNonNull(program, "program");
        if (program.isEmpty()) {
            throw new IllegalArgumentException("program must not be empty");
        }
        if (program.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("program contains NUL");
        }
        return new Command(
                program,
                List.copyOf(arguments),
                null,
                ProcessEnvironment.minimal(),
                Stdin.empty(),
                null,
                false,
                new BitSet());
    }

    /**
     * Validates one copied argument without placing its value in an exception message.
     *
     * @param argument candidate argument
     * @param index zero-based argument index
     * @return the unchanged non-null argument
     * @throws NullPointerException if {@code argument} is {@code null}
     * @throws IllegalArgumentException if the argument contains NUL
     */
    @NotNull
    private static String requireArgument(@Nullable final String argument, final int index) {
        Objects.requireNonNull(argument, "argument " + index);
        if (argument.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("argument " + index + " contains NUL");
        }
        return argument;
    }

    /**
     * Validates one public argument index.
     *
     * @param index candidate zero-based index
     * @throws IllegalArgumentException if the index lies outside the argument list
     */
    private void requireIndex(final int index) {
        if (index < 0 || index >= this.arguments.size()) {
            throw new IllegalArgumentException(
                    "index must be between 0 and " + (this.arguments.size() - 1) + ", but was " + index);
        }
    }
}
