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

import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Compiles the test sources of one Aether Nodes language during {@code generate-test-sources}.
 *
 * <p>The compiler arrives as a plugin dependency and is selected through its registered
 * {@link de.splatgames.aether.nodes.driver.CompilerDriverProvider}. A single provider is selected automatically;
 * {@code language} selects among several. Sources default to {@code src/test/<language>}. Source and resource outputs
 * default below the build directory and are registered with the project's test inputs; class output goes directly to
 * the test classes directory.
 *
 * <p>The goal honours both {@code aether.nodes.skip} and {@code maven.test.skip}. Compiler exit code 1 becomes a Maven
 * build failure. Usage, environment, internal, and cancellation exits become Maven execution errors. The driver runs in
 * process by default, or in a worker JVM when {@code fork} is set. In forked mode, captured compiler output is written
 * to Maven's log after the worker ends.
 *
 * <p>Maven creates one instance per execution. The implementation has no static mutable state and is safe for parallel
 * Maven builds. The public type exists only for Maven plugin wiring.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CompileMojo
 */
@ApiStatus.Internal
@Mojo(name = "test-compile", defaultPhase = LifecyclePhase.GENERATE_TEST_SOURCES, threadSafe = true)
public final class TestCompileMojo extends AbstractNodesMojo {

    /**
     * Skips the goal when {@code maven.test.skip} is set, as the compiler plugin's test compilation does.
     */
    @Parameter(property = MojoParameters.TEST_SKIP_PROPERTY, defaultValue = "false")
    boolean testSkip;

    /**
     * Creates the mojo; Maven injects its parameters.
     */
    public TestCompileMojo() {
    }

    /**
     * Selects test-source defaults and registration.
     *
     * @return {@link MojoGoal#TEST_COMPILE}
     */
    @NotNull
    @Override
    MojoGoal goal() {
        return MojoGoal.TEST_COMPILE;
    }

    /**
     * Combines the plugin skip property with Maven's test skip property.
     *
     * @return whether either skip parameter is enabled
     */
    @Override
    boolean skipRequested() {
        return this.skip || this.testSkip;
    }
}
