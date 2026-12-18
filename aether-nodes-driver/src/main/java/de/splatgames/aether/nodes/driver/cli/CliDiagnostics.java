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

package de.splatgames.aether.nodes.driver.cli;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import de.splatgames.aether.nodes.driver.DriverCodes;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * Binds command-line values to driver diagnostic templates in one place.
 *
 * <p>Diagnostics are locationless because command lines and argument files are not source units. Origin notes retain
 * argument-file lines and environment-variable names without manufacturing source positions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CliDiagnostics {

    /**
     * Help text attached to a misspelling with one nearby declared option.
     */
    @NotNull
    private static final MessageTemplate SUGGESTION = MessageTemplate.of("a similar option exists: {suggestion}");

    /**
     * Prevents construction of the stateless diagnostic factory.
     */
    private CliDiagnostics() {
    }

    /**
     * Reports an unknown spelling and optionally attaches a nearby candidate.
     *
     * @param option spelling as written, without any attached value
     * @param origin origin of the spelling
     * @param suggestion closest visible spelling, or {@code null}
     * @return locationless {@code AN0800} diagnostic
     */
    @NotNull
    static Diagnostic unknown(@NotNull final String option,
            @NotNull final ValueOrigin origin,
            @Nullable final String suggestion) {
        final Diagnostic.Builder builder = Diagnostic.builder(
                DriverCodes.UNKNOWN_OPTION,
                DriverCodes.UNKNOWN_OPTION.template().bind(Arg.code("option", option)));
        final Diagnostic.Builder withSuggestion = suggestion == null ? builder : builder.child(Note.of(
                NoteKind.HELP,
                SUGGESTION.bind(Arg.code("suggestion", suggestion)),
                List.of()));
        return withOrigin(withSuggestion, origin).build();
    }

    /**
     * Reports a value-taking option at the end of the stream.
     *
     * @param option spelling as written
     * @param origin origin of the spelling
     * @return locationless {@code AN0801} diagnostic
     */
    @NotNull
    static Diagnostic missingValue(@NotNull final String option, @NotNull final ValueOrigin origin) {
        return withOrigin(Diagnostic.builder(
                DriverCodes.MISSING_OPTION_VALUE,
                DriverCodes.MISSING_OPTION_VALUE.template().bind(Arg.code("option", option))), origin).build();
    }

    /**
     * Reports raw value text rejected by an option parser.
     *
     * @param value raw value text
     * @param option option spelling as written
     * @param reason parser rejection reason
     * @param origin origin of the option spelling
     * @return locationless {@code AN0802} diagnostic
     */
    @NotNull
    static Diagnostic invalidValue(@NotNull final String value,
            @NotNull final String option,
            @NotNull final String reason,
            @NotNull final ValueOrigin origin) {
        return withOrigin(Diagnostic.builder(
                DriverCodes.INVALID_OPTION_VALUE,
                DriverCodes.INVALID_OPTION_VALUE.template().bind(
                        Arg.code("value", value),
                        Arg.code("option", option),
                        Arg.text("reason", reason))), origin).build();
    }

    /**
     * Reports a repeated single-occurrence option.
     *
     * @param option canonical long spelling
     * @param origin origin of the repeated occurrence
     * @return locationless {@code AN0803} diagnostic
     */
    @NotNull
    static Diagnostic repeated(@NotNull final String option, @NotNull final ValueOrigin origin) {
        return withOrigin(Diagnostic.builder(
                DriverCodes.REPEATED_OPTION,
                DriverCodes.REPEATED_OPTION.template().bind(Arg.code("option", option))), origin).build();
    }

    /**
     * Reports an attached value on a negated flag.
     *
     * @param option negated spelling without the attached value
     * @param origin origin of the spelling
     * @return locationless {@code AN0804} diagnostic
     */
    @NotNull
    static Diagnostic unexpectedValue(@NotNull final String option, @NotNull final ValueOrigin origin) {
        return withOrigin(Diagnostic.builder(
                DriverCodes.UNEXPECTED_OPTION_VALUE,
                DriverCodes.UNEXPECTED_OPTION_VALUE.template().bind(Arg.code("option", option))), origin).build();
    }

    /**
     * Reports an argument-file path, I/O, size, or decoding failure.
     *
     * @param path path text as written after {@code @}
     * @param reason concise failure reason
     * @param origin origin of the {@code @} token
     * @return locationless {@code AN0805} diagnostic
     */
    @NotNull
    static Diagnostic unreadableArgumentFile(@NotNull final String path,
            @NotNull final String reason,
            @NotNull final ValueOrigin origin) {
        return withOrigin(Diagnostic.builder(
                DriverCodes.UNREADABLE_ARGUMENT_FILE,
                DriverCodes.UNREADABLE_ARGUMENT_FILE.template().bind(
                        Arg.path("path", path),
                        Arg.text("reason", reason))), origin).build();
    }

    /**
     * Reports a raw physical line break inside a quoted file token.
     *
     * @param file file path as written
     * @param line one-based line containing the break
     * @return locationless {@code AN0806} diagnostic
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @NotNull
    static Diagnostic lineBreakInQuote(@NotNull final Path file, final int line) {
        Objects.requireNonNull(file, "file");
        return Diagnostic.builder(
                DriverCodes.LINE_BREAK_IN_QUOTE,
                DriverCodes.LINE_BREAK_IN_QUOTE.template().bind(
                        Arg.path("path", file.toString()),
                        Arg.number("line", line))).build();
    }

    /**
     * Reports a nested argument-file token.
     *
     * @param file containing file path as written
     * @param line one-based token start line
     * @param name nested file name after {@code @}
     * @return locationless {@code AN0807} diagnostic
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @NotNull
    static Diagnostic nestedArgumentFile(@NotNull final Path file,
            final int line,
            @NotNull final String name) {
        Objects.requireNonNull(file, "file");
        return Diagnostic.builder(
                DriverCodes.NESTED_ARGUMENT_FILE,
                DriverCodes.NESTED_ARGUMENT_FILE.template().bind(
                        Arg.path("path", file.toString()),
                        Arg.number("line", line),
                        Arg.path("name", name))).build();
    }

    /**
     * Reports end of file inside an open argument-file quote.
     *
     * @param file file path as written
     * @return locationless {@code AN0808} diagnostic
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @NotNull
    static Diagnostic unterminatedFileQuote(@NotNull final Path file) {
        Objects.requireNonNull(file, "file");
        return Diagnostic.builder(
                DriverCodes.UNTERMINATED_QUOTE,
                DriverCodes.UNTERMINATED_QUOTE.template().bind(Arg.path("path", file.toString()))).build();
    }

    /**
     * Reports a required key with no given occurrence.
     *
     * @param option canonical long spelling
     * @return locationless {@code AN0809} diagnostic
     */
    @NotNull
    static Diagnostic missingRequired(@NotNull final String option) {
        return Diagnostic.builder(
                DriverCodes.MISSING_REQUIRED_OPTION,
                DriverCodes.MISSING_REQUIRED_OPTION.template().bind(Arg.code("option", option))).build();
    }

    /**
     * Reports two effectively enabled incompatible options.
     *
     * @param first first canonical long spelling in declaration order
     * @param second second canonical long spelling in declaration order
     * @return locationless {@code AN0810} diagnostic
     */
    @NotNull
    static Diagnostic conflicting(@NotNull final String first, @NotNull final String second) {
        return Diagnostic.builder(
                DriverCodes.CONFLICTING_OPTIONS,
                DriverCodes.CONFLICTING_OPTIONS.template().bind(
                        Arg.code("first", first),
                        Arg.code("second", second))).build();
    }

    /**
     * Reports an options environment variable ending in a quote.
     *
     * @param variable environment-variable name
     * @return locationless {@code AN0812} diagnostic
     */
    @NotNull
    static Diagnostic unterminatedEnvironmentQuote(@NotNull final String variable) {
        return Diagnostic.builder(
                DriverCodes.UNTERMINATED_ENVIRONMENT_QUOTE,
                DriverCodes.UNTERMINATED_ENVIRONMENT_QUOTE.template().bind(
                        Arg.code("variable", variable))).build();
    }

    /**
     * Attaches the machine-independent origin detail relevant to user-facing command text.
     *
     * @param builder diagnostic under construction
     * @param origin token origin
     * @return the same builder, possibly with one note
     * @throws NullPointerException if {@code builder} or {@code origin} is {@code null}
     */
    @NotNull
    private static Diagnostic.Builder withOrigin(@NotNull final Diagnostic.Builder builder,
            @NotNull final ValueOrigin origin) {
        Objects.requireNonNull(builder, "builder");
        Objects.requireNonNull(origin, "origin");
        return switch (origin) {
            case ValueOrigin.ArgumentFile argumentFile -> builder.note(
                    "in @" + argumentFile.file() + " line " + argumentFile.line());
            case ValueOrigin.Environment environment -> builder.note(
                    "in environment variable " + environment.variable());
            case ValueOrigin.Api _, ValueOrigin.CommandLine _, ValueOrigin.Default _ -> builder;
        };
    }
}
