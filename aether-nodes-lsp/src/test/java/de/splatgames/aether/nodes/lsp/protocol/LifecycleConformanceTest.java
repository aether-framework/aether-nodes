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
package de.splatgames.aether.nodes.lsp.protocol;

import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonBoolean;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspClientInfo;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspInitializeParams;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspInitializeResult;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspLogTraceParams;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspMessageParams;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspRegistration;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspRegistrationParams;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspServerInfo;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspSetTraceParams;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspTraceValue;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspDidChangeConfigurationParams;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspDidChangeWatchedFilesParams;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspDidChangeWorkspaceFoldersParams;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspFileEvent;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspFileSystemWatcher;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspWorkspaceFolder;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspWorkspaceFoldersChangeEvent;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks lifecycle and workspace protocol codecs against both official meta models.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LifecycleConformanceTest {

    @TestFactory
    @NotNull
    List<DynamicTest> lifecycleCasesConform() {
        return cases().stream()
                .map(testCase -> DynamicTest.dynamicTest(
                        testCase.type().getSimpleName() + ':' + testCase.structure317(),
                        () -> MetaModelAssertions.assertConforms(testCase)))
                .toList();
    }

    @Test
    @DisplayName("trace constants equal both meta-model enumeration value sets")
    void traceConstantsConform() {
        final List<String> expected = List.of("off", "messages", "verbose");

        assertThat(enumerationStrings(MetaModel.v317(), "TraceValues")).containsExactlyElementsOf(expected);
        assertThat(enumerationStrings(MetaModel.v318(), "TraceValue")).containsExactlyElementsOf(expected);
        assertThat(LspTraceValue.values()).extracting(LspTraceValue::wire).containsExactlyElementsOf(expected);
    }

    /**
     * Returns the explicit lifecycle and workspace coverage table.
     *
     * @return immutable conformance cases
     */
    @NotNull
    public static List<ConformanceCase<?>> cases() {
        final LspClientInfo client = new LspClientInfo("editor", "1");
        final LspServerInfo server = new LspServerInfo("server", "1");
        final LspWorkspaceFolder folder = new LspWorkspaceFolder("file:///workspace", "workspace");
        final JsonObject capabilities = JsonObject.builder().put("workspace", JsonObject.empty()).build();
        final LspInitializeParams full = new LspInitializeParams(
                12,
                client,
                "en",
                "file:///workspace",
                capabilities,
                JsonNull.INSTANCE,
                LspTraceValue.VERBOSE,
                List.of(folder));
        final LspInitializeParams minimal = new LspInitializeParams(
                null, null, null, null, JsonObject.empty(), null, null, null);
        final Map<String, String> initializeOmissions = Map.of(
                "workDoneToken", "progress tokens are outside the protocol basis",
                "rootPath", "deprecated in favor of rootUri and workspaceFolders");
        return List.of(
                new ConformanceCase<>(LspClientInfo.class,
                        "InitializeParams.clientInfo", "ClientInfo", LspClientInfo.CODEC,
                        client, new LspClientInfo("", null), Map.of(), Set.of()),
                new ConformanceCase<>(LspServerInfo.class,
                        "InitializeResult.serverInfo", "ServerInfo", LspServerInfo.CODEC,
                        server, new LspServerInfo("", null), Map.of(), Set.of()),
                new ConformanceCase<>(LspWorkspaceFolder.class,
                        "WorkspaceFolder", "WorkspaceFolder", LspWorkspaceFolder.CODEC,
                        folder, new LspWorkspaceFolder("", ""), Map.of(), Set.of()),
                new ConformanceCase<>(LspWorkspaceFoldersChangeEvent.class,
                        "WorkspaceFoldersChangeEvent", "WorkspaceFoldersChangeEvent",
                        LspWorkspaceFoldersChangeEvent.CODEC,
                        new LspWorkspaceFoldersChangeEvent(List.of(folder), List.of()),
                        new LspWorkspaceFoldersChangeEvent(List.of(), List.of()), Map.of(), Set.of()),
                new ConformanceCase<>(LspDidChangeWorkspaceFoldersParams.class,
                        "DidChangeWorkspaceFoldersParams", "DidChangeWorkspaceFoldersParams",
                        LspDidChangeWorkspaceFoldersParams.CODEC,
                        new LspDidChangeWorkspaceFoldersParams(
                                new LspWorkspaceFoldersChangeEvent(List.of(folder), List.of())),
                        new LspDidChangeWorkspaceFoldersParams(
                                new LspWorkspaceFoldersChangeEvent(List.of(), List.of())), Map.of(), Set.of()),
                new ConformanceCase<>(LspInitializeParams.class,
                        "InitializeParams", "InitializeParams", LspInitializeParams.CODEC,
                        full, minimal, initializeOmissions, Set.of()),
                new ConformanceCase<>(LspInitializeResult.class,
                        "InitializeResult", "InitializeResult", LspInitializeResult.CODEC,
                        new LspInitializeResult(JsonObject.builder().put("hoverProvider", true).build(), server),
                        new LspInitializeResult(JsonObject.empty(), null), Map.of(), Set.of()),
                new ConformanceCase<>(LspSetTraceParams.class,
                        "SetTraceParams", "SetTraceParams", LspSetTraceParams.CODEC,
                        new LspSetTraceParams(LspTraceValue.VERBOSE),
                        new LspSetTraceParams(LspTraceValue.OFF), Map.of(), Set.of()),
                new ConformanceCase<>(LspLogTraceParams.class,
                        "LogTraceParams", "LogTraceParams", LspLogTraceParams.CODEC,
                        new LspLogTraceParams("message", "detail"),
                        new LspLogTraceParams("", null), Map.of(), Set.of()),
                messageCase("LogMessageParams"),
                messageCase("ShowMessageParams"),
                new ConformanceCase<>(LspDidChangeConfigurationParams.class,
                        "DidChangeConfigurationParams", "DidChangeConfigurationParams",
                        LspDidChangeConfigurationParams.CODEC,
                        new LspDidChangeConfigurationParams(
                                JsonObject.builder().put("enabled", true).build()),
                        new LspDidChangeConfigurationParams(JsonNull.INSTANCE), Map.of(), Set.of()),
                new ConformanceCase<>(LspRegistration.class,
                        "Registration", "Registration", LspRegistration.CODEC,
                        new LspRegistration("id", "workspace/didChangeWatchedFiles",
                                JsonObject.builder().put("watchers", JsonArray.empty()).build()),
                        new LspRegistration("", "", null), Map.of(), Set.of()),
                new ConformanceCase<>(LspRegistrationParams.class,
                        "RegistrationParams", "RegistrationParams", LspRegistrationParams.CODEC,
                        new LspRegistrationParams(List.of(new LspRegistration("id", "m", JsonBoolean.TRUE))),
                        new LspRegistrationParams(List.of()), Map.of(), Set.of()),
                new ConformanceCase<>(LspFileSystemWatcher.class,
                        "FileSystemWatcher", "FileSystemWatcher", LspFileSystemWatcher.CODEC,
                        new LspFileSystemWatcher("**/*.lang", 7),
                        new LspFileSystemWatcher("", null), Map.of(), Set.of()),
                new ConformanceCase<>(LspFileEvent.class,
                        "FileEvent", "FileEvent", LspFileEvent.CODEC,
                        new LspFileEvent("file:///x", LspFileEvent.DELETED),
                        new LspFileEvent("", LspFileEvent.CREATED), Map.of(), Set.of()),
                new ConformanceCase<>(LspDidChangeWatchedFilesParams.class,
                        "DidChangeWatchedFilesParams", "DidChangeWatchedFilesParams",
                        LspDidChangeWatchedFilesParams.CODEC,
                        new LspDidChangeWatchedFilesParams(List.of(
                                new LspFileEvent("file:///x", LspFileEvent.CHANGED))),
                        new LspDidChangeWatchedFilesParams(List.of()), Map.of(), Set.of()));
    }

    /**
     * Builds one of the two structures sharing the message-parameter Java type.
     *
     * @param structure meta-model structure name
     * @return conformance case
     */
    @NotNull
    private static ConformanceCase<LspMessageParams> messageCase(@NotNull final String structure) {
        return new ConformanceCase<>(LspMessageParams.class, structure, structure, LspMessageParams.CODEC,
                new LspMessageParams(5, "message"), new LspMessageParams(1, ""), Map.of(), Set.of("type"));
    }

    /**
     * Extracts exact string values from one enumeration declaration.
     *
     * @param model selected model
     * @param name enumeration name
     * @return wire strings in declaration order
     */
    @NotNull
    private static List<String> enumerationStrings(@NotNull final MetaModel model,
            @NotNull final String name) {
        final JsonObject enumeration = Objects.requireNonNull(model.enumeration(name), name);
        final JsonArray values = (JsonArray) enumeration.require("values");
        final List<String> result = new ArrayList<>();
        for (final JsonValue value : values.elements()) {
            result.add(((JsonString) ((JsonObject) value).require("value")).value());
        }
        return result;
    }
}
