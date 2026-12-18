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

package de.splatgames.aether.nodes.preprocess.token.internal;

import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.kind.Vocabulary;
import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Provides an immutable token-input snapshot of session rows plus a synthetic EOF.
 *
 * <p>Spellings are materialized while pending scratch units remain readable, so a callback may inspect a captured slice
 * after its callback has ended without retaining mutable row storage. A private row copy preserves hide sets and source
 * metadata for callback output imported back into the owning session.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class RowInput implements TokenInput {

    /**
     * Session identity accepted for row re-import.
     */
    @NotNull private final TokenSession owner;
    /**
     * Governing vocabulary.
     */
    @NotNull private final Vocabulary vocabulary;
    /**
     * Private copied non-EOF rows.
     */
    @NotNull private final Rows rows;
    /**
     * Public flags including derived adjacency and EOF.
     */
    @NotNull private final byte[] flags;
    /**
     * Materialized spellings including empty EOF.
     */
    @NotNull private final String[] texts;
    /**
     * Synthetic EOF location.
     */
    @NotNull private final Span eof;

    /**
     * Copies one complete row buffer.
     *
     * @param owner owning session
     * @param source source rows
     * @param emptyAnchor EOF anchor when {@code source} is empty
     * @throws NullPointerException if an argument is {@code null}
     */
    RowInput(@NotNull final TokenSession owner,
            @NotNull final Rows source,
            @NotNull final Span emptyAnchor) {
        this.owner = Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(emptyAnchor, "emptyAnchor");
        this.vocabulary = owner.config().vocabulary();
        this.rows = new Rows(source.size());
        this.flags = new byte[source.size() + 1];
        this.texts = new String[source.size() + 1];
        for (int index = 0; index < source.size(); index++) {
            final Span anchor = Span.of(
                    source.locationUnit(index), source.locationStart(index), source.locationEnd(index));
            owner.rowOperation(anchor);
            this.rows.appendFrom(source, index);
            int tokenFlags = source.flags(index) & TokenFlags.ALL & ~TokenFlags.JOINT_WITH_NEXT;
            if (index + 1 < source.size()
                    && (source.auxiliary(index + 1) & Rows.SPACE_BEFORE) == 0) {
                tokenFlags |= TokenFlags.JOINT_WITH_NEXT;
            }
            this.flags[index] = (byte) tokenFlags;
            this.texts[index] = owner.text(source, index);
        }
        this.texts[source.size()] = "";
        if (source.size() == 0) {
            this.eof = Span.of(emptyAnchor.unit(), emptyAnchor.end(), emptyAnchor.end());
        } else {
            final int last = source.size() - 1;
            this.eof = Span.of(
                    source.locationUnit(last), source.locationEnd(last), source.locationEnd(last));
        }
    }

    /**
     * Returns the owning session identity.
     *
     * @return owning session
     */
    @NotNull
    @Contract(pure = true)
    TokenSession owner() {
        return this.owner;
    }

    /**
     * Appends one retained row to a same-session destination.
     *
     * @param destination destination row store
     * @param index non-EOF token index
     * @return appended destination index
     * @throws NullPointerException if {@code destination} is {@code null}
     * @throws IndexOutOfBoundsException if {@code index} is invalid or denotes EOF
     */
    int appendRow(@NotNull final Rows destination, final int index) {
        Objects.requireNonNull(destination, "destination");
        Objects.checkIndex(index, this.rows.size());
        return destination.appendFrom(this.rows, index);
    }

    /**
     * Returns one retained hide-set id.
     *
     * @param index non-EOF token index
     * @return canonical hide-set id
     * @throws IndexOutOfBoundsException if {@code index} is invalid or denotes EOF
     */
    int hideSet(final int index) {
        Objects.checkIndex(index, this.rows.size());
        return this.rows.hideSet(index);
    }

    /**
     * Returns the governing vocabulary.
     *
     * @return token vocabulary
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public Vocabulary vocabulary() {
        return this.vocabulary;
    }

    /**
     * Returns the token count including synthetic EOF.
     *
     * @return positive token count
     */
    @Override
    @Contract(pure = true)
    public int size() {
        return this.rows.size() + 1;
    }

    /**
     * Returns one token kind.
     *
     * @param index token index
     * @return row kind or EOF
     * @throws IndexOutOfBoundsException if {@code index} is invalid
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public SyntaxKind kind(final int index) {
        Objects.checkIndex(index, this.size());
        return index == this.rows.size()
                ? this.vocabulary.eof()
                : this.vocabulary.registry().kind(this.rows.kind(index));
    }

    /**
     * Returns one registry-local kind id.
     *
     * @param index token index
     * @return row kind id or EOF id
     * @throws IndexOutOfBoundsException if {@code index} is invalid
     */
    @Override
    @Contract(pure = true)
    public int kindId(final int index) {
        Objects.checkIndex(index, this.size());
        return index == this.rows.size() ? this.vocabulary.eof().id() : this.rows.kind(index);
    }

    /**
     * Returns public token flags.
     *
     * @param index token index
     * @return flags contained by {@link TokenFlags#ALL}
     * @throws IndexOutOfBoundsException if {@code index} is invalid
     */
    @Override
    @Contract(pure = true)
    public int flags(final int index) {
        Objects.checkIndex(index, this.flags.length);
        return this.flags[index] & 0xff & TokenFlags.ALL;
    }

    /**
     * Returns one location unit id.
     *
     * @param index token index
     * @return source-unit id
     * @throws IndexOutOfBoundsException if {@code index} is invalid
     */
    @Override
    @Contract(pure = true)
    public int unitId(final int index) {
        Objects.checkIndex(index, this.size());
        return index == this.rows.size() ? this.eof.unit().index() : this.rows.locationUnit(index);
    }

    /**
     * Returns one location start.
     *
     * @param index token index
     * @return inclusive UTF-16 offset
     * @throws IndexOutOfBoundsException if {@code index} is invalid
     */
    @Override
    @Contract(pure = true)
    public int start(final int index) {
        Objects.checkIndex(index, this.size());
        return index == this.rows.size() ? this.eof.start() : this.rows.locationStart(index);
    }

    /**
     * Returns one location end.
     *
     * @param index token index
     * @return exclusive UTF-16 offset
     * @throws IndexOutOfBoundsException if {@code index} is invalid
     */
    @Override
    @Contract(pure = true)
    public int end(final int index) {
        Objects.checkIndex(index, this.size());
        return index == this.rows.size() ? this.eof.end() : this.rows.locationEnd(index);
    }

    /**
     * Returns one materialized spelling.
     *
     * @param index token index
     * @return exact spelling, empty for EOF
     * @throws IndexOutOfBoundsException if {@code index} is invalid
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String text(final int index) {
        Objects.checkIndex(index, this.texts.length);
        return this.texts[index];
    }

    /**
     * Compares one materialized spelling.
     *
     * @param index token index
     * @param expected expected complete spelling
     * @return whether spellings agree
     * @throws NullPointerException if {@code expected} is {@code null}
     * @throws IndexOutOfBoundsException if {@code index} is invalid
     */
    @Override
    @Contract(pure = true)
    public boolean textEquals(final int index, @NotNull final String expected) {
        Objects.requireNonNull(expected, "expected");
        Objects.checkIndex(index, this.texts.length);
        return this.texts[index].equals(expected);
    }
}
