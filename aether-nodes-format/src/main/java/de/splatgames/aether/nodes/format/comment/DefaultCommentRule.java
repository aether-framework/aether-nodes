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

package de.splatgames.aether.nodes.format.comment;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Implements the shared stateless default rule without allocating per build.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
enum DefaultCommentRule implements CommentRule {

    /**
     * Shared immutable rule instance.
     */
    INSTANCE;

    /**
     * Accepts the context's standard structural placement.
     *
     * @param context the immutable placement facts
     * @return {@link CommentContext#defaultDecision()}
     * @throws NullPointerException if {@code context} is {@code null}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public CommentDecision place(@NotNull final CommentContext context) {
        return Objects.requireNonNull(context, "context").defaultDecision();
    }

    /**
     * Returns the stable public factory spelling.
     *
     * @return {@code "CommentRule.defaults()"}
     */
    @NotNull
    @Override
    public String toString() {
        return "CommentRule.defaults()";
    }
}
