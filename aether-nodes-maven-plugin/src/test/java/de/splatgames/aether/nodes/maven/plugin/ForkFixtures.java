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
import de.splatgames.aether.nodes.process.isolation.worker.ClassPath;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Supplies a Maven-independent compiler provider and realistic plugin realms to fork tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ForkFixtures {

    /**
     * Names the compiler-provider service declaration.
     */
    private static final String SERVICE =
            "META-INF/services/de.splatgames.aether.nodes.driver.CompilerDriverProvider";

    /**
     * Prevents construction of the fixture holder.
     */
    private ForkFixtures() {
    }

    /**
     * Creates a plugin-like realm containing the test class path except Maven API artifacts.
     *
     * <p>The service directory is first. Remaining entries preserve the current class path's order, which mirrors the
     * plugin realm while ensuring a worker cannot load Maven classes.
     *
     * @param directory temporary service-declaration root
     * @param providers provider classes to declare
     * @return closeable plugin-like realm
     * @throws IOException if the service declaration or a class-path URL cannot be created
     */
    @NotNull
    static URLClassLoader forkRealm(@NotNull final Path directory,
            @NotNull final Class<?> @NotNull ... providers) throws IOException {
        final List<String> names = new ArrayList<>(providers.length);
        for (final Class<?> provider : providers) {
            names.add(provider.getName());
        }
        final Path service = directory.resolve(SERVICE);
        Files.createDirectories(service.getParent());
        Files.writeString(service, String.join("\n", names) + "\n", StandardCharsets.UTF_8);

        final List<URL> urls = new ArrayList<>();
        urls.add(directory.toUri().toURL());
        for (final Path entry : ClassPath.current().entries()) {
            if (!containsMavenPath(entry)) {
                urls.add(entry.toUri().toURL());
            }
        }
        return new URLClassLoader(urls.toArray(URL[]::new), ForkFixtures.class.getClassLoader());
    }

    /**
     * Detects the repository-path segment sequence used by every Maven API artifact.
     *
     * @param path class-path entry
     * @return whether three consecutive names are {@code org/apache/maven}
     */
    private static boolean containsMavenPath(@NotNull final Path path) {
        for (int index = 0; index + 2 < path.getNameCount(); index++) {
            if (path.getName(index).toString().equals("org")
                    && path.getName(index + 1).toString().equals("apache")
                    && path.getName(index + 2).toString().equals("maven")) {
                return true;
            }
        }
        return false;
    }

    /**
     * Declares the compiler provider loaded by the real worker JVM tests.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Probe implements CompilerDriverProvider {

        /**
         * Creates a discoverable probe provider.
         */
        public Probe() {
        }

        /**
         * Returns the fixture language.
         *
         * @return {@code probe}
         */
        @NotNull
        @Override
        public String language() {
            return "probe";
        }

        /**
         * Creates a deterministic file compiler for the fork boundary tests.
         *
         * @return compiler for {@code .probe} files
         */
        @NotNull
        @Override
        public CompilerDriver create() {
            return CompilerDriver.simple("probe", "1.0.0")
                    .sourceExtension(".probe")
                    .compileEach(Probe::compile)
                    .anchor(Probe.class)
                    .build();
        }

        /**
         * Compiles one fixture command into an output or diagnostic.
         *
         * @param context active unit context
         * @return empty language-interface result
         * @throws Exception when the {@code throw} command requests an internal failure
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
            final String output = switch (input) {
                case "epoch" -> String.valueOf(context.environment("SOURCE_DATE_EPOCH"));
                case "heap" -> Long.toString(Runtime.getRuntime().maxMemory());
                case "maven" -> mavenPresence();
                default -> input;
            };
            final OutputPath path = OutputPath.of(context.unitId().path() + ".out");
            context.outputs().writeString(path, output);
            context.artifact(path, OutputKind.SOURCE);
            return UnitResult.none();
        }

        /**
         * Reports whether the worker application loader can see Maven's logging API.
         *
         * @return {@code present} when Maven leaked into the worker, otherwise {@code absent}
         */
        @NotNull
        private static String mavenPresence() {
            try {
                Class.forName(
                        "org.apache.maven.plugin.logging.Log",
                        false,
                        Probe.class.getClassLoader());
                return "present";
            } catch (final ClassNotFoundException _) {
                return "absent";
            }
        }
    }
}
