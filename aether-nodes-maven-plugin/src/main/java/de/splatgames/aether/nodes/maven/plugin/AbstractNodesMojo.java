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

import org.apache.maven.model.Build;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.MavenProject;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Provides the shared Maven parameters and execution boundary for Aether Nodes compiler goals.
 *
 * <p>Maven injects package-visible fields before calling {@link #execute()}. Execution snapshots those fields,
 * discovers a compiler provider from the plugin class realm, and runs the driver in process or in a worker JVM when
 * {@code fork} is set. Subclasses choose only the goal layout and any additional skip property.
 *
 * <p>Maven creates one instance per execution and calls it once. The implementation has no static mutable state, so the
 * annotated concrete goals are safe in parallel Maven builds. The public type exists for Maven wiring and is not an
 * extension point.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CompileMojo
 * @see TestCompileMojo
 */
@ApiStatus.Internal
public abstract class AbstractNodesMojo extends AbstractMojo {

    /**
     * Selects a compiler language; when omitted or empty, exactly one provider must exist.
     */
    @Nullable
    @Parameter(property = MojoParameters.LANGUAGE_PROPERTY)
    String language;

    /**
     * Lists source directories; when omitted, the goal uses {@code src/main/<language>} or
     * {@code src/test/<language>}.
     */
    @Nullable
    @Parameter
    List<File> sourceDirectories;

    /**
     * Lists include globs passed to a driver that declares the standard include option; the default includes all files.
     */
    @Nullable
    @Parameter
    List<String> includes;

    /**
     * Lists exclude globs passed to a driver that declares the standard exclude option; the default excludes no files.
     */
    @Nullable
    @Parameter
    List<String> excludes;

    /**
     * Selects source, class, or resource output; the default is {@link OutputKindParameter#SOURCES}.
     */
    @Nullable
    @Parameter(defaultValue = MojoParameters.OUTPUT_KIND_DEFAULT)
    OutputKindParameter outputKind;

    /**
     * Overrides the goal- and output-kind-specific generated output directory; the default follows {@code outputKind}.
     */
    @Nullable
    @Parameter
    File outputDirectory;

    /**
     * Adds driver arguments after plugin-managed options; Maven trims values and an empty {@code <argument/>} is
     * ignored. Use an argument file when a value must retain surrounding blanks.
     */
    @Nullable
    @Parameter
    List<String> arguments;

    /**
     * Selects the compiler cache directory; the default is
     * {@code ${project.build.directory}/aether-nodes/cache}.
     */
    @Nullable
    @Parameter(defaultValue = MojoParameters.CACHE_DIRECTORY_DEFAULT)
    File cacheDirectory;

    /**
     * Skips the goal; the default is {@code false} and the user property is {@code aether.nodes.skip}.
     */
    @Parameter(property = MojoParameters.SKIP_PROPERTY, defaultValue = "false")
    boolean skip;

    /**
     * Promotes compiler warnings to failures; the default is {@code false}.
     */
    @Parameter(property = MojoParameters.FAIL_ON_WARNING_PROPERTY, defaultValue = "false")
    boolean failOnWarning;

    /**
     * Supplies epoch seconds or an ISO-8601 date-time; the default is {@code ${project.build.outputTimestamp}}.
     */
    @Nullable
    @Parameter(defaultValue = MojoParameters.OUTPUT_TIMESTAMP_DEFAULT)
    String outputTimestamp;

    /**
     * Logs the selected provider, compiler version, and driver arguments; the default is {@code false}.
     */
    @Parameter(property = MojoParameters.VERBOSE_PROPERTY, defaultValue = "false")
    boolean verbose;

    /**
     * Runs the compiler in a separate JVM instead of the Maven JVM; the default is {@code false} and the user property
     * is {@code aether.nodes.fork}.
     */
    @Parameter(property = MojoParameters.FORK_PROPERTY, defaultValue = "false")
    boolean fork;

    /**
     * Sets the maximum heap of the forked JVM as bytes with an optional {@code k}, {@code m}, or {@code g} suffix; the
     * default is {@code 512m}, the minimum is {@code 16m}, and the user property is {@code aether.nodes.forkHeap}.
     * Ignored unless {@code fork} is {@code true}.
     */
    @Nullable
    @Parameter(property = MojoParameters.FORK_HEAP_PROPERTY, defaultValue = MojoParameters.FORK_HEAP_DEFAULT)
    String forkHeap;

    /**
     * Receives Maven's current project as a required read-only parameter.
     */
    @Nullable
    @Parameter(defaultValue = MojoParameters.PROJECT_DEFAULT, readonly = true, required = true)
    MavenProject project;

    /**
     * Creates the shared mojo state; Maven injects its parameters before execution.
     */
    AbstractNodesMojo() {
    }

    /**
     * Runs one compiler execution and registers successful output with Maven.
     *
     * <p>A skip request returns before reading the injected project, which keeps skipped goals safe even when project
     * injection is unavailable. Compilation diagnostics remain in Maven's log.
     *
     * @throws MojoFailureException if the compiler reports compilation errors
     * @throws MojoExecutionException if provider discovery, configuration, environment, cancellation, or compiler
     *         infrastructure fails
     * @throws NullPointerException if Maven did not inject the required project
     */
    @Override
    public final void execute() throws MojoExecutionException, MojoFailureException {
        if (this.skipRequested()) {
            this.getLog().info("Skipping aether-nodes:" + this.goal().goalName());
            return;
        }
        final MavenProject current = Objects.requireNonNull(this.project, "project");
        final ClassLoader realm = Objects.requireNonNull(this.getClass().getClassLoader(), "realm");
        NodesExecution.run(
                this.getLog(),
                this.goal(),
                this.settings(),
                layout(current),
                new MavenProjectOutputs(current),
                realm,
                System.getenv());
    }

    /**
     * Returns the goal-specific layout and registration policy.
     *
     * @return concrete goal kind
     */
    @NotNull
    abstract MojoGoal goal();

    /**
     * Reports whether Maven configuration requests skipping this execution.
     *
     * @return the shared skip parameter by default
     */
    boolean skipRequested() {
        return this.skip;
    }

    /**
     * Copies injected Maven fields into an immutable execution snapshot.
     *
     * <p>Null lists become empty lists and null elements injected for empty XML elements are dropped. Empty language
     * text requests automatic provider selection. A missing output kind defaults to
     * {@link OutputKindParameter#SOURCES}.
     *
     * @return immutable settings snapshot independent of later field changes
     */
    @NotNull
    @Contract(pure = true)
    MojoSettings settings() {
        final String selectedLanguage = this.language == null || this.language.isEmpty() ? null : this.language;
        final OutputKindParameter selectedKind = this.outputKind == null
                ? OutputKindParameter.SOURCES
                : this.outputKind;
        return new MojoSettings(
                selectedLanguage,
                paths(this.sourceDirectories),
                strings(this.includes),
                strings(this.excludes),
                selectedKind,
                this.outputDirectory == null ? null : this.outputDirectory.toPath(),
                strings(this.arguments),
                this.cacheDirectory == null ? null : this.cacheDirectory.toPath(),
                this.failOnWarning,
                this.outputTimestamp,
                this.verbose,
                this.fork,
                this.forkHeap == null || this.forkHeap.isEmpty()
                        ? MojoParameters.FORK_HEAP_DEFAULT
                        : this.forkHeap);
    }

    /**
     * Extracts absolute-project layout paths from Maven's mutable project model.
     *
     * @param project current Maven project
     * @return immutable normalized layout
     * @throws NullPointerException if the project or a required Maven directory is {@code null}
     */
    @NotNull
    private static ProjectLayout layout(@NotNull final MavenProject project) {
        final MavenProject current = Objects.requireNonNull(project, "project");
        final Build build = Objects.requireNonNull(current.getBuild(), "project.build");
        final File basedir = Objects.requireNonNull(current.getBasedir(), "project.basedir");
        return new ProjectLayout(
                basedir.toPath(),
                Path.of(Objects.requireNonNull(build.getDirectory(), "project.build.directory")),
                Path.of(Objects.requireNonNull(build.getOutputDirectory(), "project.build.outputDirectory")),
                Path.of(Objects.requireNonNull(
                        build.getTestOutputDirectory(),
                        "project.build.testOutputDirectory")));
    }

    /**
     * Copies non-null Maven file values as paths in declaration order.
     *
     * @param files injected file list, possibly containing null elements
     * @return immutable non-null path list
     */
    @NotNull
    private static @Unmodifiable List<Path> paths(@Nullable final List<File> files) {
        if (files == null || files.isEmpty()) {
            return List.of();
        }
        final List<Path> values = new ArrayList<>(files.size());
        for (final File file : files) {
            if (file != null) {
                values.add(file.toPath());
            }
        }
        return List.copyOf(values);
    }

    /**
     * Copies non-null Maven text values in declaration order.
     *
     * @param strings injected text list, possibly containing null elements
     * @return immutable non-null text list
     */
    @NotNull
    private static @Unmodifiable List<String> strings(@Nullable final List<String> strings) {
        if (strings == null || strings.isEmpty()) {
            return List.of();
        }
        final List<String> values = new ArrayList<>(strings.size());
        for (final String value : strings) {
            if (value != null) {
                values.add(value);
            }
        }
        return List.copyOf(values);
    }
}
