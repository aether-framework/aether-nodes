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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Handles one typed language-server request against state captured at dispatch.
 *
 * <p>The server runs handlers on virtual threads after acquiring a bounded work permit. Handlers may execute
 * concurrently and must poll {@link LspRequestContext#cancellation()} in loops proportional to input. A null result is
 * sent as JSON null. Protocol exceptions retain their error; revision cancellation becomes ContentModified; client or
 * shutdown cancellation becomes RequestCancelled; a deadline becomes RequestFailed and {@code AN0974}; every other
 * failure becomes InternalError and {@code AN0975}. A handler must not mutate the analysis host or wait for a later
 * notification from the same client.
 *
 * <p>The server calls a handler once for each request. It repeats only its built-in document requests when another
 * document changes, because the handler of a server's own request may have effects that must not happen twice. Such a
 * handler ends with ContentModified when it computes after any document changed, and its client decides whether to ask
 * again.
 *
 * <h2>Registration</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=typedRequest :
 * server.request("tiny/lineCount", LineCountParams.CODEC, JsonCodecs.INT, (params, context) -> {
 *     final FileId file = context.fileOf(params.uri());
 *     final PositionConverter positions = file == null ? null : context.positions(file);
 *     return positions == null ? 0 : positions.text().lines().lineCount();
 * });
 * }
 * <!-- @formatter:on -->
 *
 * @param <P> decoded parameter type
 * @param <R> result type encoded for the response
 * @author Erik Pförtner
 * @since 0.1.0
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface TypedRequestHandler<P, R> {

    /**
     * Handles one request against its immutable captured scope.
     *
     * @param params decoded non-null parameters
     * @param context request state and cancellation
     * @return response value, or {@code null} for JSON null
     * @throws Exception if request processing fails; the server maps it to a protocol error
     */
    @Nullable
    R handle(@NotNull final P params, @NotNull final LspRequestContext context) throws Exception;
}
