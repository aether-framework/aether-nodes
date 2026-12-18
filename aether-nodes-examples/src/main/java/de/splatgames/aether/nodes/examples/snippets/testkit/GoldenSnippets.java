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

package de.splatgames.aether.nodes.examples.snippets.testkit;

import de.splatgames.aether.nodes.testkit.Golden;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Contains the compiled golden-file documentation example.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class GoldenSnippets {

    /**
     * Prevents example-container instantiation.
     */
    private GoldenSnippets() {
    }

    /**
     * Shows a larger parser dump stored in test resources.
     *
     * @param dump actual dump produced by the test
     * @throws NullPointerException if {@code dump} is {@code null}
     */
    public static void assertParserTree(@NotNull final String dump) {
        Objects.requireNonNull(dump, "dump");
        // @formatter:off
        // @start region="golden"
        Golden.assertMatches(Path.of("src/test/resources/parser/assign.tree"), dump);
        // @end region="golden"
        // @formatter:on
    }
}
