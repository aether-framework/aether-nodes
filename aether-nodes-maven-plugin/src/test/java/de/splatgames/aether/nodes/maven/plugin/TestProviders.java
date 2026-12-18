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

package de.splatgames.aether.nodes.maven.plugin;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.driver.CompilerDriver;
import de.splatgames.aether.nodes.driver.CompilerDriverProvider;
import de.splatgames.aether.nodes.driver.build.UnitContext;
import de.splatgames.aether.nodes.driver.build.UnitResult;
import de.splatgames.aether.nodes.driver.output.OutputKind;
import de.splatgames.aether.nodes.driver.output.OutputPath;
import org.apache.maven.plugin.logging.Log;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Supplies discoverable compiler providers and recording Maven seams to plugin tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TestProviders {

    /**
     * Names the service declaration written into temporary class realms.
     */
    private static final String SERVICE =
            "META-INF/services/de.splatgames.aether.nodes.driver.CompilerDriverProvider";

    /**
     * Prevents construction of the fixture holder.
     */
    private TestProviders() {
    }

    /**
     * Creates a temporary service realm listing provider classes in caller order.
     *
     * @param directory temporary class-path root
     * @param providers provider classes to declare
     * @return closeable child class realm
     * @throws IOException if the service declaration cannot be written
     */
    @NotNull
    static URLClassLoader realm(@NotNull final Path directory,
            @NotNull final Class<?> @NotNull ... providers) throws IOException {
        final List<String> names = new ArrayList<>(providers.length);
        for (final Class<?> provider : providers) {
            names.add(provider.getName());
        }
        return realmWithNames(directory, names);
    }

    /**
     * Creates a temporary service realm from literal provider binary names.
     *
     * @param directory temporary class-path root
     * @param names service declaration lines
     * @return closeable child class realm
     * @throws IOException if the service declaration cannot be written
     */
    @NotNull
    static URLClassLoader realmWithNames(@NotNull final Path directory,
            @NotNull final List<String> names) throws IOException {
        final Path service = directory.resolve(SERVICE);
        Files.createDirectories(service.getParent());
        Files.writeString(service, String.join("\n", names) + "\n", StandardCharsets.UTF_8);
        return new URLClassLoader(
                new URL[] {directory.toUri().toURL()},
                TestProviders.class.getClassLoader());
    }

    /**
     * Builds one simple file compiler with the shared deterministic fixture implementation.
     *
     * @param language driver language
     * @param extension selected source extension
     * @return immutable compiler driver
     */
    @NotNull
    private static CompilerDriver driver(@NotNull final String language, @NotNull final String extension) {
        return CompilerDriver.simple(language, "1.0.0")
                .sourceExtension(extension)
                .compileEach(TestProviders::compile)
                .anchor(TestProviders.class)
                .build();
    }

    /**
     * Compiles literal fixture commands into one output or one diagnostic.
     *
     * @param context active driver unit context
     * @return empty language-interface result
     * @throws Exception when the {@code throw} fixture requests an internal compiler failure
     */
    @NotNull
    private static UnitResult<Void> compile(@NotNull final UnitContext<Void> context) throws Exception {
        final String input = context.source().text().asString();
        if (input.equals("throw")) {
            throw new IllegalStateException("boom");
        }
        if (input.equals("error")) {
            context.diagnostics().emit(Diagnostic.error(context.source().span(), "bad"));
            return UnitResult.none();
        }
        if (input.equals("warn")) {
            context.diagnostics().emit(Diagnostic.warning(context.source().span(), "careful"));
        }
        final String outputText = input.equals("epoch")
                ? String.valueOf(context.environment("SOURCE_DATE_EPOCH"))
                : input;
        final OutputPath output = OutputPath.of(context.unitId().path() + ".out");
        context.outputs().writeString(output, outputText);
        context.artifact(output, OutputKind.SOURCE);
        return UnitResult.none();
    }

    /**
     * Declares the primary {@code calc} compiler fixture.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Calc implements CompilerDriverProvider {

        /**
         * Creates a discoverable provider.
         */
        public Calc() {
        }

        /**
         * Returns the fixture language.
         *
         * @return {@code calc}
         */
        @NotNull
        @Override
        public String language() {
            return "calc";
        }

        /**
         * Creates the shared calculator compiler.
         *
         * @return compiler for {@code .calc} files
         */
        @NotNull
        @Override
        public CompilerDriver create() {
            return driver("calc", ".calc");
        }
    }

    /**
     * Declares a second provider for the {@code calc} language.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class OtherCalc implements CompilerDriverProvider {

        /**
         * Creates a discoverable provider.
         */
        public OtherCalc() {
        }

        /**
         * Returns the shared fixture language.
         *
         * @return {@code calc}
         */
        @NotNull
        @Override
        public String language() {
            return "calc";
        }

        /**
         * Creates another calculator compiler.
         *
         * @return compiler for {@code .calc} files
         */
        @NotNull
        @Override
        public CompilerDriver create() {
            return driver("calc", ".calc");
        }
    }

    /**
     * Declares the independent {@code packets} compiler fixture.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Packets implements CompilerDriverProvider {

        /**
         * Creates a discoverable provider.
         */
        public Packets() {
        }

        /**
         * Returns the fixture language.
         *
         * @return {@code packets}
         */
        @NotNull
        @Override
        public String language() {
            return "packets";
        }

        /**
         * Creates the packet compiler fixture.
         *
         * @return compiler for {@code .pk} files
         */
        @NotNull
        @Override
        public CompilerDriver create() {
            return driver("packets", ".pk");
        }
    }

    /**
     * Violates the provider contract by returning no language.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class NullLanguage implements CompilerDriverProvider {

        /**
         * Creates the contract-violating fixture.
         */
        public NullLanguage() {
        }

        /**
         * Returns no language to exercise provider validation.
         *
         * @return {@code null}
         */
        @Nullable
        @Override
        public String language() {
            return null;
        }

        /**
         * Creates a valid driver that discovery never reaches.
         *
         * @return calculator compiler
         */
        @NotNull
        @Override
        public CompilerDriver create() {
            return driver("calc", ".calc");
        }
    }

    /**
     * Violates provider discovery by throwing while reporting its language.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class ThrowingLanguage implements CompilerDriverProvider {

        /**
         * Creates the language-failing fixture.
         */
        public ThrowingLanguage() {
        }

        /**
         * Always fails language reporting.
         *
         * @return no language
         * @throws IllegalStateException always
         */
        @NotNull
        @Override
        public String language() {
            throw new IllegalStateException("language reporting failed");
        }

        /**
         * Creates an unreachable fixture driver.
         *
         * @return calculator compiler
         */
        @NotNull
        @Override
        public CompilerDriver create() {
            return driver("calc", ".calc");
        }
    }

    /**
     * Violates provider creation by throwing after successful selection.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class ThrowingCreate implements CompilerDriverProvider {

        /**
         * Creates the driver-creation-failing fixture.
         */
        public ThrowingCreate() {
        }

        /**
         * Returns the fixture language.
         *
         * @return {@code calc}
         */
        @NotNull
        @Override
        public String language() {
            return "calc";
        }

        /**
         * Always fails driver creation.
         *
         * @return no driver
         * @throws IllegalStateException always
         */
        @NotNull
        @Override
        public CompilerDriver create() {
            throw new IllegalStateException("driver creation failed");
        }
    }

    /**
     * Violates provider creation by returning no driver after successful selection.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class NullDriver implements CompilerDriverProvider {

        /**
         * Creates the null-driver fixture.
         */
        public NullDriver() {
        }

        /**
         * Returns the fixture language.
         *
         * @return {@code calc}
         */
        @NotNull
        @Override
        public String language() {
            return "calc";
        }

        /**
         * Returns no driver to exercise provider validation.
         *
         * @return {@code null}
         */
        @Nullable
        @Override
        public CompilerDriver create() {
            return null;
        }
    }

    /**
     * Violates service construction by throwing from its public constructor.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Throwing implements CompilerDriverProvider {

        /**
         * Always fails service construction.
         *
         * @throws IllegalStateException always
         */
        public Throwing() {
            throw new IllegalStateException("provider construction failed");
        }

        /**
         * Returns the unreachable fixture language.
         *
         * @return {@code calc}
         */
        @NotNull
        @Override
        public String language() {
            return "calc";
        }

        /**
         * Creates an unreachable fixture driver.
         *
         * @return calculator compiler
         */
        @NotNull
        @Override
        public CompilerDriver create() {
            return driver("calc", ".calc");
        }
    }

    /**
     * Declares a language that differs from the driver identity it creates.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Mismatch implements CompilerDriverProvider {

        /**
         * Creates the identity-mismatch fixture.
         */
        public Mismatch() {
        }

        /**
         * Returns the provider-side language.
         *
         * @return {@code calc-x}
         */
        @NotNull
        @Override
        public String language() {
            return "calc-x";
        }

        /**
         * Creates a driver that reports {@code calc} instead.
         *
         * @return mismatching calculator compiler
         */
        @NotNull
        @Override
        public CompilerDriver create() {
            return driver("calc", ".calc");
        }
    }

    /**
     * Records Maven logging calls as stable level-text strings.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class RecordingLog implements Log {

        /**
         * Stores calls in invocation order.
         */
        @NotNull
        private final List<String> entries = new ArrayList<>();

        /**
         * Creates an empty recording log.
         */
        RecordingLog() {
        }

        /**
         * Returns an immutable snapshot of recorded calls.
         *
         * @return level-prefixed entries in call order
         */
        @NotNull
        @Unmodifiable
        List<String> entries() {
            return List.copyOf(this.entries);
        }

        /**
         * Reports debug logging as enabled for completeness.
         *
         * @return {@code true}
         */
        @Override
        public boolean isDebugEnabled() {
            return true;
        }

        /**
         * Records one debug message.
         *
         * @param content message text
         */
        @Override
        public void debug(@NotNull final CharSequence content) {
            this.record("DEBUG", content);
        }

        /**
         * Records one debug message and its failure.
         *
         * @param content message text
         * @param error associated failure
         */
        @Override
        public void debug(@NotNull final CharSequence content, @NotNull final Throwable error) {
            this.record("DEBUG", content + " | " + error);
        }

        /**
         * Records one debug failure.
         *
         * @param error failure to record
         */
        @Override
        public void debug(@NotNull final Throwable error) {
            this.record("DEBUG", error.toString());
        }

        /**
         * Reports information logging as enabled.
         *
         * @return {@code true}
         */
        @Override
        public boolean isInfoEnabled() {
            return true;
        }

        /**
         * Records one information message.
         *
         * @param content message text
         */
        @Override
        public void info(@NotNull final CharSequence content) {
            this.record("INFO", content);
        }

        /**
         * Records one information message and its failure.
         *
         * @param content message text
         * @param error associated failure
         */
        @Override
        public void info(@NotNull final CharSequence content, @NotNull final Throwable error) {
            this.record("INFO", content + " | " + error);
        }

        /**
         * Records one information failure.
         *
         * @param error failure to record
         */
        @Override
        public void info(@NotNull final Throwable error) {
            this.record("INFO", error.toString());
        }

        /**
         * Reports warning logging as enabled.
         *
         * @return {@code true}
         */
        @Override
        public boolean isWarnEnabled() {
            return true;
        }

        /**
         * Records one warning message.
         *
         * @param content message text
         */
        @Override
        public void warn(@NotNull final CharSequence content) {
            this.record("WARN", content);
        }

        /**
         * Records one warning message and its failure.
         *
         * @param content message text
         * @param error associated failure
         */
        @Override
        public void warn(@NotNull final CharSequence content, @NotNull final Throwable error) {
            this.record("WARN", content + " | " + error);
        }

        /**
         * Records one warning failure.
         *
         * @param error failure to record
         */
        @Override
        public void warn(@NotNull final Throwable error) {
            this.record("WARN", error.toString());
        }

        /**
         * Reports error logging as enabled.
         *
         * @return {@code true}
         */
        @Override
        public boolean isErrorEnabled() {
            return true;
        }

        /**
         * Records one error message.
         *
         * @param content message text
         */
        @Override
        public void error(@NotNull final CharSequence content) {
            this.record("ERROR", content);
        }

        /**
         * Records one error message and its failure.
         *
         * @param content message text
         * @param error associated failure
         */
        @Override
        public void error(@NotNull final CharSequence content, @NotNull final Throwable error) {
            this.record("ERROR", content + " | " + error);
        }

        /**
         * Records one error failure.
         *
         * @param error failure to record
         */
        @Override
        public void error(@NotNull final Throwable error) {
            this.record("ERROR", error.toString());
        }

        /**
         * Appends one stable level-text entry.
         *
         * @param level log level
         * @param content rendered message
         */
        private void record(@NotNull final String level, @NotNull final CharSequence content) {
            this.entries.add(level + '|' + content);
        }
    }

    /**
     * Records successful project output registrations in invocation order.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class RecordingOutputs implements ProjectOutputs {

        /**
         * Stores kind-path entries in registration order.
         */
        @NotNull
        private final List<String> registrations = new ArrayList<>();

        /**
         * Creates an empty registration recorder.
         */
        RecordingOutputs() {
        }

        /**
         * Returns an immutable snapshot of registrations.
         *
         * @return kind-prefixed absolute paths
         */
        @NotNull
        @Unmodifiable
        List<String> registrations() {
            return List.copyOf(this.registrations);
        }

        /**
         * Records a main source-root registration.
         *
         * @param directory registered directory
         */
        @Override
        public void addCompileSourceRoot(@NotNull final Path directory) {
            this.registrations.add("compile|" + directory);
        }

        /**
         * Records a test source-root registration.
         *
         * @param directory registered directory
         */
        @Override
        public void addTestCompileSourceRoot(@NotNull final Path directory) {
            this.registrations.add("test-compile|" + directory);
        }

        /**
         * Records a main resource registration.
         *
         * @param directory registered directory
         */
        @Override
        public void addResource(@NotNull final Path directory) {
            this.registrations.add("resource|" + directory);
        }

        /**
         * Records a test resource registration.
         *
         * @param directory registered directory
         */
        @Override
        public void addTestResource(@NotNull final Path directory) {
            this.registrations.add("test-resource|" + directory);
        }
    }
}
