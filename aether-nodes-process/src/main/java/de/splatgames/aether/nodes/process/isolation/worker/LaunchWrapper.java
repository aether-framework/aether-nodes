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

package de.splatgames.aether.nodes.process.isolation.worker;

import de.splatgames.aether.nodes.process.exec.ProgramResolver;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Wraps the two-element host launch command in a caller-selected confinement program.
 *
 * <h2>Confinement wrapper</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=launchWrapper :
 * return LaunchWrapper.command(
 *         "bwrap",
 *         "--ro-bind", "/", "/",
 *         "--unshare-net",
 *         "--die-with-parent",
 *         "--");
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * The wrapper receives an unmodifiable command containing the Java executable and its private
 * {@code @argfile}. It is invoked exactly once on the launching thread. The returned command must be non-empty,
 * contain no null element, and contain no NUL character. A runtime exception or invalid result becomes
 * {@link WorkerFailure#LAUNCH_FAILED} rather than escaping the isolation operation.
 *
 * <p>A wrapper can provide operating-system confinement, but the host only records that one is configured; it does not
 * prove that the wrapper enforces a sandbox. Debugging and wrapping cannot be combined because a debugger port would
 * bypass common confinement policies.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see WorkerSpec
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface LaunchWrapper {

    /**
     * Produces the command passed to {@link ProcessBuilder}.
     *
     * @param command unmodifiable host command of Java executable and {@code @argfile}
     * @return non-empty command without null elements or NUL characters
     * @throws NullPointerException if {@code command} is {@code null}
     */
    @NotNull
    List<String> wrap(@NotNull @Unmodifiable final List<String> command);

    /**
     * Returns the shared identity wrapper.
     *
     * @return a wrapper that returns the same command-list instance
     */
    @NotNull
    @Contract(pure = true)
    static LaunchWrapper none() {
        return IdentityLaunchWrapper.instance();
    }

    /**
     * Creates a prefix wrapper from a program and fixed arguments.
     *
     * <p>The program is resolved against the parent environment when possible and otherwise retained verbatim so launch
     * failure is reported as a worker result. The resulting command is {@code [program, arguments..., command...]}.
     *
     * @param program non-empty program name or path without NUL
     * @param arguments fixed arguments without null elements or NUL
     * @return a new immutable prefix wrapper
     * @throws NullPointerException if {@code program}, {@code arguments}, or an element is {@code null}
     * @throws IllegalArgumentException if {@code program} is empty or any value contains NUL
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    static LaunchWrapper command(@NotNull final String program,
            @NotNull final String @NotNull ... arguments) {
        Objects.requireNonNull(program, "program");
        Objects.requireNonNull(arguments, "arguments");
        validate(program, "program", true);
        final List<String> fixed = new ArrayList<>(arguments.length);
        for (final String argument : arguments) {
            final String checked = Objects.requireNonNull(argument, "arguments contains null");
            validate(checked, "argument", false);
            fixed.add(checked);
        }
        final Path resolved = ProgramResolver.fromParentEnvironment().resolve(program);
        return new CommandLaunchWrapper(resolved == null ? program : resolved.toString(), fixed);
    }

    /**
     * Validates one factory string.
     *
     * @param value text to validate
     * @param name input name used in the exception
     * @param nonEmpty whether the empty string is forbidden
     * @throws IllegalArgumentException if a required value is empty or contains NUL
     */
    private static void validate(@NotNull final String value, @NotNull final String name, final boolean nonEmpty) {
        if (nonEmpty && value.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be empty");
        }
        if (value.indexOf('\0') >= 0) {
            throw new IllegalArgumentException(name + " must not contain NUL");
        }
    }
}

/**
 * Holds the shared identity wrapper without publishing a mutable interface field.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class IdentityLaunchWrapper implements LaunchWrapper {

    /**
     * Shared stateless identity wrapper.
     */
    @NotNull
    private static final IdentityLaunchWrapper INSTANCE = new IdentityLaunchWrapper();

    /**
     * Prevents construction outside the singleton holder.
     */
    private IdentityLaunchWrapper() {
    }

    /**
     * Returns the shared stateless instance.
     *
     * @return identity wrapper
     */
    @NotNull
    static IdentityLaunchWrapper instance() {
        return INSTANCE;
    }

    /**
     * Returns the exact immutable host command supplied by the launcher.
     *
     * @param command host command
     * @return {@code command} by identity
     * @throws NullPointerException if {@code command} is {@code null}
     */
    @NotNull
    @Override
    public List<String> wrap(@NotNull final List<String> command) {
        return Objects.requireNonNull(command, "command");
    }

    /**
     * Returns the stable identity-wrapper label.
     *
     * @return bounded wrapper text
     */
    @NotNull
    @Override
    public String toString() {
        return "LaunchWrapper[none]";
    }
}

/**
 * Prefixes the host command with one resolved program and an immutable argument list.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CommandLaunchWrapper implements LaunchWrapper {

    /**
     * Resolved or verbatim wrapper program.
     */
    @NotNull
    private final String program;

    /**
     * Immutable fixed arguments after the program.
     */
    @NotNull
    private final List<String> arguments;

    /**
     * Creates one immutable prefix wrapper.
     *
     * @param program resolved or verbatim program
     * @param arguments validated fixed arguments
     */
    CommandLaunchWrapper(@NotNull final String program, @NotNull final List<String> arguments) {
        this.program = program;
        this.arguments = List.copyOf(arguments);
    }

    /**
     * Prefixes the host command without mutating either input list.
     *
     * @param command unmodifiable host command
     * @return newly allocated immutable prefixed command
     * @throws NullPointerException if {@code command} is {@code null}
     */
    @NotNull
    @Override
    public List<String> wrap(@NotNull final List<String> command) {
        Objects.requireNonNull(command, "command");
        final List<String> result = new ArrayList<>(1 + this.arguments.size() + command.size());
        result.add(this.program);
        result.addAll(this.arguments);
        result.addAll(command);
        return List.copyOf(result);
    }

    /**
     * Returns a bounded description without exposing fixed argument values.
     *
     * @return wrapper program and argument count
     */
    @NotNull
    @Override
    public String toString() {
        final Path path = Path.of(this.program);
        final Path fileName = path.getFileName();
        final String name = fileName == null ? this.program : fileName.toString();
        return "LaunchWrapper[" + name + " + " + this.arguments.size() + " arguments]";
    }
}
