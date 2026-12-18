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

package de.splatgames.aether.nodes.ide.navigation;

import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Names a declaration-like target and the part a client selects when navigating to it.
 *
 * <p>The full range covers the complete declaration, such as a function including its body. The focus range identifies
 * the portion to select and reveal, commonly the declaration name, and must be contained by the full range. Protocol
 * layers without separate link-target support use the focus range.
 *
 * <p>Ranges are half-open zero-based UTF-16 offsets in the current text of {@code file}. Instances are immutable and
 * thread-safe.
 *
 * @param file the host-local target file
 * @param fullRange the complete target range
 * @param focusRange the contained range to select and reveal
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DefinitionProvider
 */
public record NavigationTarget(@NotNull FileId file, @NotNull TextRange fullRange,
                               @NotNull TextRange focusRange) {

    /**
     * Validates that the focus lies inside the complete target range.
     *
     * @throws NullPointerException if a component is {@code null}
     * @throws IllegalArgumentException if {@code focusRange} is not contained by {@code fullRange}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public NavigationTarget {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(fullRange, "fullRange");
        Objects.requireNonNull(focusRange, "focusRange");
        if (!fullRange.contains(focusRange)) {
            throw new IllegalArgumentException(
                    "focus range [" + focusRange.start() + ", " + focusRange.end()
                            + ") is not inside full range [" + fullRange.start() + ", " + fullRange.end() + ")");
        }
    }

    /**
     * Creates a target whose full and focus ranges are identical.
     *
     * @param file the host-local target file
     * @param range the complete range to select and reveal
     * @return a new target using {@code range} for both range roles
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public static NavigationTarget of(@NotNull final FileId file, @NotNull final TextRange range) {
        return new NavigationTarget(
                Objects.requireNonNull(file, "file"),
                Objects.requireNonNull(range, "range"),
                range);
    }

    /**
     * Returns the focus as a file-qualified range.
     *
     * @return a new range naming the target file and focus
     */
    @NotNull
    @Contract("-> new")
    public FileRange focus() {
        return new FileRange(this.file, this.focusRange);
    }

    /**
     * Returns a bounded target summary.
     *
     * @return the file index and explicit full and focus offsets
     */
    @NotNull
    @Override
    public String toString() {
        return "NavigationTarget[file=" + this.file.index()
                + ", full=[" + this.fullRange.start() + ", " + this.fullRange.end()
                + "), focus=[" + this.focusRange.start() + ", " + this.focusRange.end() + ")]";
    }
}
