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

/**
 * Describes a Java source file together with its reactor ownership.
 *
 * <p>The path is absolute when produced by {@link JavaSources}; the relative path always uses forward slashes. Values
 * are immutable and thread-safe.
 *
 * @param path file-system path of the source
 * @param relativePath repository-relative path using forward slashes
 * @param module artifact id of the declaring reactor module
 * @param set source set containing the file
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JavaSources
 */
public record SourceFile(@NotNull Path path, @NotNull String relativePath, @NotNull String module,
                         @NotNull SourceSet set) {
}
