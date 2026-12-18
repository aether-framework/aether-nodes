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

import de.splatgames.aether.nodes.ide.relex.TextDelta;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Carries the exact old and new overlay objects associated with one validated text delta.
 *
 * <p>Token relexing compares both text objects by identity, so an edit can never be applied to equal-but-unrelated
 * query values.
 *
 * @param from the committed overlay before the update
 * @param to the committed overlay after the update
 * @param delta the validated covering change
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public record OverlayEdit(@NotNull SourceText from, @NotNull SourceText to, @NotNull TextDelta delta) {

    /**
     * Validates that every edit component is present.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public OverlayEdit {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        Objects.requireNonNull(delta, "delta");
    }
}
