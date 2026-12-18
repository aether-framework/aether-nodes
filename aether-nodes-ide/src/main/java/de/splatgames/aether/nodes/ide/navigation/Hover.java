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

import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Describes hover content and the current-file source range it explains.
 *
 * <p>The range is half-open in zero-based UTF-16 offsets. A client may highlight it while presenting the content. It
 * need not contain the offset that requested the hover; providers may describe a surrounding expression or declaration.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param range the current-file range described by the hover
 * @param contents the markup to present
 * @author Erik Pförtner
 * @since 0.1.0
 * @see HoverProvider
 */
public record Hover(@NotNull TextRange range, @NotNull Markup contents) {

    /**
     * Validates the hover components.
     *
     * @throws NullPointerException if {@code range} or {@code contents} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Hover {
        Objects.requireNonNull(range, "range");
        Objects.requireNonNull(contents, "contents");
    }

    /**
     * Returns a bounded summary that omits the markup source.
     *
     * @return the explicit range and bounded markup summary
     */
    @NotNull
    @Override
    public String toString() {
        return "Hover[range=[" + this.range.start() + ", " + this.range.end() + "), " + this.contents + "]";
    }
}
