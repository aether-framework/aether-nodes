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

/**
 * Selects the kind, default directory, and Maven registration of compiler output.
 *
 * <p>Configuration values are the case-sensitive constant names and are a stable Maven-plugin contract.
 * {@link #SOURCES} is the default. Additional constants may be added in later releases, so source-compatible switches
 * use a {@code default} branch. Constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MojoParameters#OUTPUT_KIND
 */
public enum OutputKindParameter {

    /**
     * Writes generated source files and registers their directory as a compile or test-compile source root.
     *
     * <p>The main default is {@code ${project.build.directory}/generated-sources/<language>}; the test default is
     * {@code ${project.build.directory}/generated-test-sources/<language>}.
     */
    SOURCES,

    /**
     * Publishes compiler output into the corresponding classes directory without registering another root.
     *
     * <p>The main default is {@code ${project.build.outputDirectory}}; the test default is
     * {@code ${project.build.testOutputDirectory}}.
     */
    CLASSES,

    /**
     * Writes generated resources and registers their directory as a resource or test-resource directory.
     *
     * <p>The main default is {@code ${project.build.directory}/generated-resources/<language>}; the test default is
     * {@code ${project.build.directory}/generated-test-resources/<language>}.
     */
    RESOURCES
}
