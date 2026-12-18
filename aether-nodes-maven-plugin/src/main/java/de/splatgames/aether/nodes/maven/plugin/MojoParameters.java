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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Declares stable names, user properties, and descriptor defaults for Maven mojo parameters.
 *
 * <p>The constants are immutable and thread-safe. They exist so generated descriptor metadata, Maven wiring, tests, and
 * later integrations share one spelling.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AbstractNodesMojo
 */
@ApiStatus.Internal
public final class MojoParameters {

    /**
     * Names the language-selection parameter.
     */
    public static final String LANGUAGE = "language";

    /**
     * Names the language-selection user property.
     */
    public static final String LANGUAGE_PROPERTY = "aether.nodes.language";

    /**
     * Names the configured source-directory list.
     */
    public static final String SOURCE_DIRECTORIES = "sourceDirectories";

    /**
     * Names the include-glob list.
     */
    public static final String INCLUDES = "includes";

    /**
     * Names the exclude-glob list.
     */
    public static final String EXCLUDES = "excludes";

    /**
     * Names the output-kind parameter.
     */
    public static final String OUTPUT_KIND = "outputKind";

    /**
     * Supplies the descriptor default for the output kind.
     */
    public static final String OUTPUT_KIND_DEFAULT = "SOURCES";

    /**
     * Names the explicit output-directory parameter.
     */
    public static final String OUTPUT_DIRECTORY = "outputDirectory";

    /**
     * Names the additional driver-argument list.
     */
    public static final String ARGUMENTS = "arguments";

    /**
     * Names the compiler cache-directory parameter.
     */
    public static final String CACHE_DIRECTORY = "cacheDirectory";

    /**
     * Supplies the descriptor default for the compiler cache directory.
     */
    public static final String CACHE_DIRECTORY_DEFAULT = "${project.build.directory}/aether-nodes/cache";

    /**
     * Names the common skip parameter.
     */
    public static final String SKIP = "skip";

    /**
     * Names the common skip user property.
     */
    public static final String SKIP_PROPERTY = "aether.nodes.skip";

    /**
     * Names the warning-promotion parameter.
     */
    public static final String FAIL_ON_WARNING = "failOnWarning";

    /**
     * Names the warning-promotion user property.
     */
    public static final String FAIL_ON_WARNING_PROPERTY = "aether.nodes.failOnWarning";

    /**
     * Names the reproducible-build timestamp parameter.
     */
    public static final String OUTPUT_TIMESTAMP = "outputTimestamp";

    /**
     * Supplies the descriptor default for the reproducible-build timestamp.
     */
    public static final String OUTPUT_TIMESTAMP_DEFAULT = "${project.build.outputTimestamp}";

    /**
     * Names the verbose-logging parameter.
     */
    public static final String VERBOSE = "verbose";

    /**
     * Names the verbose-logging user property.
     */
    public static final String VERBOSE_PROPERTY = "aether.nodes.verbose";

    /**
     * Names the worker-JVM selection parameter.
     */
    public static final String FORK = "fork";

    /**
     * Names the worker-JVM selection user property.
     */
    public static final String FORK_PROPERTY = "aether.nodes.fork";

    /**
     * Names the worker-JVM heap-size parameter.
     */
    public static final String FORK_HEAP = "forkHeap";

    /**
     * Names the worker-JVM heap-size user property.
     */
    public static final String FORK_HEAP_PROPERTY = "aether.nodes.forkHeap";

    /**
     * Supplies the descriptor default for the worker-JVM heap size.
     */
    public static final String FORK_HEAP_DEFAULT = "512m";

    /**
     * Names the test-specific skip parameter.
     */
    public static final String TEST_SKIP = "testSkip";

    /**
     * Names Maven's test-compilation skip property.
     */
    public static final String TEST_SKIP_PROPERTY = "maven.test.skip";

    /**
     * Names the read-only Maven project parameter.
     */
    public static final String PROJECT = "project";

    /**
     * Supplies the descriptor expression for the current Maven project.
     */
    public static final String PROJECT_DEFAULT = "${project}";

    /**
     * Stores shared editable parameters in generated-descriptor order.
     */
    @NotNull
    private static final @Unmodifiable List<String> ALL = List.of(
            ARGUMENTS,
            CACHE_DIRECTORY,
            EXCLUDES,
            FAIL_ON_WARNING,
            FORK,
            FORK_HEAP,
            INCLUDES,
            LANGUAGE,
            OUTPUT_DIRECTORY,
            OUTPUT_KIND,
            OUTPUT_TIMESTAMP,
            SKIP,
            SOURCE_DIRECTORIES,
            VERBOSE);

    /**
     * Prevents construction of the constant holder.
     */
    private MojoParameters() {
    }

    /**
     * Returns the editable parameters shared by both goals in descriptor-alphabetical order.
     *
     * <p>The returned list is unmodifiable and is the same instance on every call. The {@code test-compile} goal also
     * exposes {@link #TEST_SKIP}; both goals expose the read-only {@link #PROJECT} parameter.
     *
     * @return immutable shared parameter names in descriptor order
     */
    @NotNull
    public static @Unmodifiable List<String> all() {
        return ALL;
    }
}
