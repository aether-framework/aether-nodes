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

package de.splatgames.aether.nodes.examples.snippets.core;

import de.splatgames.aether.nodes.source.load.LoadProblem;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.load.MalformedInputPolicy;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;

/**
 * Supplies complete source-loader examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SourceLoaderSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private SourceLoaderSnippets() {
    }

    /**
     * Loads a source path and exhaustively summarizes either result variant.
     *
     * @param file the source path to load
     * @return a summary of the decoded length or loading problem
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @NotNull
    public static String loadSourceFile(@NotNull final Path file) {
        // @formatter:off
        // @start region="loadSourceFile"
        final LoadResult result = SourceLoader.strict().load(file);
        final String summary = switch (result) {
            case LoadResult.Loaded loaded -> loaded.text().name() + ": " + loaded.text().length() + " characters";
            case LoadResult.Failed failed -> failed.problem().name() + ": " + failed.problem().detail();
        };
        return summary;
        // @end
        // @formatter:on
    }

    /**
     * Loads a source path and summarizes either result variant within documentation-page width.
     *
     * <p>Shows the same loading operation as {@link #loadSourceFile(Path)} with the loaded summary on its own line.
     *
     * @param file the source path to load
     * @return a summary of the decoded length or loading problem
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @NotNull
    public static String loadSourceSummary(@NotNull final Path file) {
        // @formatter:off
        // @start region="loadSourceSummary"
        final LoadResult result = SourceLoader.strict().load(file);
        final String summary = switch (result) {
            case LoadResult.Loaded loaded -> loaded.text().name() + ": "
                    + loaded.text().length() + " characters";
            case LoadResult.Failed failed -> failed.problem().name() + ": " + failed.problem().detail();
        };
        return summary;
        // @end
        // @formatter:on
    }

    /**
     * Reports the first malformed UTF-8 byte as a loading problem.
     *
     * @return {@code MALFORMED_INPUT at byte 1}
     */
    @NotNull
    public static String decodeStrictly() {
        // @formatter:off
        // @start region="decodeStrictly"
        final byte[] bytes = {'a', (byte) 0xC3, 'b'};
        final LoadResult result = SourceLoader.strict().decode("memory", bytes);
        final LoadProblem problem = ((LoadResult.Failed) result).problem();
        // MALFORMED_INPUT at byte 1
        return problem.kind() + " at byte " + problem.byteOffset();
        // @end
        // @formatter:on
    }

    /**
     * Replaces malformed UTF-8 and observes the exact replacement flag.
     *
     * @return {@code a�b, true}
     */
    @NotNull
    public static String replaceMalformedBytes() {
        // @formatter:off
        // @start region="replaceMalformedBytes"
        final byte[] bytes = {'a', (byte) 0xC3, 'b'};
        final LoadResult result = SourceLoader.strict()
                .withMalformedInput(MalformedInputPolicy.REPLACE)
                .decode("memory", bytes);
        final LoadResult.Loaded loaded = (LoadResult.Loaded) result;
        // "a�b", true
        return loaded.text().asString() + ", " + loaded.replacedMalformedInput();
        // @end
        // @formatter:on
    }
}
