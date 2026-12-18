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
package de.splatgames.aether.nodes.lsp;

import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.protocol.diagnostic.LspPublishDiagnosticsParams;
import de.splatgames.aether.nodes.source.text.SourceText;

import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * Registers small typed routes shared by language-server end-to-end tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TestRoutes {

    /**
     * Prevents construction of the fixture namespace.
     */
    private TestRoutes() {
    }

    /**
     * Registers text, settings, roots, barrier and failure routes.
     *
     * @param builder server builder to configure
     * @return the same builder
     */
    @NotNull
    static LanguageServer.Builder addTo(@NotNull final LanguageServer.Builder builder) {
        builder.request("test/text", JsonCodecs.RAW, JsonCodecs.RAW, (params, context) -> {
            final String uri = JsonFields.require(JsonFields.requireObject(params), "uri", JsonCodecs.STRING);
            final FileId file = context.fileOf(uri);
            if (file == null) {
                return JsonNull.INSTANCE;
            }
            final SourceText text = context.analysis().text(file, context.cancellation());
            return text == null ? JsonNull.INSTANCE : new JsonString(text.asString());
        });
        builder.request("test/uri", JsonCodecs.RAW, JsonCodecs.RAW, (params, context) -> {
            final String uri = JsonFields.require(JsonFields.requireObject(params), "uri", JsonCodecs.STRING);
            final FileId file = context.fileOf(uri);
            return file == null ? JsonNull.INSTANCE : new JsonString(context.uriOf(file));
        });
        builder.request("test/settings", JsonCodecs.RAW, JsonCodecs.RAW, (params, context) -> {
            final JsonObject.Builder result = JsonObject.builder();
            for (final java.util.Map.Entry<String, String> entry : context.analysis().settings().values().entrySet()) {
                result.put(entry.getKey(), entry.getValue());
            }
            return result.build();
        });
        builder.request("test/roots", JsonCodecs.RAW, JsonCodecs.RAW,
                (params, context) -> de.splatgames.aether.nodes.json.JsonArray.of(
                        context.workspaceRoots().stream().map(JsonString::new).toList()));
        builder.request("test/barrier", JsonCodecs.RAW, JsonCodecs.RAW,
                (params, context) -> JsonNull.INSTANCE);
        builder.request("tiny/boom", JsonCodecs.RAW, JsonCodecs.RAW, (params, context) -> {
            throw new IllegalStateException("boom");
        });
        builder.request("test/log", JsonCodecs.RAW, JsonCodecs.RAW, (params, context) -> {
            context.clientChannel().logMessage(MessageType.INFO, "log");
            context.clientChannel().showMessage(MessageType.WARNING, "show");
            context.clientChannel().logTrace("trace", "verbose trace");
            context.clientChannel().notify("test/note", JsonObject.builder().put("value", 1).build());
            context.clientChannel().notify("textDocument/publishDiagnostics", LspPublishDiagnosticsParams.CODEC.encode(
                    new LspPublishDiagnosticsParams("file:///one.tiny", 1, List.of())));
            context.clientChannel().notify("textDocument/publishDiagnostics", LspPublishDiagnosticsParams.CODEC.encode(
                    new LspPublishDiagnosticsParams("file:///two.tiny", 2, List.of())));
            return JsonNull.INSTANCE;
        });
        return builder;
    }
}
