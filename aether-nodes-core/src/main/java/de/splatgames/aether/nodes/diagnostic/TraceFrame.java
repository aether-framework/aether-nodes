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

package de.splatgames.aether.nodes.diagnostic;

import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.source.Span;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Describes one innermost-first frame of an evaluation or expansion trace.
 *
 * <p>A frame may be locationless. Instances are immutable and thread-safe.
 *
 * @param description the human-readable frame description
 * @param span the optional source location
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Diagnostic#trace()
 */
public record TraceFrame(@NotNull Message description, @Nullable Span span) {

    /**
     * Rejects a null description while permitting a locationless frame.
     *
     * @throws NullPointerException if {@code description} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public TraceFrame {
        Objects.requireNonNull(description, "description");
    }
}
