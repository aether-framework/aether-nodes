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
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.lsp.LspTestLanguage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Tests the groups of built-in requests that an own route can replace.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class AddedMethodsTest {

    @Test
    @DisplayName("finds the group of every added method and nothing for other methods")
    void findsGroups() {
        assertThat(AddedMethods.of("textDocument/completion")).isSameAs(AddedMethods.COMPLETION);
        assertThat(AddedMethods.of("completionItem/resolve")).isSameAs(AddedMethods.COMPLETION);
        assertThat(AddedMethods.of("textDocument/signatureHelp")).isSameAs(AddedMethods.SIGNATURE_HELP);
        assertThat(AddedMethods.of("textDocument/codeAction")).isSameAs(AddedMethods.CODE_ACTIONS);
        assertThat(AddedMethods.of("codeAction/resolve")).isSameAs(AddedMethods.CODE_ACTIONS);
        assertThat(AddedMethods.of("textDocument/prepareRename")).isSameAs(AddedMethods.RENAME);
        assertThat(AddedMethods.of("textDocument/rename")).isSameAs(AddedMethods.RENAME);
        assertThat(AddedMethods.of("textDocument/inlayHint")).isSameAs(AddedMethods.INLAY_HINTS);
        assertThat(AddedMethods.of("inlayHint/resolve")).isSameAs(AddedMethods.INLAY_HINTS);
        assertThat(AddedMethods.of("textDocument/hover")).isNull();
        assertThat(AddedMethods.of("")).isNull();
    }

    @Test
    @DisplayName("no reserved method of 0.1.0 is an added one")
    void keepsReservedMethodsApart() {
        assertThat(ServerSession.RESERVED_METHODS).hasSize(24)
                .allSatisfy(method -> assertThat(AddedMethods.of(method)).as(method).isNull());
    }

    @Test
    @DisplayName("a language without the feature neither claims nor answers the group")
    void leavesMethodsFreeWithoutFeature() {
        final LanguageFeatures features = LspTestLanguage.allFeatures();

        assertThat(AddedMethods.COMPLETION.claimed(features)).isFalse();
        assertThat(AddedMethods.COMPLETION.active(features, Set.of())).isFalse();
        assertThat(AddedMethods.COMPLETION.active(features, Set.of("textDocument/completion"))).isFalse();
        assertThat(AddedMethods.SIGNATURE_HELP.claimed(features)).isFalse();
        assertThat(AddedMethods.SIGNATURE_HELP.active(features, Set.of())).isFalse();
        assertThat(AddedMethods.RENAME.claimed(features)).isFalse();
        assertThat(AddedMethods.RENAME.active(features, Set.of())).isFalse();
        assertThat(AddedMethods.INLAY_HINTS.claimed(features)).isFalse();
        assertThat(AddedMethods.INLAY_HINTS.active(features, Set.of())).isFalse();
    }

    @Test
    @DisplayName("a language with the feature claims the group and answers it")
    void claimsMethodsWithFeature() {
        final LanguageFeatures features = LspTestLanguage.completionFeatures();

        assertThat(AddedMethods.COMPLETION.claimed(features)).isTrue();
        assertThat(AddedMethods.COMPLETION.active(features, Set.of())).isTrue();
        assertThat(AddedMethods.COMPLETION.active(features, Set.of("test/other"))).isTrue();
        assertThat(AddedMethods.COMPLETION.active(features, Set.of("completionItem/resolve"))).isFalse();
        assertThat(AddedMethods.SIGNATURE_HELP.claimed(features)).isFalse();

        final LanguageFeatures signatures = LanguageFeatures.builder("tiny").syntax(LspTestLanguage.features()
                .syntaxProvider()).signatureHelp((context, offset, trigger) -> null, Set.of('(')).build();
        assertThat(AddedMethods.SIGNATURE_HELP.active(signatures, Set.of())).isTrue();
        assertThat(AddedMethods.COMPLETION.active(signatures, Set.of())).isFalse();
    }

    @Test
    @DisplayName("code actions answer without registration, but only a registration claims their methods")
    void answersCodeActionsUnclaimed() {
        final LanguageFeatures plain = LspTestLanguage.features();
        final LanguageFeatures registered = LspTestLanguage.codeActionFeatures();
        final LanguageFeatures policyOnly = LanguageFeatures.builder("tiny").syntax(plain.syntaxProvider())
                .quickFixes((context, diagnostic, suggestion) -> null).build();

        assertThat(AddedMethods.CODE_ACTIONS.claimed(plain)).isFalse();
        assertThat(AddedMethods.CODE_ACTIONS.active(plain, Set.of())).isTrue();
        assertThat(AddedMethods.CODE_ACTIONS.active(plain, Set.of("textDocument/codeAction"))).isFalse();
        assertThat(AddedMethods.CODE_ACTIONS.active(plain, Set.of("codeAction/resolve"))).isFalse();
        assertThat(AddedMethods.CODE_ACTIONS.claimed(registered)).isTrue();
        assertThat(AddedMethods.CODE_ACTIONS.active(registered, Set.of())).isTrue();
        assertThat(AddedMethods.CODE_ACTIONS.claimed(policyOnly)).isTrue();
        assertThatNullPointerException().isThrownBy(() -> AddedMethods.CODE_ACTIONS.claimed(null))
                .withMessage("features");
    }

    @Test
    @DisplayName("a rename provider claims both methods, and an own route for either replaces both")
    void claimsRename() {
        final LanguageFeatures features = LspTestLanguage.renameFeatures();

        assertThat(AddedMethods.RENAME.claimed(features)).isTrue();
        assertThat(AddedMethods.RENAME.active(features, Set.of())).isTrue();
        assertThat(AddedMethods.RENAME.active(features, Set.of("textDocument/completion"))).isTrue();
        assertThat(AddedMethods.RENAME.active(features, Set.of("textDocument/prepareRename"))).isFalse();
        assertThat(AddedMethods.RENAME.active(features, Set.of("textDocument/rename"))).isFalse();
    }

    @Test
    @DisplayName("an inlay hint provider claims both methods, and an own route for either replaces both")
    void claimsInlayHints() {
        final LanguageFeatures features = LspTestLanguage.hintFeatures();

        assertThat(AddedMethods.INLAY_HINTS.claimed(features)).isTrue();
        assertThat(AddedMethods.INLAY_HINTS.active(features, Set.of())).isTrue();
        assertThat(AddedMethods.INLAY_HINTS.active(features, Set.of("textDocument/rename"))).isTrue();
        assertThat(AddedMethods.INLAY_HINTS.active(features, Set.of("textDocument/inlayHint"))).isFalse();
        assertThat(AddedMethods.INLAY_HINTS.active(features, Set.of("inlayHint/resolve"))).isFalse();
    }

    @Test
    @DisplayName("one own route removes the capability of its whole group and no other member")
    void removesReplacedCapabilities() {
        final JsonObject capabilities = JsonObject.builder()
                .put("first", 1)
                .put("completionProvider", JsonObject.empty())
                .put("signatureHelpProvider", true)
                .put("renameProvider", true)
                .put("inlayHintProvider", true)
                .put("last", 2)
                .build();

        assertThat(Json.write(AddedMethods.withoutReplaced(capabilities, Set.of("completionItem/resolve"))))
                .isEqualTo("{\"first\":1,\"signatureHelpProvider\":true,\"renameProvider\":true,"
                        + "\"inlayHintProvider\":true,\"last\":2}");
        assertThat(Json.write(AddedMethods.withoutReplaced(capabilities,
                Set.of("textDocument/completion", "textDocument/signatureHelp", "textDocument/prepareRename",
                        "inlayHint/resolve"))))
                .isEqualTo("{\"first\":1,\"last\":2}");
        assertThat(AddedMethods.withoutReplaced(capabilities, Set.of("test/other"))).isSameAs(capabilities);
        assertThat(AddedMethods.withoutReplaced(capabilities, Set.of())).isSameAs(capabilities);
    }

    @Test
    @DisplayName("null arguments are rejected by name")
    void rejectsNull() {
        final LanguageFeatures features = LspTestLanguage.features();

        assertThatNullPointerException().isThrownBy(() -> AddedMethods.of(null)).withMessage("method");
        assertThatNullPointerException().isThrownBy(() -> AddedMethods.COMPLETION.claimed(null))
                .withMessage("features");
        assertThatNullPointerException().isThrownBy(() -> AddedMethods.COMPLETION.active(null, Set.of()))
                .withMessage("features");
        assertThatNullPointerException().isThrownBy(() -> AddedMethods.withoutReplaced(null, Set.of()))
                .withMessage("capabilities");
        assertThatNullPointerException().isThrownBy(
                () -> AddedMethods.withoutReplaced(JsonObject.empty(), null)).withMessage("customMethods");
        assertThat(AddedMethods.COMPLETION.active(features, new HashSet<>(List.of("a")))).isFalse();
    }
}
