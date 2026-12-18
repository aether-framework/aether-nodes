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

package de.splatgames.aether.nodes.driver;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Declares diagnostics produced by compiler-driver command-line processing, builds and build-tool integrations.
 *
 * <p>Constants are immutable and thread-safe. Additional driver diagnostics may be added in later releases, so a switch
 * over the enum requires a {@code default} branch when it must remain source-compatible.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum DriverCodes implements DiagnosticCode {

    /**
     * Reports an option spelling that is not declared by the option set.
     */
    UNKNOWN_OPTION(
            "AN0800",
            Severity.ERROR,
            "an option is not recognised",
            "unknown option {option}"),

    /**
     * Reports a value option at the end of the argument stream.
     */
    MISSING_OPTION_VALUE(
            "AN0801",
            Severity.ERROR,
            "an option is missing its value",
            "option {option} requires a value"),

    /**
     * Reports text rejected by an option's value parser.
     */
    INVALID_OPTION_VALUE(
            "AN0802",
            Severity.ERROR,
            "an option value is invalid",
            "invalid value {value} for option {option}: {reason}"),

    /**
     * Reports a repeated occurrence of an option declared with error repetition.
     */
    REPEATED_OPTION(
            "AN0803",
            Severity.ERROR,
            "an option is given more than once",
            "option {option} may be given only once"),

    /**
     * Reports an explicit value attached to a negated flag.
     */
    UNEXPECTED_OPTION_VALUE(
            "AN0804",
            Severity.ERROR,
            "an option does not take a value",
            "option {option} does not take a value"),

    /**
     * Reports an argument file that cannot supply tokens.
     */
    UNREADABLE_ARGUMENT_FILE(
            "AN0805",
            Severity.ERROR,
            "an argument file cannot be read",
            "cannot read argument file {path}: {reason}"),

    /**
     * Reports a physical line break inside a quoted argument-file token.
     */
    LINE_BREAK_IN_QUOTE(
            "AN0806",
            Severity.ERROR,
            "a quoted argument spans lines",
            "line break inside a quoted argument in {path} line {line}"),

    /**
     * Reports an argument-file token that attempts recursive expansion.
     */
    NESTED_ARGUMENT_FILE(
            "AN0807",
            Severity.ERROR,
            "an argument file names another argument file",
            "argument file {path} line {line} names another argument file {name}; "
                    + "nested argument files are not expanded"),

    /**
     * Reports an argument file that ends inside a quoted token.
     */
    UNTERMINATED_QUOTE(
            "AN0808",
            Severity.ERROR,
            "an argument file ends inside a quote",
            "unterminated quote at the end of argument file {path}"),

    /**
     * Reports a required option with no given value.
     */
    MISSING_REQUIRED_OPTION(
            "AN0809",
            Severity.ERROR,
            "a required option is missing",
            "missing required option {option}"),

    /**
     * Reports two given options declared as incompatible.
     */
    CONFLICTING_OPTIONS(
            "AN0810",
            Severity.ERROR,
            "two options cannot be combined",
            "options {first} and {second} cannot be combined"),

    /**
     * Reports a driver invocation that did not provide or discover input files.
     */
    NO_INPUT_FILES(
            "AN0811",
            Severity.ERROR,
            "no input files were given",
            "no input files"),

    /**
     * Reports an options environment variable that ends inside a quote.
     */
    UNTERMINATED_ENVIRONMENT_QUOTE(
            "AN0812",
            Severity.ERROR,
            "an options environment variable ends inside a quote",
            "unterminated quote in environment variable {variable}"),

    /**
     * Reports an input operand or declared source root that does not exist.
     */
    INPUT_NOT_FOUND(
            "AN0820",
            Severity.ERROR,
            "an input does not exist",
            "input {path} does not exist"),

    /**
     * Reports an input operand that is neither a regular file nor a directory.
     */
    INPUT_NOT_FILE_OR_DIRECTORY(
            "AN0821",
            Severity.ERROR,
            "an input is neither a file nor a directory",
            "input {path} is neither a regular file nor a directory"),

    /**
     * Reports a malformed or over-limit glob pattern.
     */
    INVALID_GLOB(
            "AN0822",
            Severity.ERROR,
            "a glob pattern is invalid",
            "invalid glob {glob}: {reason}"),

    /**
     * Reports one physical input file selected through two source roots.
     */
    DUPLICATE_UNIT_FILE(
            "AN0823",
            Severity.ERROR,
            "one file is found in two source roots",
            "file {path} is found in roots {first} and {second}"),

    /**
     * Reports an explicit input file outside the synthetic source root.
     */
    INPUT_OUTSIDE_ROOT(
            "AN0824",
            Severity.ERROR,
            "an input lies outside its source root",
            "path {path} is outside the source root {root}"),

    /**
     * Reports a directory symbolic link deliberately omitted from a source walk.
     */
    SKIPPED_DIRECTORY_LINK(
            "AN0825",
            Severity.WARNING,
            "a symbolic link to a directory was skipped",
            "skipped symbolic link to directory {path}"),

    /**
     * Reports an input whose metadata or directory contents cannot be read.
     */
    UNREADABLE_INPUT(
            "AN0826",
            Severity.ERROR,
            "an input cannot be read",
            "cannot read {path}: {reason}"),

    /**
     * Reports two portable output paths that collide under simple case folding.
     */
    OUTPUT_CASE_COLLISION(
            "AN0827",
            Severity.ERROR,
            "two outputs conflict by letter case",
            "outputs {first} and {second} conflict by letter case"),

    /**
     * Reports a selected file whose relative name cannot form a portable unit identity.
     */
    INVALID_UNIT_NAME(
            "AN0828",
            Severity.ERROR,
            "a file name cannot identify a unit",
            "file {path} cannot identify a unit: {reason}"),

    /**
     * Reports a source scan that discovers more units than its configured limit.
     */
    TOO_MANY_UNITS(
            "AN0829",
            Severity.ERROR,
            "the input unit limit was exceeded",
            "more than {limit} input units were found"),

    /**
     * Reports an output path that cannot be written to its file-system target.
     */
    UNWRITABLE_OUTPUT(
            "AN0835",
            Severity.ERROR,
            "an output cannot be written",
            "cannot write output {path}: {reason}"),

    /**
     * Reports two compile jobs that claim the same portable output path.
     */
    DUPLICATE_OUTPUT(
            "AN0836",
            Severity.BUG,
            "two jobs produce the same output",
            "jobs {first} and {second} both produce {path}"),

    /**
     * Reports an output path reserved by or structurally incompatible with its target.
     */
    INVALID_OUTPUT_PATH(
            "AN0837",
            Severity.BUG,
            "an output path is invalid for its target",
            "invalid output path {path}: {reason}"),

    /**
     * Reports a recorded stale output that cleanup could not safely remove.
     */
    STALE_OUTPUT_NOT_REMOVED(
            "AN0838",
            Severity.WARNING,
            "a stale output cannot be removed",
            "cannot remove stale output {path}: {reason}"),

    /**
     * Reports a missing-validity guarantee for the persisted output inventory.
     */
    UNREADABLE_OUTPUT_MANIFEST(
            "AN0839",
            Severity.WARNING,
            "the output manifest is unreadable",
            "output manifest {path} is unreadable"),

    /**
     * Reports a unit compiler that threw instead of reporting diagnostics.
     */
    INTERNAL_COMPILER_ERROR(
            "AN0850",
            Severity.BUG,
            "a compiler failed unexpectedly",
            "internal compiler error while compiling {unit}: {type}: {message}"),

    /**
     * Reports an internal error that followed errors already delivered by the build.
     */
    INTERNAL_ERROR_AFTER_ERRORS(
            "AN0851",
            Severity.BUG,
            "an internal error followed reported errors",
            "an internal error occurred after {count} had been reported"),

    /**
     * Reports an unexpected failure of the compiler driver outside a compile job.
     */
    INTERNAL_DRIVER_ERROR(
            "AN0852",
            Severity.BUG,
            "the compiler driver failed unexpectedly",
            "internal compiler error during {phase}: {type}: {message}"),

    /**
     * Reports a cache directory that cannot be opened, so the build runs without a cache.
     */
    UNUSABLE_BUILD_CACHE(
            "AN0853",
            Severity.WARNING,
            "the build cache is unusable",
            "build cache {path} is unusable ({reason}); continuing without cache"),

    /**
     * Reports a stored unit result that failed validation and was recompiled.
     */
    CORRUPT_CACHE_ENTRY(
            "AN0854",
            Severity.WARNING,
            "a cached result was corrupt",
            "cached result of {unit} was corrupt and has been rebuilt: {detail}"),

    /**
     * Reports a mismatch between a cached result and fresh compilation.
     */
    CACHE_VERIFICATION_FAILED(
            "AN0855",
            Severity.ERROR,
            "a cached result differs from a fresh compilation",
            "cached result of {unit} differs from a fresh compilation: {detail}"),

    /**
     * Reports a nondeterministically ordered collection supplied to an interface writer.
     */
    UNORDERED_INTERFACE_COLLECTION(
            "AN0857",
            Severity.BUG,
            "an interface codec wrote an unordered collection",
            "interface codec of {unit} wrote an unordered collection at {field}"),

    /**
     * Reports a planned external job whose named executor is not configured.
     */
    UNKNOWN_JOB_EXECUTOR(
            "AN0858",
            Severity.BUG,
            "a job names an unknown executor",
            "job {job} names the unknown executor {executor}"),

    /**
     * Reports a packaging or external build job that failed.
     */
    JOB_FAILED(
            "AN0859",
            Severity.ERROR,
            "a build job failed",
            "job {job} failed: {detail}"),

    /**
     * Reports a build stopped by cooperative cancellation.
     */
    COMPILATION_CANCELLED(
            "AN0860",
            Severity.ERROR,
            "compilation was cancelled",
            "compilation was cancelled"),

    /**
     * Reports a compiler job that exhausted the JVM heap.
     */
    OUT_OF_MEMORY(
            "AN0861",
            Severity.ERROR,
            "the compiler ran out of memory",
            "out of memory while compiling {unit}"),

    /**
     * Reports a compiler job that exhausted its platform-thread stack.
     */
    STACK_EXHAUSTED(
            "AN0862",
            Severity.ERROR,
            "the compiler exhausted its stack",
            "stack exhausted while compiling {unit}"),

    /**
     * Reports that platform file watching failed and the driver polls instead.
     */
    WATCH_UNAVAILABLE(
            "AN0870",
            Severity.WARNING,
            "file watching is unavailable",
            "file watching is unavailable ({reason}); polling every {interval}"),

    /**
     * Reports lost file events that make the driver rescan every watched input.
     */
    WATCH_OVERFLOW(
            "AN0871",
            Severity.INFO,
            "file events were lost",
            "too many file events; rescanning all inputs"),

    /**
     * Reports a Maven plugin class path without any compiler provider.
     */
    NO_COMPILER_PROVIDER(
            "AN0875",
            Severity.ERROR,
            "no compiler provider was found",
            "no Aether Nodes compiler was found on the plugin class path"),

    /**
     * Reports several compiler providers that match the plugin configuration.
     */
    AMBIGUOUS_COMPILER_PROVIDER(
            "AN0876",
            Severity.ERROR,
            "several compiler providers match",
            "several compilers were found: {compilers}; set the language parameter or keep one compiler on the plugin "
                    + "class path"),

    /**
     * Reports a configured language that no compiler provider on the plugin class path declares.
     */
    UNKNOWN_COMPILER_LANGUAGE(
            "AN0877",
            Severity.ERROR,
            "no compiler provider has the requested language",
            "no compiler for language {language} was found (available: {languages})"),

    /**
     * Reports a Maven plugin fork that could not run the compiler to completion.
     */
    FORKED_COMPILATION_FAILED(
            "AN0878",
            Severity.ERROR,
            "a forked compilation failed",
            "forked compilation failed: {detail}");

    /**
     * Stores the stable framework wire id.
     */
    @NotNull
    private final String id;

    /**
     * Stores the default severity.
     */
    @NotNull
    private final Severity severity;

    /**
     * Stores the short English condition summary.
     */
    @NotNull
    private final String summary;

    /**
     * Stores the parsed reusable message shape.
     */
    @NotNull
    private final MessageTemplate template;

    /**
     * Creates one immutable framework code declaration.
     *
     * @param id stable framework id
     * @param severity default severity
     * @param summary lower-case summary without a trailing period
     * @param template message pattern bound by driver diagnostics
     * @throws NullPointerException if an argument is {@code null}
     */
    DriverCodes(@NotNull final String id,
            @NotNull final Severity severity,
            @NotNull final String summary,
            @NotNull final String template) {
        this.id = Objects.requireNonNull(id, "id");
        this.severity = Objects.requireNonNull(severity, "severity");
        this.summary = Objects.requireNonNull(summary, "summary");
        this.template = MessageTemplate.of(Objects.requireNonNull(template, "template"));
    }

    /**
     * Returns the stable framework wire id.
     *
     * @return the declaring constant's stable {@code AN} identifier
     */
    @NotNull
    @Override
    public String id() {
        return this.id;
    }

    /**
     * Returns the reserved framework code space.
     *
     * @return {@link CodeSpace#FRAMEWORK}
     */
    @NotNull
    @Override
    public CodeSpace space() {
        return CodeSpace.FRAMEWORK;
    }

    /**
     * Returns the configured default severity.
     *
     * @return the declaring constant's configured severity
     */
    @NotNull
    @Override
    public Severity defaultSeverity() {
        return this.severity;
    }

    /**
     * Returns the stable short English condition summary.
     *
     * @return the declaring constant's configured summary
     */
    @NotNull
    @Override
    public String summary() {
        return this.summary;
    }

    /**
     * Returns the parsed template used by the declaring diagnostic.
     *
     * @return the non-null reusable template
     */
    @NotNull
    @Override
    public MessageTemplate template() {
        return this.template;
    }

    /**
     * Returns the stable wire representation.
     *
     * @return the same value as {@link #id()}
     */
    @NotNull
    @Override
    public String toString() {
        return this.id;
    }
}
