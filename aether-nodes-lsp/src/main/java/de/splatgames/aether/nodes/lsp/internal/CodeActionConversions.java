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

import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.WorkspaceEdit;
import de.splatgames.aether.nodes.ide.assist.CodeAction;
import de.splatgames.aether.nodes.ide.assist.CodeActionKind;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.ClientCapabilities;
import de.splatgames.aether.nodes.lsp.LspRequestContext;
import de.splatgames.aether.nodes.lsp.ProtocolFeature;
import de.splatgames.aether.nodes.lsp.convert.PositionConverter;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import de.splatgames.aether.nodes.lsp.protocol.action.LspCodeAction;
import de.splatgames.aether.nodes.lsp.protocol.action.LspWorkspaceEdit;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * Converts protocol-independent code actions into LSP values and reads what a client sends about them.
 *
 * <p>The edit of an action is converted by {@link WorkspaceEditConversions}. An action whose edit cannot be expressed
 * exactly, or reaches a file that must not be edited, is left out.
 *
 * <p>The stateless operations are thread-safe, iterative, and return immutable values. They poll the cancellation of
 * the request for every action.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class CodeActionConversions {

    /**
     * Prevents construction of the stateless conversion namespace.
     */
    private CodeActionConversions() {
        throw new AssertionError("no instances");
    }

    /**
     * Reports whether a client keeps the data of an action and asks for its edit when the user picks it.
     *
     * @param client client capabilities
     * @return whether an edit may be left out of the list of actions
     * @throws NullPointerException if {@code client} is {@code null}
     */
    public static boolean resolvesEdits(@NotNull final ClientCapabilities client) {
        Objects.requireNonNull(client, "client");
        return client.supports(ProtocolFeature.CODE_ACTION_DATA)
                && client.supports(ProtocolFeature.CODE_ACTION_RESOLVE_EDIT);
    }

    /**
     * Reads the wanted action kinds of a client.
     *
     * <p>An empty list and the empty kind, which contains every other one, both mean no filter. Text that is no valid
     * kind matches nothing.
     *
     * @param only kinds as the client sent them
     * @return wanted kinds, empty for no filter, or {@code null} when the client wants only kinds that do not exist
     * @throws NullPointerException if {@code only} or an element is {@code null}
     */
    @Nullable
    @Unmodifiable
    public static Set<CodeActionKind> wantedKinds(@NotNull final Collection<String> only) {
        Objects.requireNonNull(only, "only");
        final Set<CodeActionKind> result = new TreeSet<>();
        for (final String kind : only) {
            if (kind.isEmpty()) {
                return Set.of();
            }
            try {
                result.add(CodeActionKind.of(kind));
            } catch (final IllegalArgumentException ignored) {
                // Text of a peer that names no kind; it selects nothing.
            }
        }
        return result.isEmpty() && !only.isEmpty() ? null : Set.copyOf(result);
    }

    /**
     * Converts the actions of one answer in their order.
     *
     * <p>An action without an edit is sent with data, so it is given only for a client that
     * {@linkplain #resolvesEdits resolves edits}. An action whose edit cannot be converted is left out.
     *
     * @param actions actions of the asked document
     * @param uri URI spelling of the client for the asked document
     * @param session mark of the running session for late edits
     * @param shown diagnostics the client shows, as raw objects
     * @param context captured request context
     * @param positions position converters of the files of the captured analysis
     * @param leftOut receives each action that is left out and the reason, which never repeats its title
     * @return converted actions
     * @throws NullPointerException if an argument or element is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    public static List<LspCodeAction> codeActions(@NotNull final List<CodeAction> actions,
            @NotNull final String uri,
            @NotNull final String session,
            @NotNull final List<JsonObject> shown,
            @NotNull final LspRequestContext context,
            @NotNull final Function<? super FileId, ? extends @Nullable PositionConverter> positions,
            @NotNull final BiConsumer<? super CodeAction, ? super String> leftOut) {
        Objects.requireNonNull(actions, "actions");
        Objects.requireNonNull(uri, "uri");
        Objects.requireNonNull(session, "session");
        Objects.requireNonNull(shown, "shown");
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(positions, "positions");
        Objects.requireNonNull(leftOut, "leftOut");
        final ClientCapabilities client = context.client();
        final boolean prefers = client.supports(ProtocolFeature.CODE_ACTION_PREFERRED);
        final ShownDiagnostics diagnostics = new ShownDiagnostics(shown);
        final List<LspCodeAction> result = new ArrayList<>(actions.size());
        for (final CodeAction action : actions) {
            context.cancellation().checkCancelled();
            final String data = action.data();
            LspWorkspaceEdit edit = null;
            if (data == null) {
                final WorkspaceEdit computed = Objects.requireNonNull(action.edit(), "edit");
                edit = WorkspaceEditConversions.workspaceEdit(computed, context, positions);
                if (edit == null) {
                    leftOut.accept(action, WorkspaceEditConversions.obstacle(
                            "the `" + action.kind().value() + "` action", computed, context));
                    continue;
                }
            }
            result.add(new LspCodeAction(
                    action.title(),
                    action.kind().value(),
                    diagnostics.matching(action.solved(), positions),
                    (prefers && action.isPreferred()) ? true : null,
                    edit,
                    data != null ? new LazyEdit(session, uri, context.analysis().revision(), data).encode() : null));
        }
        return List.copyOf(result);
    }

    /**
     * Holds what the server needs to compute the edit of a picked action.
     *
     * <p>The wire shape is {@link ProviderData} with {@code "session":"..."} and {@code "revision":7}. Session and
     * revision together tie the data to the texts for which the action was offered: another server process counts its
     * revisions from the same start.
     *
     * @param session mark of the session that offered the action
     * @param uri URI spelling of the client for the document that was asked for
     * @param revision revision of the analysis that offered the action
     * @param data data of the code action provider
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record LazyEdit(@NotNull String session, @NotNull String uri, long revision, @NotNull String data) {

        /**
         * Codec for the current shape of the object.
         */
        @NotNull
        private static final JsonCodec<LazyEdit> CODEC = Wire.codec("LazyEdit", LazyEdit::encode, LazyEdit::decode);

        /**
         * Rejects missing components.
         *
         * @throws NullPointerException if a reference component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        LazyEdit {
            Objects.requireNonNull(session, "session");
            Objects.requireNonNull(uri, "uri");
            Objects.requireNonNull(data, "data");
        }

        /**
         * Reads the data of an action that still lacks its edit.
         *
         * @param action raw code action of the client
         * @return the data, or {@code null} when the action has an edit or no data of this shape
         * @throws NullPointerException if {@code action} is {@code null}
         */
        @Nullable
        static LazyEdit of(@NotNull final JsonObject action) {
            Objects.requireNonNull(action, "action");
            try {
                return JsonFields.find(action, "edit", JsonCodecs.RAW) == null
                        ? JsonFields.find(action, "data", CODEC) : null;
            } catch (final JsonDecodeException ignored) {
                return null;
            }
        }

        /**
         * Adds the two members of an action to the common ones.
         *
         * @return JSON object
         */
        @NotNull
        private JsonValue encode() {
            return new ProviderData(this.uri, this.data).encode()
                    .put("session", this.session)
                    .put("revision", this.revision, JsonCodecs.LONG)
                    .build();
        }

        /**
         * Decodes the current shape.
         *
         * @param json candidate JSON value
         * @return decoded data
         * @throws JsonDecodeException if {@code json} has another shape or its data is longer than any action's
         */
        @NotNull
        private static LazyEdit decode(@NotNull final JsonValue json) {
            final JsonObject object = JsonFields.requireObject(json);
            final ProviderData own = ProviderData.decode(object, CodeAction.MAX_DATA_LENGTH);
            return new LazyEdit(
                    JsonFields.require(object, "session", JsonCodecs.STRING),
                    own.uri(),
                    JsonFields.require(object, "revision", JsonCodecs.LONG),
                    own.value());
        }
    }

    /**
     * Finds the diagnostics a client shows for diagnostics of the current analysis.
     *
     * <p>The two are the same problem when range and code agree and the message begins with the same headline. The
     * rest of a message depends on what the client can show, and data keys belong to one run of the checks. An object
     * without a readable range or message matches nothing.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class ShownDiagnostics {

        /**
         * Readable diagnostics of the client by range, each list in the client's order.
         */
        @NotNull
        private final Map<LspRange, List<Shown>> byRange = new HashMap<>();

        /**
         * Indexes the diagnostics of a client.
         *
         * @param shown raw diagnostics
         */
        private ShownDiagnostics(@NotNull final List<JsonObject> shown) {
            for (final JsonObject raw : shown) {
                try {
                    final LspRange range = JsonFields.require(raw, "range", LspRange.CODEC);
                    this.byRange.computeIfAbsent(range, ignored -> new ArrayList<>(1)).add(new Shown(
                            Wire.findIntegerOrString(raw, "code"), message(raw.require("message")), raw));
                } catch (final JsonDecodeException ignored) {
                    // The list only decorates the answer, so an unreadable element costs nothing but its match.
                }
            }
        }

        /**
         * Returns the client's objects for the given diagnostics.
         *
         * @param solved diagnostics of the current analysis
         * @param positions position converters of the files of the captured analysis
         * @return matching raw objects without repetition
         */
        @NotNull
        private List<JsonObject> matching(@NotNull final List<FileDiagnostic> solved,
                @NotNull final Function<? super FileId, ? extends @Nullable PositionConverter> positions) {
            if (this.byRange.isEmpty()) {
                return List.of();
            }
            final Set<JsonObject> result = new LinkedHashSet<>();
            for (final FileDiagnostic diagnostic : solved) {
                final PositionConverter converter = positions.apply(diagnostic.file());
                if (converter == null) {
                    continue;
                }
                final DiagnosticCode code = diagnostic.diagnostic().code();
                final String id = code == null ? null : code.id();
                final String headline = DiagnosticParts.headline(diagnostic.diagnostic());
                for (final Shown candidate : this.byRange.getOrDefault(
                        DiagnosticParts.clampedRange(diagnostic.range(), converter), List.of())) {
                    if (Objects.equals(candidate.code(), id) && candidate.message().startsWith(headline)) {
                        result.add(candidate.raw());
                    }
                }
            }
            return List.copyOf(result);
        }

        /**
         * Reads a message that is plain text or, since 3.18, markup content.
         *
         * @param message raw message
         * @return text of the message
         */
        @NotNull
        private static String message(@NotNull final JsonValue message) {
            return message instanceof JsonString text ? text.value()
                    : JsonFields.require(JsonFields.requireObject(message), "value", JsonCodecs.STRING);
        }
    }

    /**
     * Holds one readable diagnostic of a client.
     *
     * @param code normalized code, or {@code null} when absent
     * @param message complete message text
     * @param raw object as the client sent it
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Shown(@Nullable String code, @NotNull String message, @NotNull JsonObject raw) {
    }
}
