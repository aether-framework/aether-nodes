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

package de.splatgames.aether.nodes.ide.internal;

import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Retains the latest overlay tokenization used as a performance-only relex base.
 *
 * <p>The query result remains a deterministic function of tracked text because incremental relexing is required to
 * equal full tokenization. The cache supplies only a candidate previous buffer.
 *
 * @param text the exact overlay object tokenized
 * @param tokens the complete tokenization of that text
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public record TokenState(@NotNull SourceText text, @NotNull TokenBuffer tokens) {

    /**
     * Validates that both cache components are present.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public TokenState {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(tokens, "tokens");
    }
}
