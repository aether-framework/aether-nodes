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
package de.splatgames.aether.nodes.lsp.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.ide.format.FormattingOptions;
import de.splatgames.aether.nodes.ide.navigation.DocumentHighlight;
import de.splatgames.aether.nodes.ide.navigation.Hover;
import de.splatgames.aether.nodes.ide.navigation.Markup;
import de.splatgames.aether.nodes.ide.navigation.MarkupKind;
import de.splatgames.aether.nodes.ide.navigation.NavigationTarget;
import de.splatgames.aether.nodes.lsp.ClientCapabilities;
import de.splatgames.aether.nodes.lsp.ProtocolFeature;
import de.splatgames.aether.nodes.lsp.convert.PositionConverter;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspDocumentHighlight;
import de.splatgames.aether.nodes.lsp.protocol.formatting.LspFormattingOptions;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspHover;
import de.splatgames.aether.nodes.lsp.protocol.LspLocation;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspLocationLink;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspMarkupContent;
import de.splatgames.aether.nodes.lsp.protocol.formatting.LspTextEdit;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * Converts protocol-independent hover, navigation and formatting values into LSP values.
 *
 * <p>Each target range is interpreted by the position converter for its own immutable file revision. A target whose
 * text is unavailable is omitted, making navigation conversion total over a captured analysis. URI spellings come from
 * the request context and must be non-null. Formatting edits use positions from the original text, as required for one
 * LSP {@code TextEdit[]} response. Custom protocol formatting properties are intentionally ignored because the IDE
 * formatting option type has no custom-property carrier.
 *
 * <p>All list traversals are iterative, preserve input order and poll cancellation at least every 1,024 elements. The
 * stateless operations are thread-safe and return immutable lists.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class NavigationConversions {

    /**
     * Mask selecting every 1,024th unit of proportional work.
     *
     * <p>The same local polling form occurs in {@link StructureConversions} and {@link FeatureHandlers}.
     */
    private static final int CANCELLATION_MASK = 1_023;

    /**
     * Prevents construction of the stateless conversion namespace.
     */
    private NavigationConversions() {
        throw new AssertionError("no instances");
    }

    /**
     * Converts hover markup and its always-present source range.
     *
     * <p>Markdown remains Markdown only when the client declares it in {@code contentFormat}. Otherwise the same source
     * text is sent as plain text; no Markdown rendering or stripping is attempted. Plain text always remains plain
     * text.
     *
     * @param hover IDE hover value
     * @param positions current-document UTF-16 position converter
     * @param client immutable client capabilities
     * @return converted hover with its source range
     * @throws NullPointerException if an argument is {@code null}
     * @throws IndexOutOfBoundsException if the hover range lies outside the converter text
     */
    @NotNull
    public static LspHover hover(@NotNull final Hover hover,
            @NotNull final PositionConverter positions,
            @NotNull final ClientCapabilities client) {
        Objects.requireNonNull(hover, "hover");
        Objects.requireNonNull(positions, "positions");
        Objects.requireNonNull(client, "client");
        return new LspHover(markup(hover.contents(), client, ProtocolFeature.HOVER_MARKDOWN),
                positions.toRange(hover.range()));
    }

    /**
     * Converts text for the user, as Markdown only for a client that declares it for this place.
     *
     * <p>Otherwise the same source text is sent as plain text; no Markdown rendering or stripping is attempted.
     *
     * @param markup text of the language
     * @param client immutable client capabilities
     * @param markdown feature that declares Markdown for the place where the text is shown
     * @return converted text
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.2.0
     */
    @NotNull
    public static LspMarkupContent markup(@NotNull final Markup markup,
            @NotNull final ClientCapabilities client,
            @NotNull final ProtocolFeature markdown) {
        Objects.requireNonNull(markup, "markup");
        Objects.requireNonNull(client, "client");
        return markup.kind() == MarkupKind.MARKDOWN && client.supports(markdown)
                ? LspMarkupContent.markdown(markup.value())
                : LspMarkupContent.plainText(markup.value());
    }

    /**
     * Converts file-qualified ranges into locations.
     *
     * <p>An entry whose target file has no text in the captured revision is omitted. Every other target uses the exact
     * URI spelling returned by {@code uris}. Input order is preserved.
     *
     * @param ranges file-qualified ranges
     * @param uris target-file URI renderer
     * @param positions target-file position-converter lookup
     * @param cancellation cooperative cancellation token
     * @return immutable locations in input order, excluding unavailable files
     * @throws NullPointerException if an argument or range is {@code null}, or {@code uris} returns {@code null}
     * @throws IndexOutOfBoundsException if a range lies outside its converter text
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    public static List<LspLocation> locations(@NotNull final List<FileRange> ranges,
            @NotNull final Function<? super FileId, String> uris,
            @NotNull final Function<? super FileId, ? extends @Nullable PositionConverter> positions,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(ranges, "ranges");
        Objects.requireNonNull(uris, "uris");
        Objects.requireNonNull(positions, "positions");
        Objects.requireNonNull(cancellation, "cancellation");
        final List<LspLocation> result = new ArrayList<>(ranges.size());
        for (int index = 0; index < ranges.size(); index++) {
            poll(cancellation, index);
            final FileRange range = Objects.requireNonNull(ranges.get(index), "ranges[" + index + "]");
            final FileId file = range.file();
            final PositionConverter converter = positions.apply(file);
            if (converter == null) {
                continue;
            }
            final String uri = Objects.requireNonNull(
                    uris.apply(file), "uris returned null for file " + file.index());
            result.add(new LspLocation(uri, converter.toRange(range.range())));
        }
        return List.copyOf(result);
    }

    /**
     * Converts definition targets to ordinary locations using each target's focus range.
     *
     * <p>This fallback is used for clients without definition-link support. A target whose text is unavailable is
     * omitted.
     *
     * @param targets definition targets in provider order
     * @param uris target-file URI renderer
     * @param positions target-file position-converter lookup
     * @param cancellation cooperative cancellation token
     * @return immutable focus locations in provider order
     * @throws NullPointerException if an argument or target is {@code null}, or {@code uris} returns {@code null}
     * @throws IndexOutOfBoundsException if a focus range lies outside its converter text
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    public static List<LspLocation> definitionLocations(@NotNull final List<NavigationTarget> targets,
            @NotNull final Function<? super FileId, String> uris,
            @NotNull final Function<? super FileId, ? extends @Nullable PositionConverter> positions,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(targets, "targets");
        Objects.requireNonNull(uris, "uris");
        Objects.requireNonNull(positions, "positions");
        Objects.requireNonNull(cancellation, "cancellation");
        final List<FileRange> focusRanges = new ArrayList<>(targets.size());
        for (int index = 0; index < targets.size(); index++) {
            poll(cancellation, index);
            focusRanges.add(Objects.requireNonNull(targets.get(index), "targets[" + index + "]").focus());
        }
        return locations(focusRanges, uris, positions, cancellation);
    }

    /**
     * Converts definition targets to location links with complete and focus target ranges.
     *
     * <p>The origin selection range is absent because the IDE definition result does not carry a separate origin range.
     * A target whose text is unavailable is omitted. Input order is preserved.
     *
     * @param targets definition targets in provider order
     * @param uris target-file URI renderer
     * @param positions target-file position-converter lookup
     * @param cancellation cooperative cancellation token
     * @return immutable definition links in provider order
     * @throws NullPointerException if an argument or target is {@code null}, or {@code uris} returns {@code null}
     * @throws IndexOutOfBoundsException if a target range lies outside its converter text
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    public static List<LspLocationLink> definitionLinks(@NotNull final List<NavigationTarget> targets,
            @NotNull final Function<? super FileId, String> uris,
            @NotNull final Function<? super FileId, ? extends @Nullable PositionConverter> positions,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(targets, "targets");
        Objects.requireNonNull(uris, "uris");
        Objects.requireNonNull(positions, "positions");
        Objects.requireNonNull(cancellation, "cancellation");
        final List<LspLocationLink> result = new ArrayList<>(targets.size());
        for (int index = 0; index < targets.size(); index++) {
            poll(cancellation, index);
            final NavigationTarget target = Objects.requireNonNull(
                    targets.get(index), "targets[" + index + "]");
            final FileId file = target.file();
            final PositionConverter converter = positions.apply(file);
            if (converter == null) {
                continue;
            }
            final String uri = Objects.requireNonNull(
                    uris.apply(file), "uris returned null for file " + file.index());
            result.add(new LspLocationLink(
                    null, uri,
                    converter.toRange(target.fullRange()),
                    converter.toRange(target.focusRange())));
        }
        return List.copyOf(result);
    }

    /**
     * Converts validated document highlights of one document to protocol highlights with an explicit kind.
     *
     * <p>The kind is always written, also for {@code TEXT}, so that a client never has to rely on the protocol default.
     *
     * @param highlights validated highlights in the converter's document
     * @param positions UTF-16 position converter of the requested document
     * @param cancellation cooperative cancellation token
     * @return immutable protocol highlights in input order
     * @throws NullPointerException if an argument or highlight is {@code null}
     * @throws IndexOutOfBoundsException if a highlight range lies outside the converter text
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    public static List<LspDocumentHighlight> documentHighlights(@NotNull final List<DocumentHighlight> highlights,
            @NotNull final PositionConverter positions,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(highlights, "highlights");
        Objects.requireNonNull(positions, "positions");
        Objects.requireNonNull(cancellation, "cancellation");
        final List<LspDocumentHighlight> result = new ArrayList<>(highlights.size());
        for (int index = 0; index < highlights.size(); index++) {
            poll(cancellation, index);
            final DocumentHighlight highlight = Objects.requireNonNull(
                    highlights.get(index), "highlights[" + index + "]");
            final int kind = switch (highlight.kind()) {
                case TEXT -> LspDocumentHighlight.TEXT;
                case READ -> LspDocumentHighlight.READ;
                case WRITE -> LspDocumentHighlight.WRITE;
            };
            result.add(new LspDocumentHighlight(positions.toRange(highlight.range()), kind));
        }
        return List.copyOf(result);
    }

    /**
     * Converts replacements to text edits in original-text coordinates.
     *
     * @param replacements sorted non-overlapping replacements
     * @param positions original-text UTF-16 position converter
     * @param cancellation cooperative cancellation token
     * @return immutable text edits in replacement order
     * @throws NullPointerException if an argument or replacement is {@code null}
     * @throws IndexOutOfBoundsException if a replacement range lies outside the converter text
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    public static List<LspTextEdit> textEdits(@NotNull final List<TextReplacement> replacements,
            @NotNull final PositionConverter positions,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(replacements, "replacements");
        Objects.requireNonNull(positions, "positions");
        Objects.requireNonNull(cancellation, "cancellation");
        final List<LspTextEdit> result = new ArrayList<>(replacements.size());
        for (int index = 0; index < replacements.size(); index++) {
            poll(cancellation, index);
            final TextReplacement replacement = Objects.requireNonNull(
                    replacements.get(index), "replacements[" + index + "]");
            result.add(new LspTextEdit(
                    positions.toRange(replacement.range()), replacement.newText()));
        }
        return List.copyOf(result);
    }

    /**
     * Converts peer formatting options to the IDE's bounded option model.
     *
     * <p>The protocol accepts any unsigned tab size; values clamp to {@code 1..64}. An optional Boolean enables its
     * corresponding policy only when exactly {@link Boolean#TRUE}. Unknown custom properties are ignored because
     * {@link FormattingOptions} has no custom-property carrier.
     *
     * @param options decoded protocol formatting options
     * @return a new bounded IDE option set
     * @throws NullPointerException if {@code options} is {@code null}
     */
    @NotNull
    public static FormattingOptions formattingOptions(@NotNull final LspFormattingOptions options) {
        Objects.requireNonNull(options, "options");
        return FormattingOptions.of(
                        Math.clamp(options.tabSize(), 1, FormattingOptions.MAX_TAB_SIZE),
                        options.insertSpaces())
                .withTrimTrailingWhitespace(Boolean.TRUE.equals(options.trimTrailingWhitespace()))
                .withInsertFinalNewline(Boolean.TRUE.equals(options.insertFinalNewline()))
                .withTrimFinalNewlines(Boolean.TRUE.equals(options.trimFinalNewlines()));
    }

    /**
     * Polls cooperative cancellation at the shared bounded interval.
     *
     * @param cancellation cooperative cancellation token
     * @param index zero-based work index
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    private static void poll(@NotNull final Cancellation cancellation, final int index) {
        if ((index & CANCELLATION_MASK) == 0) {
            cancellation.checkCancelled();
        }
    }
}
