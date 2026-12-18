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

package de.splatgames.aether.nodes.wasm.internal.section;

import de.splatgames.aether.nodes.wasm.internal.ByteSink;
import de.splatgames.aether.nodes.wasm.internal.body.EncodedBody;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * Encodes the payload of the branch-hinting code-metadata custom section.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class BranchHintSection {

    /**
     * Standard custom-section name.
     */
    public static final String NAME = "metadata.code.branch_hint";

    /**
     * Prevents instantiation.
     */
    private BranchHintSection() {
    }

    /**
     * Encodes branch hints for bodies in strictly increasing function-index order.
     *
     * @param bodies encoded defined-function bodies
     * @return custom-section payload, or {@code null} when no body has a hint
     * @throws NullPointerException if the list or an element is {@code null}
     * @throws IllegalStateException if function indices do not increase strictly
     */
    public static byte @Nullable [] payload(@NotNull final List<EncodedBody> bodies) {
        Objects.requireNonNull(bodies, "bodies");
        int hintedBodyCount = 0;
        int previousFunctionIndex = -1;
        for (final EncodedBody body : bodies) {
            final EncodedBody present = Objects.requireNonNull(body, "bodies element");
            if (present.functionIndex() <= previousFunctionIndex) {
                throw new IllegalStateException("bodies must be in increasing function index order");
            }
            previousFunctionIndex = present.functionIndex();
            if (!present.hints().isEmpty()) {
                hintedBodyCount++;
            }
        }
        if (hintedBodyCount == 0) {
            return null;
        }

        final ByteSink payload = new ByteSink();
        payload.u32(hintedBodyCount);
        for (final EncodedBody body : bodies) {
            if (body.hints().isEmpty()) {
                continue;
            }
            payload.u32(body.functionIndex()).u32(body.hints().size());
            for (final EncodedBody.BranchHint hint : body.hints()) {
                payload.u32(hint.bodyOffset()).u32(1).u8(hint.likely() ? 1 : 0);
            }
        }
        return payload.toByteArray();
    }
}
