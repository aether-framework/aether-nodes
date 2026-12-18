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

package de.splatgames.aether.nodes.testkit.fuzz;

import de.splatgames.aether.nodes.testkit.Golden;
import de.splatgames.aether.nodes.testkit.generate.FragmentVocabulary;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Renders fragment vocabularies as deterministic libFuzzer dictionary files.
 *
 * <p>Each distinct encoded line is a quoted token followed by LF. Backslash and quote use dictionary escapes; every
 * byte outside printable ASCII uses an upper-case {@code \xNN} escape. UTF-8 encoding replaces an unpaired surrogate
 * with {@code ?}, so distinct fragments that produce the same dictionary line are emitted only once, keeping the first
 * vocabulary-order occurrence.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=fuzzDictionary :
 * final FragmentVocabulary vocabulary = FragmentVocabulary.of(List.of("let", "=", "+"));
 * return FuzzDictionary.render(vocabulary);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Jazzer integration</h2>
 * A fuzz test attaches the committed resource with {@code @DictionaryFile(resourcePath = "...")}. Generated text can be
 * checked with {@link Golden} so dictionary resources remain synchronized with a kind registry.
 * The main testkit artifact never requires Jazzer.
 *
 * <h2>Thread safety and performance</h2>
 * Rendering is stateless, thread-safe and linear in total UTF-8 bytes. Writing creates missing parent directories and
 * replaces the target non-atomically.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FragmentVocabulary
 */
public final class FuzzDictionary {

    /**
     * Upper-case hexadecimal digits used by byte escapes.
     */
    @NotNull
    private static final String HEX_DIGITS = "0123456789ABCDEF";

    /**
     * Prevents construction of the dictionary-operation container.
     *
     * @throws AssertionError always
     */
    private FuzzDictionary() {
        throw new AssertionError("no instances");
    }

    /**
     * Renders one quoted line per distinct UTF-8 byte spelling in vocabulary order.
     *
     * <p>The empty vocabulary produces the empty string. A non-empty result always ends in LF and contains only
     * printable ASCII plus line feeds.
     *
     * @param vocabulary normalized source fragments
     * @return complete dictionary text
     * @throws NullPointerException if {@code vocabulary} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String render(@NotNull final FragmentVocabulary vocabulary) {
        Objects.requireNonNull(vocabulary, "vocabulary");
        final StringBuilder output = new StringBuilder();
        final Set<String> emitted = new HashSet<>();
        for (final String fragment : vocabulary.fragments()) {
            final String line = renderLine(fragment);
            if (emitted.add(line)) {
                output.append(line).append('\n');
            }
        }
        return output.toString();
    }

    /**
     * Writes the rendered dictionary as US-ASCII, creating missing parent directories.
     *
     * @param vocabulary normalized source fragments
     * @param target file created or replaced
     * @throws NullPointerException if {@code vocabulary} or {@code target} is {@code null}
     * @throws IOException if a directory cannot be created or the file cannot be written
     */
    @Blocking
    public static void write(@NotNull final FragmentVocabulary vocabulary, @NotNull final Path target)
            throws IOException {
        Objects.requireNonNull(vocabulary, "vocabulary");
        Objects.requireNonNull(target, "target");
        final Path parent = target.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.writeString(target, render(vocabulary), StandardCharsets.US_ASCII);
    }

    /**
     * Encodes one fragment as a quoted dictionary token without a trailing line feed.
     *
     * @param fragment fragment text
     * @return quoted ASCII dictionary line
     */
    @NotNull
    private static String renderLine(@NotNull final String fragment) {
        final byte[] bytes = fragment.getBytes(StandardCharsets.UTF_8);
        final StringBuilder line = new StringBuilder(bytes.length + 2).append('"');
        for (final byte raw : bytes) {
            final int value = raw & 0xFF;
            if (value == '\\') {
                line.append("\\\\");
            } else if (value == '"') {
                line.append("\\\"");
            } else if (value >= 0x20 && value <= 0x7E) {
                line.append((char) value);
            } else {
                line.append("\\x")
                        .append(HEX_DIGITS.charAt(value >>> 4))
                        .append(HEX_DIGITS.charAt(value & 0x0F));
            }
        }
        return line.append('"').toString();
    }
}
