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

package de.splatgames.aether.nodes.emit;

import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Carries the source span and optional symbol name of an emission annotation.
 *
 * <p>An annotation object for documents passed to
 * {@link CodeWriter#print(de.splatgames.aether.nodes.format.Doc, de.splatgames.aether.nodes.format.DocPrinter)} records
 * a {@link Mapping} with the supplied span and name. A bare {@link Span} annotation also records a mapping, but only an
 * emission annotation can attach a name. A {@code null} name omits the symbol name; an empty name is retained as a real
 * name.
 *
 * <h2>Thread safety</h2>
 * The record is immutable and thread-safe.
 *
 * @param span the source span represented by the annotated document
 * @param name the optional source-map symbol name
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CodeWriter#print(de.splatgames.aether.nodes.format.Doc, de.splatgames.aether.nodes.format.DocPrinter)
 * @see CodeWriter#mapped(Span, String)
 */
public record EmitAnnotation(@NotNull Span span, @Nullable String name) {

    /**
     * Validates and creates an emission annotation.
     *
     * @throws NullPointerException if {@code span} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public EmitAnnotation {
        Objects.requireNonNull(span, "span");
    }
}
