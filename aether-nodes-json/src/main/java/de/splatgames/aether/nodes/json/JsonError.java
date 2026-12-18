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

package de.splatgames.aether.nodes.json;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Describes the first JSON reading failure at a UTF-16 input offset.
 *
 * <p>The offset is zero-based and may equal the text length when input ended too early. For byte input it still indexes
 * the decoded UTF-16 prefix; only {@code AN0929}'s message separately names a byte position. The immutable record is
 * thread-safe and can be converted to a diagnostic in any matching source unit.
 *
 * @param code the specific JSON diagnostic code
 * @param offset the non-negative UTF-16 offset in the read text
 * @param message the bound structured diagnostic message
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JsonParseResult
 */
public record JsonError(@NotNull JsonCodes code,
        @Range(from = 0, to = Integer.MAX_VALUE) int offset,
        @NotNull Message message) {

    /**
     * Validates the immutable error fields.
     *
     * @throws NullPointerException if {@code code} or {@code message} is {@code null}
     * @throws IllegalArgumentException if {@code offset} is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public JsonError {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(message, "message");
        if (offset < 0) {
            throw new IllegalArgumentException("offset must be at least 0, but was " + offset);
        }
    }

    /**
     * Creates an error diagnostic anchored in a source unit containing the read text.
     *
     * <p>The anchor is empty at text end, spans both UTF-16 units of a valid surrogate pair, and otherwise spans one
     * unit. The method validates only length, so callers must supply the unit whose text was actually read.
     *
     * @param unit the source unit containing the matching text
     * @return a new error diagnostic with one primary label
     * @throws NullPointerException if {@code unit} is {@code null}
     * @throws IllegalArgumentException if {@link #offset()} exceeds the unit length
     */
    @NotNull
    public Diagnostic toDiagnostic(@NotNull final SourceUnit unit) {
        Objects.requireNonNull(unit, "unit");
        if (this.offset > unit.length()) {
            throw new IllegalArgumentException(
                    "JSON error offset " + this.offset + " exceeds source unit length " + unit.length());
        }
        int end = this.offset;
        if (this.offset < unit.length()) {
            end++;
            if (Character.isHighSurrogate(unit.text().charAt(this.offset))
                    && end < unit.length()
                    && Character.isLowSurrogate(unit.text().charAt(end))) {
                end++;
            }
        }
        final Span span = unit.span(this.offset, end);
        return Diagnostic.builder(this.code, this.message).label(Label.primary(span)).build();
    }

    /**
     * Returns a bounded one-line code, offset and plain message description.
     *
     * @return text in the form {@code ANnnnn at offset: message}
     */
    @NotNull
    @Override
    public String toString() {
        return this.code + " at " + this.offset + ": " + this.message.toPlainString();
    }
}
