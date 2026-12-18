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

package de.splatgames.aether.nodes.testkit.fixture;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Identifies one cursor offset in a parsed fixture file.
 *
 * <p>The offset is a zero-based UTF-16 code-unit index into the stripped file text.
 *
 * @param path path of the file containing the cursor
 * @param offset offset in stripped file text
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Fixture#cursor()
 */
public record FixturePosition(@NotNull String path,
        @Range(from = 0, to = Integer.MAX_VALUE) int offset) {

    /**
     * Validates the file path and non-negative offset.
     *
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if {@code offset} is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FixturePosition {
        Objects.requireNonNull(path, "path");
        if (offset < 0) {
            throw new IllegalArgumentException("offset must not be negative: " + offset);
        }
    }
}
