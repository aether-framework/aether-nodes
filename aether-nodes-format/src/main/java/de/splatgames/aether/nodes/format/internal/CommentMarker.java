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

package de.splatgames.aether.nodes.format.internal;

import de.splatgames.aether.nodes.format.DocPrintListener;
import de.splatgames.aether.nodes.format.Docs;
import de.splatgames.aether.nodes.format.comment.CommentMap;
import de.splatgames.aether.nodes.format.comment.PlacedComment;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Marks a document region as the emission of one placed comment.
 *
 * <p>{@link CommentMap#verifyEmitted(de.splatgames.aether.nodes.format.Doc)} counts only annotations carrying this
 * marker. Formatting code wraps each emitted comment as
 * {@code Docs.annotated(new CommentMarker(comment), commentDoc)}. The marker produces no output itself and reaches a
 * {@link DocPrintListener} like every other {@link Docs#annotated(Object, de.splatgames.aether.nodes.format.Doc)}
 * annotation. Instances are immutable and thread-safe.
 *
 * @param comment the exact placed-comment identity represented by the annotated region
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public record CommentMarker(@NotNull PlacedComment comment) {

    /**
     * Rejects a missing placed-comment identity.
     *
     * @throws NullPointerException if {@code comment} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public CommentMarker {
        Objects.requireNonNull(comment, "comment");
    }
}
