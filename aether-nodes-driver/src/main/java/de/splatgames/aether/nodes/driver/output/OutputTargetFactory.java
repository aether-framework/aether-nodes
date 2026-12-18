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

package de.splatgames.aether.nodes.driver.output;

import de.splatgames.aether.nodes.driver.cli.ParsedOptions;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;

/**
 * Opens the transactional output target owned by one build.
 *
 * <p>The driver invokes a factory once per build with parsed options and the absolute working directory. It owns and
 * closes the returned target. For example, a directory-producing integration can use
 * {@code (options, directory) -> OutputTarget.directory(}
 * {@code directory.resolve(options.get(StandardOptions.OUTPUT)))}.
 *
 * <p>Implementations are callbacks confined to the build's calling thread; the interface provides no thread-safety
 * guarantee for factory state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see OutputTarget
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface OutputTargetFactory {

    /**
     * Opens the target belonging to one build.
     *
     * @param options parsed build options
     * @param workingDirectory absolute build working directory
     * @return new open target owned by the driver
     */
    @NotNull
    OutputTarget open(@NotNull final ParsedOptions options, @NotNull final Path workingDirectory);
}
