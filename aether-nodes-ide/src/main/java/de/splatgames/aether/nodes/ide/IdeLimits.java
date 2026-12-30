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

package de.splatgames.aether.nodes.ide;

import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Configures finite document, verification, source-lineage and answer bounds for an {@link AnalysisHost}.
 *
 * <p>A document longer than {@link #maxDocumentLength()} UTF-16 units is not parsed or passed to a diagnostics
 * provider; diagnostics instead contain {@code AN0951}. A zero maximum therefore permits only empty documents.
 * Incremental relex verification is disabled at zero and otherwise compares every configured nth incremental result
 * with full
 * tokenization. A host resets its source lineage after the allocated-id count exceeds the reset threshold. A completion
 * list longer than {@link #maxCompletionItems()} is narrowed to the typed prefix, shortened and marked incomplete. A
 * rename that needs more than {@link #maxRenameEdits()} replacements is refused as a whole. Of more code actions than
 * {@link #maxCodeActions()} and more inlay hints than {@link #maxInlayHints()} the first ones are kept.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Wither methods always return a new validated value.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AnalysisHost.Builder#limits(IdeLimits)
 */
public final class IdeLimits {

    /**
     * Default maximum document length in UTF-16 code units.
     */
    public static final int DEFAULT_MAX_DOCUMENT_LENGTH = 16_777_216;

    /**
     * Default source-lineage reset threshold in allocated unit identifiers.
     */
    public static final int DEFAULT_LINEAGE_RESET_THRESHOLD = 536_870_912;

    /**
     * Maximum safe threshold before the source map's default identifier limit is reached.
     */
    public static final int MAX_LINEAGE_RESET_THRESHOLD = 1_073_741_824;

    /**
     * Default largest number of items in one completion list.
     *
     * @since 0.2.0
     */
    public static final int DEFAULT_MAX_COMPLETION_ITEMS = 500;

    /**
     * Default largest number of replacements in one rename.
     *
     * @since 0.2.0
     */
    public static final int DEFAULT_MAX_RENAME_EDITS = 10_000;

    /**
     * Default largest number of code actions from each source of one answer.
     *
     * @since 0.2.0
     */
    public static final int DEFAULT_MAX_CODE_ACTIONS = 256;

    /**
     * Default largest number of inlay hints in one answer.
     *
     * @since 0.2.0
     */
    public static final int DEFAULT_MAX_INLAY_HINTS = 10_000;

    /**
     * Shared default configuration.
     */
    @NotNull
    private static final IdeLimits DEFAULTS = new IdeLimits(
            DEFAULT_MAX_DOCUMENT_LENGTH, 0, DEFAULT_LINEAGE_RESET_THRESHOLD, DEFAULT_MAX_COMPLETION_ITEMS,
            DEFAULT_MAX_RENAME_EDITS, DEFAULT_MAX_CODE_ACTIONS, DEFAULT_MAX_INLAY_HINTS);

    /**
     * Maximum text length served to language features.
     */
    private final int maxDocumentLength;

    /**
     * Verification cadence for successful incremental relex results.
     */
    private final int relexVerification;

    /**
     * Allocated source ids after which the host starts a fresh lineage.
     */
    private final int lineageResetThreshold;

    /**
     * Largest number of items in one completion list.
     *
     * @since 0.2.0
     */
    private final int maxCompletionItems;

    /**
     * Largest number of replacements in one rename.
     *
     * @since 0.2.0
     */
    private final int maxRenameEdits;

    /**
     * Largest number of code actions from each source of one answer.
     *
     * @since 0.2.0
     */
    private final int maxCodeActions;

    /**
     * Largest number of inlay hints in one answer.
     *
     * @since 0.2.0
     */
    private final int maxInlayHints;

    /**
     * Creates a validated immutable limit set.
     *
     * @param maxDocumentLength the maximum UTF-16 document length
     * @param relexVerification the verification cadence, or zero to disable it
     * @param lineageResetThreshold the positive source-id reset threshold
     * @param maxCompletionItems the positive number of items in one completion list
     * @param maxRenameEdits the positive number of replacements in one rename
     * @param maxCodeActions the positive number of code actions from each source of one answer
     * @param maxInlayHints the positive number of inlay hints in one answer
     * @throws IllegalArgumentException if a value is outside its documented range
     */
    private IdeLimits(final int maxDocumentLength, final int relexVerification,
                      final int lineageResetThreshold, final int maxCompletionItems,
                      final int maxRenameEdits, final int maxCodeActions, final int maxInlayHints) {
        if (maxDocumentLength < 0) {
            throw new IllegalArgumentException("maxDocumentLength must be non-negative: " + maxDocumentLength);
        }
        if (relexVerification < 0) {
            throw new IllegalArgumentException("relexVerification must be non-negative: " + relexVerification);
        }
        if (lineageResetThreshold < 1 || lineageResetThreshold > MAX_LINEAGE_RESET_THRESHOLD) {
            throw new IllegalArgumentException("lineageResetThreshold must be between 1 and "
                    + MAX_LINEAGE_RESET_THRESHOLD + ": " + lineageResetThreshold);
        }
        if (maxCompletionItems < 1) {
            throw new IllegalArgumentException("maxCompletionItems must be positive: " + maxCompletionItems);
        }
        if (maxRenameEdits < 1) {
            throw new IllegalArgumentException("maxRenameEdits must be positive: " + maxRenameEdits);
        }
        if (maxCodeActions < 1) {
            throw new IllegalArgumentException("maxCodeActions must be positive: " + maxCodeActions);
        }
        if (maxInlayHints < 1) {
            throw new IllegalArgumentException("maxInlayHints must be positive: " + maxInlayHints);
        }
        this.maxDocumentLength = maxDocumentLength;
        this.relexVerification = relexVerification;
        this.lineageResetThreshold = lineageResetThreshold;
        this.maxCompletionItems = maxCompletionItems;
        this.maxRenameEdits = maxRenameEdits;
        this.maxCodeActions = maxCodeActions;
        this.maxInlayHints = maxInlayHints;
    }

    /**
     * Returns the shared default limits.
     *
     * @return document length 16,777,216, disabled relex verification, lineage threshold 536,870,912, 500 completion
     *         items, 10,000 replacements in one rename, 256 code actions from each source and 10,000 inlay hints
     */
    @NotNull
    @Contract(pure = true)
    public static IdeLimits defaults() {
        return DEFAULTS;
    }

    /**
     * Returns the largest document served to language features.
     *
     * @return the inclusive maximum in UTF-16 code units; zero permits only empty documents
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    @Contract(pure = true)
    public int maxDocumentLength() {
        return this.maxDocumentLength;
    }

    /**
     * Returns the incremental relex verification cadence.
     *
     * @return zero when disabled, otherwise the interval between full comparisons
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    @Contract(pure = true)
    public int relexVerification() {
        return this.relexVerification;
    }

    /**
     * Returns the allocated source-id threshold after which a fresh lineage is created.
     *
     * @return a value from one through {@link #MAX_LINEAGE_RESET_THRESHOLD}
     */
    @Range(from = 1, to = MAX_LINEAGE_RESET_THRESHOLD)
    @Contract(pure = true)
    public int lineageResetThreshold() {
        return this.lineageResetThreshold;
    }

    /**
     * Returns the largest number of items in one completion list.
     *
     * @return the positive bound
     * @since 0.2.0
     * @see Analysis#completion
     */
    @Range(from = 1, to = Integer.MAX_VALUE)
    @Contract(pure = true)
    public int maxCompletionItems() {
        return this.maxCompletionItems;
    }

    /**
     * Returns the largest number of replacements in one rename, counted over all files.
     *
     * @return the positive inclusive bound; a rename that needs more is refused and never shortened
     * @since 0.2.0
     * @see Analysis#rename
     */
    @Range(from = 1, to = Integer.MAX_VALUE)
    @Contract(pure = true)
    public int maxRenameEdits() {
        return this.maxRenameEdits;
    }

    /**
     * Returns the largest number of code actions that one answer takes from each of its two sources: the fixes of
     * diagnostics and the provider of the language.
     *
     * @return the positive bound; what comes after it is left out
     * @since 0.2.0
     * @see Analysis#codeActions
     */
    @Range(from = 1, to = Integer.MAX_VALUE)
    @Contract(pure = true)
    public int maxCodeActions() {
        return this.maxCodeActions;
    }

    /**
     * Returns the largest number of inlay hints in one answer.
     *
     * @return the positive bound; of more hints in the asked range the first ones are kept
     * @since 0.2.0
     * @see Analysis#inlayHints
     */
    @Range(from = 1, to = Integer.MAX_VALUE)
    @Contract(pure = true)
    public int maxInlayHints() {
        return this.maxInlayHints;
    }

    /**
     * Copies the limits with a different maximum document length.
     *
     * @param chars the inclusive maximum in UTF-16 code units
     * @return a new validated limits value
     * @throws IllegalArgumentException if {@code chars} is negative
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public IdeLimits withMaxDocumentLength(
            @Range(from = 0, to = Integer.MAX_VALUE) final int chars) {
        return new IdeLimits(chars, this.relexVerification, this.lineageResetThreshold, this.maxCompletionItems,
                this.maxRenameEdits, this.maxCodeActions, this.maxInlayHints);
    }

    /**
     * Copies the limits with a different incremental verification cadence.
     *
     * @param everyNth zero to disable verification, otherwise the positive cadence
     * @return a new validated limits value
     * @throws IllegalArgumentException if {@code everyNth} is negative
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public IdeLimits withRelexVerification(
            @Range(from = 0, to = Integer.MAX_VALUE) final int everyNth) {
        return new IdeLimits(this.maxDocumentLength, everyNth, this.lineageResetThreshold, this.maxCompletionItems,
                this.maxRenameEdits, this.maxCodeActions, this.maxInlayHints);
    }

    /**
     * Copies the limits with a different source-lineage reset threshold.
     *
     * @param allocatedIds the positive allocated-id threshold
     * @return a new validated limits value
     * @throws IllegalArgumentException if {@code allocatedIds} is outside one through
     *                                  {@link #MAX_LINEAGE_RESET_THRESHOLD}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public IdeLimits withLineageResetThreshold(
            @Range(from = 1, to = MAX_LINEAGE_RESET_THRESHOLD) final int allocatedIds) {
        return new IdeLimits(this.maxDocumentLength, this.relexVerification, allocatedIds, this.maxCompletionItems,
                this.maxRenameEdits, this.maxCodeActions, this.maxInlayHints);
    }

    /**
     * Copies the limits with a different bound for completion lists.
     *
     * @param items the positive number of items in one completion list
     * @return a new validated limits value
     * @throws IllegalArgumentException if {@code items} is less than one
     * @since 0.2.0
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public IdeLimits withMaxCompletionItems(
            @Range(from = 1, to = Integer.MAX_VALUE) final int items) {
        return new IdeLimits(this.maxDocumentLength, this.relexVerification, this.lineageResetThreshold, items,
                this.maxRenameEdits, this.maxCodeActions, this.maxInlayHints);
    }

    /**
     * Copies the limits with a different bound for renames.
     *
     * @param edits the positive number of replacements in one rename
     * @return a new validated limits value
     * @throws IllegalArgumentException if {@code edits} is less than one
     * @since 0.2.0
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public IdeLimits withMaxRenameEdits(
            @Range(from = 1, to = Integer.MAX_VALUE) final int edits) {
        return new IdeLimits(this.maxDocumentLength, this.relexVerification, this.lineageResetThreshold,
                this.maxCompletionItems, edits, this.maxCodeActions, this.maxInlayHints);
    }

    /**
     * Copies the limits with a different bound for code actions.
     *
     * @param actions the positive number of actions from each source of one answer
     * @return a new validated limits value
     * @throws IllegalArgumentException if {@code actions} is less than one
     * @since 0.2.0
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public IdeLimits withMaxCodeActions(
            @Range(from = 1, to = Integer.MAX_VALUE) final int actions) {
        return new IdeLimits(this.maxDocumentLength, this.relexVerification, this.lineageResetThreshold,
                this.maxCompletionItems, this.maxRenameEdits, actions, this.maxInlayHints);
    }

    /**
     * Copies the limits with a different bound for inlay hints.
     *
     * @param hints the positive number of hints in one answer
     * @return a new validated limits value
     * @throws IllegalArgumentException if {@code hints} is less than one
     * @since 0.2.0
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public IdeLimits withMaxInlayHints(
            @Range(from = 1, to = Integer.MAX_VALUE) final int hints) {
        return new IdeLimits(this.maxDocumentLength, this.relexVerification, this.lineageResetThreshold,
                this.maxCompletionItems, this.maxRenameEdits, this.maxCodeActions, hints);
    }

    /**
     * Compares all configured bounds.
     *
     * @param object the value to compare
     * @return {@code true} when every configured value is equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object object) {
        return this == object || (object instanceof IdeLimits other
                && this.maxDocumentLength == other.maxDocumentLength
                && this.relexVerification == other.relexVerification
                && this.lineageResetThreshold == other.lineageResetThreshold
                && this.maxCompletionItems == other.maxCompletionItems
                && this.maxRenameEdits == other.maxRenameEdits
                && this.maxCodeActions == other.maxCodeActions
                && this.maxInlayHints == other.maxInlayHints);
    }

    /**
     * Hashes all configured bounds.
     *
     * @return a deterministic component hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return Objects.hash(this.maxDocumentLength, this.relexVerification, this.lineageResetThreshold,
                this.maxCompletionItems, this.maxRenameEdits, this.maxCodeActions, this.maxInlayHints);
    }

    /**
     * Returns every configured bound without document content.
     *
     * @return a bounded configuration description
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "IdeLimits[maxDocumentLength=" + this.maxDocumentLength + ", relexVerification="
                + this.relexVerification + ", lineageResetThreshold=" + this.lineageResetThreshold
                + ", maxCompletionItems=" + this.maxCompletionItems
                + ", maxRenameEdits=" + this.maxRenameEdits
                + ", maxCodeActions=" + this.maxCodeActions
                + ", maxInlayHints=" + this.maxInlayHints + "]";
    }
}
