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

package de.splatgames.aether.nodes.ide.completion;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Tells a completion provider what made the client ask.
 *
 * <p>The trigger is a hint. A provider that ignores it stays correct, because the text before the caret already
 * contains a typed trigger character. It helps where the same place needs a different answer: after a typed character a
 * provider can stay silent, while an explicit request deserves everything it knows.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see CompletionProvider#complete
 */
public final class CompletionTrigger {

    /**
     * What made the client ask.
     */
    @NotNull
    private final Kind kind;

    /**
     * Typed trigger character, present exactly for {@link Kind#CHARACTER}.
     */
    @Nullable
    private final Character character;

    /**
     * Stores validated components.
     *
     * @param kind what made the client ask
     * @param character typed character, present exactly for {@link Kind#CHARACTER}
     */
    private CompletionTrigger(@NotNull final Kind kind, @Nullable final Character character) {
        this.kind = kind;
        this.character = character;
    }

    /**
     * Creates the trigger of an explicit request, or of typing a word.
     *
     * @return a trigger of kind {@link Kind#INVOKED}
     */
    @NotNull
    @Contract("-> new")
    public static CompletionTrigger invoked() {
        return new CompletionTrigger(Kind.INVOKED, null);
    }

    /**
     * Creates the trigger of a typed trigger character.
     *
     * @param character the typed character, which stands directly before the caret
     * @return a trigger of kind {@link Kind#CHARACTER}
     */
    @NotNull
    @Contract("_ -> new")
    public static CompletionTrigger character(final char character) {
        return new CompletionTrigger(Kind.CHARACTER, character);
    }

    /**
     * Creates the trigger of a repeated request after an incomplete list.
     *
     * @return a trigger of kind {@link Kind#INCOMPLETE}
     */
    @NotNull
    @Contract("-> new")
    public static CompletionTrigger incomplete() {
        return new CompletionTrigger(Kind.INCOMPLETE, null);
    }

    /**
     * Returns what made the client ask.
     *
     * @return the kind
     */
    @NotNull
    @Contract(pure = true)
    public Kind kind() {
        return this.kind;
    }

    /**
     * Returns the typed trigger character.
     *
     * @return the character, or {@code null} for a kind other than {@link Kind#CHARACTER}
     */
    @Nullable
    @Contract(pure = true)
    public Character character() {
        return this.character;
    }

    /**
     * Hashes the frozen kind ordinal and the character, so that the hash is stable across runs.
     *
     * @return a deterministic component hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return 31 * this.kind.ordinal() + Objects.hashCode(this.character);
    }

    /**
     * Compares kind and character.
     *
     * @param object the value to compare
     * @return whether both components are equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object object) {
        return object instanceof CompletionTrigger other
                && this.kind == other.kind
                && Objects.equals(this.character, other.character);
    }

    /**
     * Names the kind and the character.
     *
     * @return a description such as {@code CompletionTrigger[kind=CHARACTER, character=.]}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "CompletionTrigger[kind=" + this.kind + ", character=" + this.character + ']';
    }

    /**
     * Names what made a client ask for completion. The constant set is frozen.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public enum Kind {
        /**
         * The user asked explicitly or typed a word, or the client did not say why it asks.
         */
        INVOKED,
        /**
         * The user typed one of the registered trigger characters.
         */
        CHARACTER,
        /**
         * The previous list was incomplete and the user went on typing.
         */
        INCOMPLETE
    }
}
