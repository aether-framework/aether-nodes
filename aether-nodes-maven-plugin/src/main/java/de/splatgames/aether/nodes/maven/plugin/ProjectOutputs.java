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

import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;

/**
 * Registers successful compiler output with the active Maven project.
 *
 * <p>Implementations make registration idempotent. Paths are absolute and normalized before reaching the interface.
 * Implementations are confined to one mojo execution.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MavenProjectOutputs
 */
interface ProjectOutputs {

    /**
     * Registers a main compile source root if it is not already present.
     *
     * @param directory absolute generated-source directory
     * @throws NullPointerException if {@code directory} is {@code null}
     */
    void addCompileSourceRoot(@NotNull final Path directory);

    /**
     * Registers a test compile source root if it is not already present.
     *
     * @param directory absolute generated-test-source directory
     * @throws NullPointerException if {@code directory} is {@code null}
     */
    void addTestCompileSourceRoot(@NotNull final Path directory);

    /**
     * Registers a main resource directory if it is not already present.
     *
     * @param directory absolute generated-resource directory
     * @throws NullPointerException if {@code directory} is {@code null}
     */
    void addResource(@NotNull final Path directory);

    /**
     * Registers a test resource directory if it is not already present.
     *
     * @param directory absolute generated-test-resource directory
     * @throws NullPointerException if {@code directory} is {@code null}
     */
    void addTestResource(@NotNull final Path directory);
}
