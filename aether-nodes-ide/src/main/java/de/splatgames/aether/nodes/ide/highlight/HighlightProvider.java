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

package de.splatgames.aether.nodes.ide.highlight;

import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Emits semantic highlighting for one immutable file snapshot.
 *
 * <p>A {@code null} range requests the whole file. A non-null range is a filtering hint: providers may emit overlapping
 * tokens inside or outside it, and the host normalizes and filters all emissions. The provider runs on the request
 * thread with an open snapshot and must poll {@link FeatureContext#cancellation()}; a workspace write waits for the
 * call to finish. Neither the context nor the sink may be retained after return. Implementations must be thread-safe. A
 * language server makes a call up to four times for one request when changes interrupt it.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=semanticHighlighting :
 * final HighlightProvider provider = (context, range, sink) ->
 *         sink.token(0, 1, HighlightKind.FUNCTION, 0);
 * final LanguageFeatures features = LanguageFeatures.builder("blocks")
 *         .syntax(SYNTAX)
 *         .semanticHighlighting(provider)
 *         .build();
 * try (AnalysisHost host = AnalysisHost.builder(features).build()) {
 *     final Analysis analysis = open(host, "mem:///semantic.blocks", "a");
 *     final FileId file = analysis.fileId(VfsPath.of("mem:///semantic.blocks"));
 *     final var token = analysis.highlights(file, null, Cancellation.NONE).getFirst();
 *     return token.kind().name() + "@" + token.start() + ".." + token.end();
 * }
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see HighlightSink
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface HighlightProvider {

    /**
     * Emits semantic tokens for one request.
     *
     * @param context the active per-request feature context
     * @param range the requested half-open range, or {@code null} for the whole file
     * @param sink the thread-confined emission sink
     */
    void highlight(@NotNull final FeatureContext context, @Nullable final TextRange range,
                   @NotNull final HighlightSink sink);
}
