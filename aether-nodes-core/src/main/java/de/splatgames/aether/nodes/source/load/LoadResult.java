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

package de.splatgames.aether.nodes.source.load;

import de.splatgames.aether.nodes.source.text.SourceText;
import java.nio.charset.Charset;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Represents either decoded source text or a source-loading failure.
 *
 * <p>The permitted set is closed forever so callers may use an exhaustive pattern switch. Every implementation is an
 * immutable record and is thread-safe.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=loadSourceFile :
 * final LoadResult result = SourceLoader.strict().load(file);
 * final String summary = switch (result) {
 *     case LoadResult.Loaded loaded -> loaded.text().name() + ": " + loaded.text().length() + " characters";
 *     case LoadResult.Failed failed -> failed.problem().name() + ": " + failed.problem().detail();
 * };
 * return summary;
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SourceLoader
 * @see LoadProblem
 */
public sealed interface LoadResult permits LoadResult.Loaded, LoadResult.Failed {

    /**
     * Carries successfully decoded source text and the charset actually used.
     *
     * <p>For values returned by {@link SourceLoader}, the charset may differ from the configured charset when a
     * byte-order mark selected an encoding or refined a generic UTF-16 or UTF-32 charset to an exact endian variant.
     * The text's byte-order-mark length is the number of bytes stripped by the loader. The replacement flag is
     * {@code true} only when replacement was selected and at least one decoding error occurred.
     *
     * @param text the decoded text
     * @param charset the charset actually used for decoding
     * @param replacedMalformedInput whether decoding inserted at least one replacement
     * @author Erik Pförtner
     * @since 0.1.0
     * @see MalformedInputPolicy#REPLACE
     */
    record Loaded(@NotNull SourceText text, @NotNull Charset charset, boolean replacedMalformedInput)
            implements LoadResult {

        /**
         * Validates and creates a successful result.
         *
         * @throws NullPointerException if {@code text} or {@code charset} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Loaded {
            Objects.requireNonNull(text, "text");
            Objects.requireNonNull(charset, "charset");
        }
    }

    /**
     * Carries a loading problem and an optional replacement-decoded text.
     *
     * <p>For values returned by {@link SourceLoader}, the replacement is non-null exactly when
     * replacement-on-failure was enabled and the problem is malformed input or an unmappable character. It uses the
     * same name, effective charset and stripped byte-order mark as the failed strict decode, with every decoding error
     * replaced by U+FFFD. I/O, size and unexpected-mark failures never have replacement text.
     *
     * @param problem the first loading problem
     * @param replacement the replacement-decoded text, or {@code null} when none applies
     * @author Erik Pförtner
     * @since 0.1.0
     * @see SourceLoader#withReplacementOnFailure(boolean)
     */
    record Failed(@NotNull LoadProblem problem, @Nullable SourceText replacement) implements LoadResult {

        /**
         * Validates and creates a failed result.
         *
         * @throws NullPointerException if {@code problem} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Failed {
            Objects.requireNonNull(problem, "problem");
        }
    }
}
