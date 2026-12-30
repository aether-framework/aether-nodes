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

import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.QueryFailedException;
import de.splatgames.aether.nodes.pipeline.query.QueryFrame;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;

/**
 * Supplies never-evaluated query definitions that label request-feature failures.
 *
 * <p>{@link QueryFrame} requires a query definition. These definitions provide stable operation names without adding
 * feature-result memo entries to the incremental engine.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class FeatureOperations {

    /**
     * Semantic and syntactic highlighting operation label.
     */
    @NotNull
    public static final QueryDef<FileId, Object> HIGHLIGHTS = label("ide.highlights");

    /**
     * Folding-range operation label.
     */
    @NotNull
    public static final QueryDef<FileId, Object> FOLDING = label("ide.folding");

    /**
     * Inlay-hint operation label.
     *
     * @since 0.2.0
     */
    @NotNull
    public static final QueryDef<FileId, Object> INLAY_HINTS = label("ide.inlayHint");

    /**
     * Operation label of the tooltip that is computed when the user points at an inlay hint.
     *
     * @since 0.2.0
     */
    @NotNull
    public static final QueryDef<FileId, Object> INLAY_HINT_RESOLVE = label("ide.inlayHintResolve");

    /**
     * Document-symbol operation label.
     */
    @NotNull
    public static final QueryDef<FileId, Object> SYMBOLS = label("ide.symbols");

    /**
     * Document-link operation label.
     */
    @NotNull
    public static final QueryDef<FileId, Object> LINKS = label("ide.links");

    /**
     * Hover operation label.
     */
    @NotNull
    public static final QueryDef<FileId, Object> HOVER = label("ide.hover");

    /**
     * Definition-navigation operation label.
     */
    @NotNull
    public static final QueryDef<FileId, Object> DEFINITION = label("ide.definition");

    /**
     * Reference-discovery operation label.
     */
    @NotNull
    public static final QueryDef<FileId, Object> REFERENCES = label("ide.references");

    /**
     * Document-highlight operation label, used for registered and reference-derived highlights alike.
     */
    @NotNull
    public static final QueryDef<FileId, Object> DOCUMENT_HIGHLIGHTS = label("ide.documentHighlights");

    /**
     * Formatting operation label.
     */
    @NotNull
    public static final QueryDef<FileId, Object> FORMAT = label("ide.format");

    /**
     * Operation label of an action that a caller runs with the feature context of one file.
     *
     * @since 0.2.0
     */
    @NotNull
    public static final QueryDef<FileId, Object> REQUEST = label("ide.request");

    /**
     * Completion operation label.
     *
     * @since 0.2.0
     */
    @NotNull
    public static final QueryDef<FileId, Object> COMPLETION = label("ide.completion");

    /**
     * Operation label of loading the details of one completion item.
     *
     * @since 0.2.0
     */
    @NotNull
    public static final QueryDef<FileId, Object> COMPLETION_RESOLVE = label("ide.completionResolve");

    /**
     * Signature help operation label.
     *
     * @since 0.2.0
     */
    @NotNull
    public static final QueryDef<FileId, Object> SIGNATURE_HELP = label("ide.signatureHelp");

    /**
     * Code-action operation label, used for the fixes of diagnostics and the actions of the language alike.
     *
     * @since 0.2.0
     */
    @NotNull
    public static final QueryDef<FileId, Object> CODE_ACTIONS = label("ide.codeAction");

    /**
     * Operation label of the edit that a lazy code action computes when it is picked.
     *
     * @since 0.2.0
     */
    @NotNull
    public static final QueryDef<FileId, Object> CODE_ACTION_RESOLVE = label("ide.codeActionResolve");

    /**
     * Operation label of the check before a rename.
     *
     * @since 0.2.0
     */
    @NotNull
    public static final QueryDef<FileId, Object> PREPARE_RENAME = label("ide.prepareRename");

    /**
     * Rename operation label.
     *
     * @since 0.2.0
     */
    @NotNull
    public static final QueryDef<FileId, Object> RENAME = label("ide.rename");

    /**
     * Prevents construction of the static operation holder.
     */
    private FeatureOperations() {
        throw new AssertionError("no instances");
    }

    /**
     * Creates a query definition whose provider always rejects evaluation.
     *
     * @param name the stable operation name
     * @return a new label definition
     */
    @NotNull
    private static QueryDef<FileId, Object> label(@NotNull final String name) {
        return QueryDef.of(name, (@NotNull final QueryContext context, @NotNull final FileId file) ->
                neverEvaluated(name));
    }

    /**
     * Rejects accidental evaluation of an operation label.
     *
     * @param name the operation name
     * @return no value because the method always throws
     * @throws IllegalStateException on every call
     */
    @NotNull
    private static Object neverEvaluated(@NotNull final String name) {
        throw new IllegalStateException(name + " labels a feature request and is never evaluated");
    }

    /**
     * Wraps a provider or result-validation failure with one stable operation frame.
     *
     * @param operation the never-evaluated feature operation
     * @param file the requested file
     * @param path the requested canonical path
     * @param cause the provider or validation failure
     * @return a query failure whose failed frame is the feature operation
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static QueryFailedException failure(@NotNull final QueryDef<FileId, ?> operation,
                                        @NotNull final FileId file,
                                        @NotNull final VfsPath path,
                                        @NotNull final Throwable cause) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(cause, "cause");
        final String description = operation.name() + " of " + bounded(path.value());
        return QueryFailedException.of(List.of(new QueryFrame(operation, file, description)), cause);
    }

    /**
     * Bounds a path in a query frame without splitting a surrogate pair.
     *
     * @param value the canonical path spelling
     * @return at most 200 UTF-16 units including a truncation marker
     */
    @NotNull
    static String bounded(@NotNull final String value) {
        if (value.length() <= 200) {
            return value;
        }
        int end = 197;
        if (Character.isHighSurrogate(value.charAt(end - 1)) && Character.isLowSurrogate(value.charAt(end))) {
            end--;
        }
        return value.substring(0, end) + "...";
    }
}
