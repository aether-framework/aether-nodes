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

/**
 * Runs Aether Nodes compilers inside Maven builds.
 *
 * <p>A language compiler is supplied as a dependency of the plugin declaration, rather than as a project dependency.
 * Its artifact registers a {@link de.splatgames.aether.nodes.driver.CompilerDriverProvider} in
 * {@code META-INF/services/de.splatgames.aether.nodes.driver.CompilerDriverProvider}. A single provider is selected
 * automatically; the {@code language} parameter or {@code aether.nodes.language} property selects among several.
 *
 * <p>The {@code compile} goal runs in {@code generate-sources}; {@code test-compile} runs in
 * {@code generate-test-sources} and also honours {@code maven.test.skip}. By default, sources are read from
 * {@code src/main/<language>} or {@code src/test/<language>}. The {@code sourceDirectories}, {@code includes},
 * {@code excludes}, and {@code arguments} parameters customize inputs and driver arguments. Empty argument elements are
 * ignored because Maven injects them as {@code null}; Maven also trims parameter text.
 *
 * <p>The {@code outputKind} parameter defaults to {@link OutputKindParameter#SOURCES}. Generated sources go below the
 * build directory and are registered as compile or test-compile roots. {@link OutputKindParameter#CLASSES} publishes
 * into the corresponding classes directory without registering another root. {@link OutputKindParameter#RESOURCES}
 * writes below the build directory and registers a resource or test-resource directory. Each execution stages compiler
 * output below {@code ${project.build.directory}/aether-nodes}, keeping driver bookkeeping out of Maven-visible output
 * directories. {@code outputDirectory} overrides the selected default. {@code cacheDirectory} defaults to
 * {@code ${project.build.directory}/aether-nodes/cache}.
 *
 * <p>{@code skip}, {@code failOnWarning}, and {@code verbose} have the corresponding
 * {@code aether.nodes.skip}, {@code aether.nodes.failOnWarning}, and {@code aether.nodes.verbose} properties.
 * {@code outputTimestamp} defaults to {@code ${project.build.outputTimestamp}} and is passed to the compiler as
 * {@code SOURCE_DATE_EPOCH} when present.
 *
 * <p>Compilation runs in process by default, so compiler breakpoints work when Maven runs under {@code mvnDebug}.
 * Setting {@code fork} runs the driver in a separate JVM started from the running JDK with the plugin class path, the
 * {@code forkHeap} maximum heap, the machine's processors, and the build's environment. Compiler diagnostics and
 * captured standard output are logged after the worker ends, with standard output first and at most 2,097,152 UTF-16
 * units retained per stream. Output written directly through {@link java.lang.System#out} or
 * {@link java.lang.System#err} is shown only when the worker fails. A worker that cannot start, crashes, exhausts its
 * heap, or does not end within 24 hours fails the goal with {@code AN0878}.
 *
 * <p>A compilation failure becomes a Maven build failure; usage, environment, internal, and cancellation results become
 * execution errors. Driver short-format output is mapped to Maven error, warning, and information log levels.
 *
 * <p>The public Java types in the package are Maven wiring rather than a general extension API. Maven creates one mojo
 * instance per execution, and each execution keeps all mutable state on its calling thread.
 */
package de.splatgames.aether.nodes.maven.plugin;
