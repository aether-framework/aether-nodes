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

/**
 * Identifies one conventional Java source set in a Maven module.
 *
 * <p>Values carry repository-relative directory names and are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum SourceSet {

    /**
     * Production sources below {@code src/main/java}.
     */
    MAIN("src/main/java"),

    /**
     * Test sources below {@code src/test/java}.
     */
    TEST("src/test/java");

    /**
     * Repository-relative directory for the source set.
     */
    private final String directory;

    /**
     * Creates a source-set value for a conventional directory.
     *
     * @param directory repository-relative source directory
     */
    SourceSet(@NotNull final String directory) {
        this.directory = directory;
    }

    /**
     * Returns the conventional repository-relative directory.
     *
     * @return source directory using forward slashes
     */
    @NotNull
    public String directory() {
        return this.directory;
    }
}
