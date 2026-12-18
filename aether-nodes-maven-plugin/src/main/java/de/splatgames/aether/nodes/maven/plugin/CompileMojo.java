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
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Compiles the main sources of one Aether Nodes language during {@code generate-sources}.
 *
 * <p>The compiler arrives as a plugin dependency and is selected through its registered
 * {@link de.splatgames.aether.nodes.driver.CompilerDriverProvider}. A single provider is selected automatically;
 * {@code language} selects among several. Sources default to {@code src/main/<language>}. Source and resource outputs
 * default below the build directory and are registered with the project; class output goes directly to the main classes
 * directory.
 *
 * <p>Compiler exit code 1 becomes a Maven build failure. Usage, environment, internal, and cancellation exits become
 * Maven execution errors. The driver runs in process by default, or in a worker JVM when {@code fork} is set. In forked
 * mode, captured compiler output is written to Maven's log after the worker ends.
 *
 * <p>Maven creates one instance per execution. The implementation has no static mutable state and is safe for parallel
 * Maven builds. The public type exists only for Maven plugin wiring.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TestCompileMojo
 */
@ApiStatus.Internal
@Mojo(name = "compile", defaultPhase = LifecyclePhase.GENERATE_SOURCES, threadSafe = true)
public final class CompileMojo extends AbstractNodesMojo {

    /**
     * Creates the mojo; Maven injects its parameters.
     */
    public CompileMojo() {
    }

    /**
     * Selects main-source defaults and registration.
     *
     * @return {@link MojoGoal#COMPILE}
     */
    @NotNull
    @Override
    MojoGoal goal() {
        return MojoGoal.COMPILE;
    }
}
