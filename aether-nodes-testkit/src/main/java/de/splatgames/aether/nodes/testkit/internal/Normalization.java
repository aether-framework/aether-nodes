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

package de.splatgames.aether.nodes.testkit.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Applies the deliberately narrow text normalization used by snapshot assertions.
 *
 * <p>Only a missing final line feed and the conditional golden-file CRLF rule are normalized. Preserving all other
 * characters makes spaces, tabs, blank lines and line-ending choices observable in failures.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class Normalization {

    /**
     * Prevents utility-class instantiation.
     */
    private Normalization() {
    }

    /**
     * Adds a final line feed to non-empty text that has none.
     *
     * @param text the text to normalize
     * @return the original string when already normalized, otherwise the text followed by {@code '\n'}
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String snapshot(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        return text.isEmpty() || text.endsWith("\n") ? text : text + '\n';
    }

    /**
     * Normalizes text read from a golden file for comparison with an already selected actual value.
     *
     * <p>CRLF pairs in the file become line feeds only when the actual value contains no CRLF pair. This permits a
     * platform-independent LF expectation while still allowing a test to assert CRLF exactly. Lone carriage returns
     * are always preserved.
     *
     * @param fileText text decoded from the golden file
     * @param actual the actual text whose line-ending convention controls CRLF normalization
     * @return normalized expected text with a final line feed when non-empty
     * @throws NullPointerException if {@code fileText} or {@code actual} is {@code null}
     * @see #snapshot(String)
     */
    @NotNull
    @Contract(pure = true)
    public static String goldenExpected(@NotNull final String fileText, @NotNull final String actual) {
        Objects.requireNonNull(fileText, "fileText");
        Objects.requireNonNull(actual, "actual");
        return snapshot(actual.contains("\r\n") ? fileText : fileText.replace("\r\n", "\n"));
    }
}
