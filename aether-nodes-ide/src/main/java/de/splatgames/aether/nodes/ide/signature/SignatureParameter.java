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
package de.splatgames.aether.nodes.ide.signature;

import de.splatgames.aether.nodes.ide.navigation.Markup;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Describes one parameter by its place in the label of its signature.
 *
 * <p>The range counts UTF-16 code units of {@link Signature#label()}, not of the document. It is never empty and is
 * computed by {@link Signature.Builder#parameter(String)}.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param label non-empty range of the parameter in the label of the signature
 * @param documentation what the parameter means, or {@code null}
 * @author Erik Pförtner
 * @since 0.2.0
 * @see Signature
 */
public record SignatureParameter(@NotNull TextRange label, @Nullable Markup documentation) {

    /**
     * Rejects a missing or empty range.
     *
     * @throws NullPointerException if {@code label} is {@code null}
     * @throws IllegalArgumentException if {@code label} is empty
     */
    @SuppressWarnings("RequireJavadocComplete")
    public SignatureParameter {
        Objects.requireNonNull(label, "label");
        if (label.isEmpty()) {
            throw new IllegalArgumentException("the label of a parameter must not be empty");
        }
    }
}
