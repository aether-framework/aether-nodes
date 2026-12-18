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

package de.splatgames.aether.nodes.preprocess;

import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Records one directive recognized during a preprocessing run.
 *
 * <p>The line spans the complete directive line without its terminator. The name span lies inside that line. An empty
 * name is valid for a bare directive introducer. {@link #executed()} is false when a recognized directive occurs in an
 * inactive region or is not executed for another reason. Instances are immutable and thread-safe.
 *
 * @param name the recognized directive name, possibly empty
 * @param line the complete directive line without its terminator
 * @param nameSpan the exact name range inside {@code line}
 * @param executed whether the directive was executed
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record DirectiveOccurrence(@NotNull String name,
        @NotNull Span line,
        @NotNull Span nameSpan,
        boolean executed) {

    /**
     * Validates the non-null components and name containment.
     *
     * @throws NullPointerException if {@code name}, {@code line}, or {@code nameSpan} is {@code null}
     * @throws IllegalArgumentException if {@code nameSpan} is not inside {@code line}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public DirectiveOccurrence {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(line, "line");
        Objects.requireNonNull(nameSpan, "nameSpan");
        if (!line.contains(nameSpan)) {
            throw new IllegalArgumentException("nameSpan " + nameSpan + " is not inside line " + line);
        }
    }
}
