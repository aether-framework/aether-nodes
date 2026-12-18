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

package de.splatgames.aether.nodes.architecture.support;

import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Describes one compiled class together with its reactor ownership and binary name.
 *
 * <p>The path is absolute when produced by {@link CompiledClasses}; the relative path always uses forward slashes. The
 * binary name is derived from the path below {@code target/classes}, including {@code $} markers for nested classes.
 * Values are immutable and thread-safe.
 *
 * @param path file-system path of the class file
 * @param relativePath repository-relative path using forward slashes
 * @param module artifact id of the declaring reactor module
 * @param binaryName binary class name derived from the output path
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CompiledClasses
 */
public record CompiledClass(@NotNull Path path, @NotNull String relativePath, @NotNull String module,
                            @NotNull String binaryName) {

    /**
     * Rejects null record components without imposing validity on derived path data.
     *
     * @throws NullPointerException if any component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public CompiledClass {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(relativePath, "relativePath");
        Objects.requireNonNull(module, "module");
        Objects.requireNonNull(binaryName, "binaryName");
    }
}
