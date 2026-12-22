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
import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.ide.completion.CompletionItem;
import de.splatgames.aether.nodes.ide.completion.CompletionList;
import de.splatgames.aether.nodes.ide.completion.CompletionTrigger;
import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonBoolean;
import de.splatgames.aether.nodes.json.JsonNumber;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.lsp.ClientCapabilities;
import de.splatgames.aether.nodes.lsp.ProtocolFeature;
import de.splatgames.aether.nodes.lsp.convert.PositionConverter;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import de.splatgames.aether.nodes.lsp.protocol.completion.LspCompletionItem;
import de.splatgames.aether.nodes.lsp.protocol.completion.LspCompletionList;
import de.splatgames.aether.nodes.lsp.protocol.completion.LspCompletionParams;
import de.splatgames.aether.nodes.lsp.protocol.formatting.LspTextEdit;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Converts completion lists of the IDE layer to protocol lists that fit the capabilities of one client.
 *
 * <p>An instance reads the capabilities once for a whole list. Every item gets an explicit edit, so that no client has
 * to guess which word the text replaces, and a sort text that keeps the order of the provider. The data of an item is
 * wrapped together with the document it belongs to; {@link #data} and {@link #ownData} are the two sides of that shape.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class CompletionConversions {

    /**
     * Mask selecting every 1,024th unit of proportional work, as in {@link NavigationConversions}.
     */
    private static final int CANCELLATION_MASK = 1_023;

    /**
     * Exact capability path declaring graceful handling of all item kinds.
     */
    private static final String KIND_VALUE_SET = "textDocument.completion.completionItemKind.valueSet";

    /**
     * Exact capability path listing the ways in which the client treats white space of an inserted text.
     */
    private static final String MODE_VALUE_SET =
            "textDocument.completion.completionItem.insertTextModeSupport.valueSet";

    /**
     * Protocol number of the mode that inserts a text as it is.
     */
    @NotNull
    private static final JsonNumber AS_IS = JsonNumber.of(1);

    /**
     * Last kind of the first protocol version, which every client knows without declaring it.
     */
    private static final int LAST_INITIAL_KIND = 18;

    /**
     * Protocol number of a request caused by a trigger character.
     */
    private static final int TRIGGER_CHARACTER = 2;

    /**
     * Protocol number of a repeated request after an incomplete list.
     */
    private static final int TRIGGER_INCOMPLETE = 3;

    /**
     * Smallest width of a sort text.
     */
    private static final int SORT_WIDTH = 5;

    /**
     * Name of the data member that marks an item of this server, with the version of the shape as its value.
     */
    private static final String DATA_MARK = "an";

    /**
     * Version of the data shape.
     */
    @NotNull
    private static final JsonNumber DATA_VERSION = JsonNumber.of(1);

    /**
     * Name of the data member with the document URI.
     */
    private static final String DATA_URI = "uri";

    /**
     * Name of the data member with the value of the provider.
     */
    private static final String DATA_VALUE = "data";

    /**
     * Name of the data member that is {@code true} when the provider promised edits on resolve, and absent otherwise.
     */
    private static final String DATA_EDITS = "edits";

    /**
     * Final caret place in the snippet syntax of the protocol.
     */
    private static final String CARET_PLACE = "${0}";

    /**
     * Order of positions in a document.
     */
    @NotNull
    private static final Comparator<LspPosition> POSITIONS =
            Comparator.comparingInt(LspPosition::line).thenComparingInt(LspPosition::character);

    /**
     * Capabilities of the client.
     */
    @NotNull
    private final ClientCapabilities client;

    /**
     * Item kinds the client declared beyond the initial ones, indexed by number.
     */
    private final boolean @NotNull [] kinds;

    /**
     * Whether an edit may carry separate insert and replace ranges.
     */
    private final boolean insertReplace;

    /**
     * Whether deprecation is sent as a tag.
     */
    private final boolean tags;

    /**
     * Whether deprecation may be sent as the older flag.
     */
    private final boolean deprecated;

    /**
     * Whether an item may ask to be selected.
     */
    private final boolean preselect;

    /**
     * Whether the text of an edit may be a snippet, which is the only way to place the caret.
     */
    private final boolean snippets;

    /**
     * Whether an item may ask the client to leave its white space alone.
     */
    private final boolean asIs;

    /**
     * Reads the capabilities that shape completion items.
     *
     * @param client capabilities of the client
     * @throws NullPointerException if {@code client} is {@code null}
     */
    public CompletionConversions(@NotNull final ClientCapabilities client) {
        this.client = Objects.requireNonNull(client, "client");
        this.kinds = kinds(client);
        this.insertReplace = client.supports(ProtocolFeature.COMPLETION_INSERT_REPLACE);
        this.tags = client.supports(ProtocolFeature.COMPLETION_TAGS);
        this.deprecated = client.supports(ProtocolFeature.COMPLETION_DEPRECATED);
        this.preselect = client.supports(ProtocolFeature.COMPLETION_PRESELECT);
        this.snippets = client.supports(ProtocolFeature.COMPLETION_SNIPPETS);
        this.asIs = client.find(MODE_VALUE_SET) instanceof JsonArray modes && modes.elements().contains(AS_IS);
    }

    /**
     * Tells how a completion request came about.
     *
     * <p>A request without a context, with an unknown kind or with a trigger that is not exactly one character counts
     * as an invocation by the user. The answer is then still useful, while an error would only hide the list.
     *
     * @param params decoded request parameters
     * @return the trigger for the provider
     * @throws NullPointerException if {@code params} is {@code null}
     */
    @NotNull
    public static CompletionTrigger trigger(@NotNull final LspCompletionParams params) {
        final Integer kind = Objects.requireNonNull(params, "params").triggerKind();
        final String character = params.triggerCharacter();
        if (kind != null && kind == TRIGGER_INCOMPLETE) {
            return CompletionTrigger.incomplete();
        }
        final Character typed = triggerCharacter(kind, character);
        return typed == null ? CompletionTrigger.invoked() : CompletionTrigger.character(typed);
    }

    /**
     * Reads the trigger character of a completion or signature help request.
     *
     * @param kind trigger kind of the request, or {@code null}; both requests use the same number
     * @param character trigger character as the client sent it, or {@code null}
     * @return the character, or {@code null} for another kind and for anything but exactly one character
     */
    @Nullable
    static Character triggerCharacter(@Nullable final Integer kind, @Nullable final String character) {
        return kind != null && kind == TRIGGER_CHARACTER && character != null && character.length() == 1
                ? character.charAt(0) : null;
    }

    /**
     * Converts a validated list.
     *
     * @param list completion list with ranges in the converter's document
     * @param offset caret offset of the request
     * @param uri document URI as the client spelled it
     * @param positions UTF-16 position converter of the requested document
     * @param cancellation cooperative cancellation token
     * @return the protocol list with the items in the same order
     * @throws NullPointerException if an argument is {@code null}
     * @throws IndexOutOfBoundsException if a range or the caret lies outside the converter text
     * @throws IllegalArgumentException if an additional edit collides with the range its item replaces
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public LspCompletionList list(@NotNull final CompletionList list,
            final int offset,
            @NotNull final String uri,
            @NotNull final PositionConverter positions,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(list, "list");
        Objects.requireNonNull(uri, "uri");
        Objects.requireNonNull(positions, "positions");
        Objects.requireNonNull(cancellation, "cancellation");
        final LspPosition caret = positions.toPosition(offset);
        final LspRange range = positions.toRange(list.range());
        final List<CompletionItem> items = list.items();
        final int width = Math.max(SORT_WIDTH, Integer.toString(items.size()).length());
        final List<LspCompletionItem> result = new ArrayList<>(items.size());
        for (int index = 0; index < items.size(); index++) {
            if ((index & CANCELLATION_MASK) == 0) {
                cancellation.checkCancelled();
            }
            final CompletionItem item = items.get(index);
            final TextReplacement own = item.edit();
            final LspRange replaced = own == null ? range : positions.toRange(own.range());
            result.add(this.item(item, sortText(index, width), replaced, caret, uri)
                    .additionalTextEdits(additionalEdits(item.additionalEdits(), replaced, positions)).build());
        }
        return new LspCompletionList(list.isIncomplete(), result);
    }

    /**
     * Converts one item except for its additional edits.
     *
     * @param item source item
     * @param sortText text that keeps the place of the item
     * @param range range the item replaces
     * @param caret caret position of the request
     * @param uri document URI as the client spelled it
     * @return the protocol item, still open for the additional edits
     */
    @NotNull
    private LspCompletionItem.Builder item(@NotNull final CompletionItem item,
            @NotNull final String sortText,
            @NotNull final LspRange range,
            @NotNull final LspPosition caret,
            @NotNull final String uri) {
        final LspCompletionItem.Builder result = LspCompletionItem.builder(item.label())
                .kind(this.kind(item))
                .detail(item.detail())
                .preselect(item.preselected() && this.preselect)
                .sortText(sortText)
                .filterText(item.filterText().equals(item.label()) ? null : item.filterText());
        if (item.documentation() != null) {
            result.documentation(NavigationConversions.markup(
                    item.documentation(), this.client, ProtocolFeature.COMPLETION_DOCUMENTATION_MARKDOWN));
        }
        if (item.deprecated() && this.tags) {
            result.tags(List.of(LspCompletionItem.TAG_DEPRECATED));
        } else {
            result.deprecated(item.deprecated() && this.deprecated);
        }
        final boolean snippet = item.caret() != null && this.snippets;
        result.snippet(snippet).asIs(this.asIs && isAdjustable(item.insertText()));
        final LspTextEdit edit = new LspTextEdit(range,
                snippet ? snippet(item.insertText(), item.caret()) : item.insertText());
        if (this.insertReplace && !range.end().equals(caret)) {
            result.textEdit(edit, new LspRange(range.start(), caret));
        } else {
            result.textEdit(edit);
        }
        if (item.data() != null) {
            result.data(data(uri, item.data(), item.lazyEdits()));
        }
        return result;
    }

    /**
     * Reports whether a client that adjusts white space could change a text.
     *
     * <p>Without a mode, Visual Studio Code indents every further line like the line of the caret and rewrites leading
     * white space. A provider that already indented its text would get the indentation twice. The mode is left out for
     * every other text, so that a list of names does not grow.
     *
     * @param text text to insert
     * @return whether the text has several lines or starts with white space
     */
    private static boolean isAdjustable(@NotNull final String text) {
        return !text.isEmpty() && Character.isWhitespace(text.charAt(0))
                || text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0;
    }

    /**
     * Writes a text as a snippet whose only place is the caret.
     *
     * <p>The place is written with braces, because a digit behind {@code $0} would become part of its number.
     *
     * @param text text to insert literally
     * @param caret offset of the caret in the text
     * @return the snippet
     */
    @NotNull
    private static String snippet(@NotNull final String text, final int caret) {
        final StringBuilder result = new StringBuilder(text.length() + CARET_PLACE.length());
        for (int index = 0; index < text.length(); index++) {
            if (index == caret) {
                result.append(CARET_PLACE);
            }
            final char character = text.charAt(index);
            if (character == '\\' || character == '$' || character == '}') {
                result.append('\\');
            }
            result.append(character);
        }
        return result.toString();
    }

    /**
     * Converts the additional edits of an item and compares them with the range the item replaces.
     *
     * <p>A client may apply them in any order, so a collision would leave the result open. Edits that arrive on resolve
     * have not been compared with the item before.
     *
     * @param edits sorted edits that do not collide with each other
     * @param replaced range the item replaces, or {@code null} when it is not known
     * @param positions UTF-16 position converter of the document the edits belong to
     * @return the protocol edits in the same order
     * @throws IndexOutOfBoundsException if an edit lies outside the converter text
     * @throws IllegalArgumentException if an edit collides with {@code replaced}
     */
    @NotNull
    static List<LspTextEdit> additionalEdits(@NotNull final List<TextReplacement> edits,
            @Nullable final LspRange replaced,
            @NotNull final PositionConverter positions) {
        if (edits.isEmpty()) {
            return List.of();
        }
        final List<LspTextEdit> result = new ArrayList<>(edits.size());
        for (final TextReplacement edit : edits) {
            final LspRange range = positions.toRange(edit.range());
            if (replaced != null && collide(range, replaced)) {
                throw new IllegalArgumentException("an additional edit collides with the range the item replaces: "
                        + range + " and " + replaced);
            }
            result.add(new LspTextEdit(range, edit.newText()));
        }
        return result;
    }

    /**
     * Converts the edits that a provider supplied on resolve, which have to lie before the word.
     *
     * <p>A client may have changed the word since the list, or may insert the item before the answer is there. Places
     * before the word are the same in both texts. Editors move or drop the others: Visual Studio Code shifts an edit
     * behind the caret on the same line by the characters typed since the list, although the edit was computed with
     * them, and applies no edit at all when one lies behind the inserted word.
     *
     * @param edits sorted edits that do not collide with each other
     * @param replaced range the item replaces, or {@code null} when it is not known
     * @param positions UTF-16 position converter of the document the edits belong to
     * @return the protocol edits in the same order
     * @throws IndexOutOfBoundsException if an edit lies outside the converter text
     * @throws IllegalArgumentException if an edit collides with {@code replaced} or ends behind its start
     */
    @NotNull
    static List<LspTextEdit> resolvedEdits(@NotNull final List<TextReplacement> edits,
            @Nullable final LspRange replaced,
            @NotNull final PositionConverter positions) {
        final List<LspTextEdit> result = additionalEdits(edits, replaced, positions);
        if (replaced != null && !result.isEmpty()
                && POSITIONS.compare(result.getLast().range().end(), replaced.start()) > 0) {
            throw new IllegalArgumentException("an edit supplied on resolve does not lie before the range the item "
                    + "replaces: " + result.getLast().range() + " and " + replaced);
        }
        return result;
    }

    /**
     * Reports whether an additional edit and the edit of its item would touch the same place, by the rule of
     * {@link CompletionItem#withAdditionalEdits(List)}.
     *
     * <p>The insert range of an item is not compared. It is empty when the caret stands before the word, and an
     * insertion at that place still comes first, because the caret moves behind it.
     *
     * @param edit range of the additional edit
     * @param replaced range the item replaces
     * @return whether the ranges overlap, or touch while one of them is empty, except for an insertion directly before
     *         a replaced range that is not empty
     */
    private static boolean collide(@NotNull final LspRange edit, @NotNull final LspRange replaced) {
        final boolean insertion = edit.start().equals(edit.end());
        final boolean nothingReplaced = replaced.start().equals(replaced.end());
        if (insertion && !nothingReplaced && edit.start().equals(replaced.start())) {
            return false;
        }
        final int before = POSITIONS.compare(edit.start(), replaced.end());
        final int behind = POSITIONS.compare(replaced.start(), edit.end());
        return insertion || nothingReplaced
                ? before <= 0 && behind <= 0 : before < 0 && behind < 0;
    }

    /**
     * Returns the protocol number of an item kind when the client can show it.
     *
     * @param item source item
     * @return the number, or {@code null} for a later kind that the client did not declare
     */
    @Nullable
    private Integer kind(@NotNull final CompletionItem item) {
        final int number = item.kind().ordinal() + 1;
        return number <= LAST_INITIAL_KIND || number < this.kinds.length && this.kinds[number] ? number : null;
    }

    /**
     * Wraps the data of a provider with everything needed to find it again.
     *
     * @param uri document URI as the client spelled it
     * @param value data of the provider
     * @param lazyEdits whether the provider promised edits on resolve
     * @return the protocol data
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static JsonObject data(@NotNull final String uri, @NotNull final String value, final boolean lazyEdits) {
        final JsonObject.Builder result = JsonObject.builder()
                .put(DATA_MARK, DATA_VERSION).put(DATA_URI, uri).put(DATA_VALUE, value);
        if (lazyEdits) {
            result.put(DATA_EDITS, true);
        }
        return result.build();
    }

    /**
     * Unwraps data that {@link #data} has made.
     *
     * <p>A client may hand over items of other servers and other versions, so every other shape means that the item
     * does not belong to this server. Data longer than {@link CompletionItem#MAX_DATA_LENGTH} cannot come from here
     * either.
     *
     * @param item raw protocol item
     * @return the document and the provider's data, or {@code null} for an item that is complete or foreign
     * @throws NullPointerException if {@code item} is {@code null}
     */
    @Nullable
    public static OwnData ownData(@NotNull final JsonObject item) {
        Objects.requireNonNull(item, "item");
        if (item.find("data") instanceof JsonObject data
                && DATA_VERSION.equals(data.find(DATA_MARK))
                && data.find(DATA_URI) instanceof JsonString(final String uri)
                && data.find(DATA_VALUE) instanceof JsonString(final String value)
                && value.length() <= CompletionItem.MAX_DATA_LENGTH) {
            return new OwnData(uri, value, JsonBoolean.TRUE.equals(data.find(DATA_EDITS)));
        }
        return null;
    }

    /**
     * Renders an index with leading zeros, so that the order of the texts is the order of the numbers.
     *
     * @param index index of the item
     * @param width width of the text
     * @return the sort text
     */
    @NotNull
    private static String sortText(final int index, final int width) {
        final String digits = Integer.toString(index);
        return "0".repeat(width - digits.length()) + digits;
    }

    /**
     * Reads the declared item kinds.
     *
     * @param client capabilities of the client
     * @return whether each number is declared; numbers without a known kind are left out
     */
    private static boolean @NotNull [] kinds(@NotNull final ClientCapabilities client) {
        final boolean[] result = new boolean[LspCompletionItem.MAX_KIND + 1];
        if (client.find(KIND_VALUE_SET) instanceof JsonArray declared) {
            for (int kind = LAST_INITIAL_KIND + 1; kind < result.length; kind++) {
                result[kind] = declared.elements().contains(JsonNumber.of(kind));
            }
        }
        return result;
    }

    /**
     * Holds the unwrapped data of one item of this server.
     *
     * @param uri document URI as the client spelled it
     * @param value data of the provider
     * @param lazyEdits whether the provider promised edits on resolve
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public record OwnData(@NotNull String uri, @NotNull String value, boolean lazyEdits) {

        /**
         * Rejects missing parts.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public OwnData {
            Objects.requireNonNull(uri, "uri");
            Objects.requireNonNull(value, "value");
        }
    }
}
