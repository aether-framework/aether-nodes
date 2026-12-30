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

import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Tells a signature help provider what made the client ask and what it shows at the moment.
 *
 * <p>The trigger is a hint, and a provider that ignores it stays correct. The label of the active signature is worth a
 * look: when the user has picked another overload by hand, help that jumps back with every typed character is
 * annoying.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see SignatureHelpProvider#signatureHelp
 */
public final class SignatureHelpTrigger {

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
     * Whether the client already shows help.
     */
    private final boolean retrigger;

    /**
     * Label of the signature that is active in the client, or {@code null}.
     */
    @Nullable
    private final String activeSignature;

    /**
     * Stores validated components.
     *
     * @param kind what made the client ask
     * @param character typed character, present exactly for {@link Kind#CHARACTER}
     * @param retrigger whether the client already shows help
     * @param activeSignature label of the active signature, or {@code null}
     */
    private SignatureHelpTrigger(@NotNull final Kind kind, @Nullable final Character character,
                                 final boolean retrigger, @Nullable final String activeSignature) {
        this.kind = kind;
        this.character = character;
        this.retrigger = retrigger;
        this.activeSignature = activeSignature;
    }

    /**
     * Creates the trigger of an explicit request.
     *
     * @return a trigger of kind {@link Kind#INVOKED}
     */
    @NotNull
    @Contract("-> new")
    public static SignatureHelpTrigger invoked() {
        return new SignatureHelpTrigger(Kind.INVOKED, null, false, null);
    }

    /**
     * Creates the trigger of a typed trigger character.
     *
     * @param character the typed character
     * @return a trigger of kind {@link Kind#CHARACTER}
     */
    @NotNull
    @Contract("_ -> new")
    public static SignatureHelpTrigger character(final char character) {
        return new SignatureHelpTrigger(Kind.CHARACTER, character, false, null);
    }

    /**
     * Creates the trigger of a moved caret or a changed text while help is shown.
     *
     * @return a trigger of kind {@link Kind#CONTENT_CHANGE}
     */
    @NotNull
    @Contract("-> new")
    public static SignatureHelpTrigger contentChange() {
        return new SignatureHelpTrigger(Kind.CONTENT_CHANGE, null, false, null);
    }

    /**
     * Tells whether the client already shows help.
     *
     * @param retrigger whether help is shown
     * @return a copy with the value
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public SignatureHelpTrigger withRetrigger(final boolean retrigger) {
        return new SignatureHelpTrigger(this.kind, this.character, retrigger, this.activeSignature);
    }

    /**
     * Names the signature that is active in the client.
     *
     * @param label label of the signature
     * @return a copy with the label
     * @throws NullPointerException if {@code label} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public SignatureHelpTrigger withActiveSignature(@NotNull final String label) {
        return new SignatureHelpTrigger(this.kind, this.character, this.retrigger,
                Objects.requireNonNull(label, "label"));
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
     * Reports whether the client already shows help.
     *
     * @return whether help is shown
     */
    @Contract(pure = true)
    public boolean retrigger() {
        return this.retrigger;
    }

    /**
     * Returns the label of the signature that is active in the client.
     *
     * <p>Keep the signature with this label active as long as it still fits the call. The value comes back from the
     * client and may name a signature that no longer exists.
     *
     * @return the label, or {@code null} when no help is shown
     */
    @Nullable
    @Contract(pure = true)
    public String activeSignature() {
        return this.activeSignature;
    }

    /**
     * Compares all components.
     *
     * @param object the value to compare
     * @return whether all components are equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object object) {
        return this == object || object instanceof SignatureHelpTrigger other
                && this.kind == other.kind
                && this.retrigger == other.retrigger
                && Objects.equals(this.character, other.character)
                && Objects.equals(this.activeSignature, other.activeSignature);
    }

    /**
     * Hashes the frozen kind ordinal and the other components, so that the hash is stable across runs.
     *
     * @return a deterministic component hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return Objects.hash(this.kind.ordinal(), this.character, this.retrigger, this.activeSignature);
    }

    /**
     * Summarizes the trigger without the label of the active signature.
     *
     * @return kind, character and whether help is shown
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "SignatureHelpTrigger[kind=" + this.kind + ", character=" + this.character
                + ", retrigger=" + this.retrigger + ']';
    }

    /**
     * Names what made a client ask for signature help. The constant set is frozen.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public enum Kind {
        /**
         * The user asked explicitly, or the client did not say why it asks.
         */
        INVOKED,
        /**
         * The user typed one of the registered characters.
         */
        CHARACTER,
        /**
         * The caret moved or the text changed while help is shown.
         */
        CONTENT_CHANGE
    }
}
