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

package de.splatgames.aether.nodes.examples.snippets.driver;

import de.splatgames.aether.nodes.driver.CompilerDriver;
import de.splatgames.aether.nodes.driver.CompilerDriverProvider;
import de.splatgames.aether.nodes.driver.CompilerIdentity;
import de.splatgames.aether.nodes.driver.DriverInvocation;
import de.splatgames.aether.nodes.driver.DriverMain;
import de.splatgames.aether.nodes.driver.DriverResult;
import de.splatgames.aether.nodes.driver.build.UnitContext;
import de.splatgames.aether.nodes.driver.build.UnitResult;
import de.splatgames.aether.nodes.driver.cache.BuildCache;
import de.splatgames.aether.nodes.driver.cache.Digest;
import de.splatgames.aether.nodes.driver.cli.OptionSet;
import de.splatgames.aether.nodes.driver.input.InputScanner;
import de.splatgames.aether.nodes.driver.output.OutputKind;
import de.splatgames.aether.nodes.driver.output.OutputPath;
import de.splatgames.aether.nodes.driver.output.OutputTarget;
import de.splatgames.aether.nodes.driver.watch.ChangeSource;
import de.splatgames.aether.nodes.driver.watch.WatchOptions;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

/**
 * Supplies complete public compiler-driver facade examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DriverSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private DriverSnippets() {
    }

    /**
     * Creates a level-one compiler driver for independent files.
     *
     * @return configured compiler driver
     */
    @NotNull
    public static CompilerDriver simpleCompilerDriver() {
        // @formatter:off
        // @start region="simpleCompilerDriver"
        final CompilerDriver driver = CompilerDriver.simple("calc", "1.0.0")
                .sourceExtension(".calc")
                .compileEach(DriverSnippets::compile)
                .anchor(DriverSnippets.class)
                .build();
        // @end
        // @formatter:on
        return driver;
    }

    /**
     * Creates a fully configured compiler driver.
     *
     * @return configured compiler driver
     */
    @NotNull
    public static CompilerDriver configuredCompilerDriver() {
        // @formatter:off
        // @start region="configuredCompilerDriver"
        final CompilerIdentity identity = new CompilerIdentity(
                "calc", "1.0.0", Digest.of(new byte[] {1}));
        final CompilerDriver driver = CompilerDriver.builder(identity)
                .options(OptionSet.standard())
                .sources(InputScanner.extensions(".calc"))
                .compiler(DriverSnippets::compile, null)
                .keyMaterial((options, key) -> key.put("dialect", "strict"))
                .output((options, directory) -> OutputTarget.directory(directory.resolve("out")))
                .cache((options, directory) -> BuildCache.inMemory(0))
                .build();
        // @end
        // @formatter:on
        return driver;
    }

    /**
     * Configures debounce and ignore behavior for watch-mode runs.
     *
     * @param identity immutable compiler identity
     * @return configured compiler driver
     */
    @NotNull
    public static CompilerDriver watchOptionsDriver(@NotNull final CompilerIdentity identity) {
        // @formatter:off
        // @start region="watchOptions"
        final WatchOptions watch = WatchOptions.defaults()
                .withDebounce(Duration.ofMillis(100))
                .withIgnored(List.of("**" + "/*~", "**" + "/generated/**"));
        final CompilerDriver driver = CompilerDriver.builder(identity)
                .sources(InputScanner.extensions(".calc"))
                .compiler(DriverSnippets::compile, null)
                .watchOptions(watch)
                .build();
        // @end
        // @formatter:on
        return driver;
    }

    /**
     * Selects an explicit one-second polling source for watch mode.
     *
     * @return immutable watch options
     */
    @NotNull
    public static WatchOptions pollingWatch() {
        // @formatter:off
        // @start region="pollingWatch"
        final WatchOptions polling = WatchOptions.defaults()
                .withChangeSource(() -> ChangeSource.polling(Duration.ofSeconds(1)));
        // @end
        // @formatter:on
        return polling;
    }

    /**
     * Runs an embedded version request through captured destinations.
     *
     * @param driver configured compiler driver
     * @param projectDirectory invocation working directory
     * @return complete result
     */
    @NotNull
    public static DriverResult runInvocation(@NotNull final CompilerDriver driver,
            @NotNull final Path projectDirectory) {
        // @formatter:off
        // @start region="runInvocation"
        final StringBuilder standardOut = new StringBuilder();
        final StringBuilder standardError = new StringBuilder();
        final DriverInvocation invocation = DriverInvocation.builder(List.of("--version"))
                .workingDirectory(projectDirectory)
                .stdout(standardOut)
                .stderr(standardError)
                .iceReportDirectory(projectDirectory.resolve("ice"))
                .build();
        final DriverResult result = driver.run(invocation);
        // @end
        // @formatter:on
        return result;
    }

    /**
     * Identifies compiler implementation bytes through an anchor class.
     *
     * @return compiler identity
     */
    @NotNull
    public static CompilerIdentity compilerIdentityOf() {
        // @formatter:off
        // @start region="compilerIdentityOf"
        final CompilerIdentity identity = CompilerIdentity.of(
                "calc", "1.0.0", DriverSnippets.class);
        // @end
        // @formatter:on
        return identity;
    }

    /**
     * Compiles one source to a sibling portable text output.
     *
     * @param context active unit context
     * @return no dependency interface
     */
    @NotNull
    private static UnitResult<Void> compile(@NotNull final UnitContext<Void> context) {
        final OutputPath output = OutputPath.of(context.unitId().path() + ".out");
        context.outputs().writeString(output, context.source().text().asString());
        context.artifact(output, OutputKind.SOURCE);
        return UnitResult.none();
    }

    /**
     * Creates the shared compiler used by provider and main examples.
     *
     * @return configured compiler driver
     */
    @NotNull
    private static CompilerDriver createCalcDriver() {
        return simpleCompilerDriver();
    }

    /**
     * Service-loader provider example.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings({"RequireJavadocComplete", "RequireMethodReturnNullness"})
    // @formatter:off
    // @start region="compilerDriverProvider"
    public static final class CalcProvider implements CompilerDriverProvider {
        /**
         * Creates a provider discovered through the standard service-loader protocol.
         */
        public CalcProvider() {
        }

        /**
         * Returns the language selected by this provider.
         *
         * @return provider language
         */
        @Override
        public String language() {
            return "calc";
        }

        /**
         * Creates a fresh configured driver.
         *
         * @return configured compiler driver
         */
        @Override
        public CompilerDriver create() {
            return createCalcDriver();
        }
    }
    // @end
    // @formatter:on

    /**
     * Application entry-point example.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings({"RequireJavadocComplete", "RequireParameterNullness"})
    // @formatter:off
    // @start region="driverMainEntry"
    public static final class Main {
        /**
         * Prevents construction of the entry-point holder.
         */
        private Main() {
        }

        /**
         * Runs the configured compiler and exits with its stable process status.
         *
         * @param args raw command-line arguments
         */
        public static void main(final String[] args) {
            DriverMain.exit(createCalcDriver(), args);
        }
    }
    // @end
    // @formatter:on
}
