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

import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Identifies a half-open selection in one parsed fixture file.
 *
 * <p>Range endpoints are zero-based UTF-16 code-unit offsets in the stripped file text. An empty selection is valid.
 *
 * @param path path of the file containing both cursor markers
 * @param range range from the first cursor marker to the second
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Fixture#selection()
 */
public record FixtureSelection(@NotNull String path, @NotNull TextRange range) {

    /**
     * Validates both required components.
     *
     * @throws NullPointerException if {@code path} or {@code range} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FixtureSelection {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(range, "range");
    }
}
