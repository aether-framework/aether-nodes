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

import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Names the built-in requests that joined after 0.1.0, in groups that are replaced as a whole.
 *
 * <p>A server written for 0.1.0 could register each of these methods itself, so they are not part of
 * {@link ServerSession#RESERVED_METHODS}: such a server has to start and to answer as before. A method belongs to the
 * language server only when the language registered the matching feature. An own route for it is then a contradiction
 * that the server builder rejects at once.
 *
 * <p>One own route switches off the whole group. The requests of a group build on each other, and a list from one
 * implementation followed by the details from another would describe different things.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
@SuppressWarnings("ImmutableEnumChecker")
public enum AddedMethods {
    /**
     * Completion proposals and the details of a selected proposal.
     */
    COMPLETION("completionProvider", LanguageFeatures.Feature.COMPLETION,
            "textDocument/completion", "completionItem/resolve"),
    /**
     * Signatures of the call around the caret.
     */
    SIGNATURE_HELP("signatureHelpProvider", LanguageFeatures.Feature.SIGNATURE_HELP, "textDocument/signatureHelp"),
    /**
     * Quick fixes and other code actions with the edit of a picked action.
     *
     * <p>The fixes of diagnostics need no registration, so the group answers for every language. It is claimed only
     * once the language says something about its actions: a server that only has its own route says nothing and
     * keeps it.
     */
    CODE_ACTIONS("codeActionProvider", LanguageFeatures.Feature.CODE_ACTIONS,
            "textDocument/codeAction", "codeAction/resolve") {
        /**
         * Reports whether the language registered a code action provider or a quick-fix policy.
         *
         * @param features language features of the server
         * @return whether an own route for a method of the group is a contradiction
         * @throws NullPointerException if {@code features} is {@code null}
         */
        @Override
        public boolean claimed(@NotNull final LanguageFeatures features) {
            Objects.requireNonNull(features, "features");
            return features.codeActionProvider() != null || features.quickFixPolicy() != null;
        }
    },
    /**
     * The check before a rename and the rename itself.
     */
    RENAME("renameProvider", LanguageFeatures.Feature.RENAME, "textDocument/prepareRename", "textDocument/rename"),
    /**
     * Small texts between the characters of the source and the details of one of them.
     */
    INLAY_HINTS("inlayHintProvider", LanguageFeatures.Feature.INLAY_HINTS,
            "textDocument/inlayHint", "inlayHint/resolve");

    /**
     * Member of the server capabilities that announces the group.
     */
    @NotNull
    private final String capability;

    /**
     * Language feature whose registration claims the group for the language server.
     */
    @NotNull
    private final LanguageFeatures.Feature feature;

    /**
     * Exact request methods of the group.
     */
    @NotNull
    private final List<String> methods;

    /**
     * Creates one group.
     *
     * @param capability server capability member
     * @param feature claiming language feature
     * @param methods exact request methods
     */
    AddedMethods(@NotNull final String capability,
                 @NotNull final LanguageFeatures.Feature feature,
                 @NotNull final String... methods) {
        this.capability = capability;
        this.feature = feature;
        this.methods = List.of(methods);
    }

    /**
     * Finds the group of a method.
     *
     * @param method exact protocol method
     * @return the group, or {@code null} for a method outside every group
     * @throws NullPointerException if {@code method} is {@code null}
     */
    @Nullable
    public static AddedMethods of(@NotNull final String method) {
        Objects.requireNonNull(method, "method");
        for (final AddedMethods group : values()) {
            if (group.methods.contains(method)) {
                return group;
            }
        }
        return null;
    }

    /**
     * Reports whether the language registered the feature of this group, so that its methods are no longer free.
     *
     * @param features language features of the server
     * @return whether an own route for a method of the group is a contradiction
     * @throws NullPointerException if {@code features} is {@code null}
     */
    public boolean claimed(@NotNull final LanguageFeatures features) {
        return Objects.requireNonNull(features, "features").supports(this.feature);
    }

    /**
     * Reports whether the language server answers the requests of this group itself.
     *
     * @param features language features of the server
     * @param customMethods request methods with an own route
     * @return whether the built-in routes of the group are registered
     * @throws NullPointerException if an argument is {@code null}
     */
    public boolean active(@NotNull final LanguageFeatures features, @NotNull final Set<String> customMethods) {
        return Objects.requireNonNull(features, "features").supports(this.feature)
                && !this.replaced(Objects.requireNonNull(customMethods, "customMethods"));
    }

    /**
     * Removes the capability of every group that an own route replaces.
     *
     * <p>The capability function of a 0.1.0 server adds the member for its own route itself, and adding a name twice
     * fails. Members of other names keep their value and order.
     *
     * @param capabilities capabilities of the built-in features
     * @param customMethods request methods with an own route
     * @return the capabilities without the replaced members, or {@code capabilities} itself when there are none
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static JsonObject withoutReplaced(@NotNull final JsonObject capabilities,
                                             @NotNull final Set<String> customMethods) {
        Objects.requireNonNull(capabilities, "capabilities");
        Objects.requireNonNull(customMethods, "customMethods");
        JsonObject result = capabilities;
        for (final AddedMethods group : values()) {
            if (group.replaced(customMethods) && result.has(group.capability)) {
                result = without(result, group.capability);
            }
        }
        return result;
    }

    /**
     * Reports whether one method of this group has an own route.
     *
     * @param customMethods request methods with an own route
     * @return whether the group is replaced
     */
    private boolean replaced(@NotNull final Set<String> customMethods) {
        return this.methods.stream().anyMatch(customMethods::contains);
    }

    /**
     * Copies an object without one member.
     *
     * @param object source object
     * @param name name of the member to leave out
     * @return the remaining members in their order
     */
    @NotNull
    private static JsonObject without(@NotNull final JsonObject object, @NotNull final String name) {
        final JsonObject.Builder result = JsonObject.builder();
        for (final Map.Entry<String, JsonValue> member : object.members().entrySet()) {
            if (!member.getKey().equals(name)) {
                result.put(member.getKey(), member.getValue());
            }
        }
        return result.build();
    }
}
