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

package de.splatgames.aether.nodes.ide.structure;

import de.splatgames.aether.nodes.ide.FeatureContext;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Computes document links for one immutable file snapshot.
 *
 * <p>The host validates ranges and stably sorts links by start and end offsets. A provider runs on the request thread,
 * must poll the context cancellation token and must not retain the context after return. Implementations must be
 * thread-safe. A language server makes a call up to four times for one request when changes interrupt it.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=documentLinks :
 * final DocumentLinkProvider provider = context -> List.of(new DocumentLink(
 *         de.splatgames.aether.nodes.source.text.TextRange.of(0, 1),
 *         VfsPath.of("mem:///defs/a.blocks"), null, "Open declaration"));
 * final LanguageFeatures features = LanguageFeatures.builder("blocks")
 *         .syntax(SYNTAX)
 *         .links(provider)
 *         .build();
 * try (AnalysisHost host = AnalysisHost.builder(features).build()) {
 *     final Analysis analysis = open(host, "mem:///links.blocks", "a");
 *     final FileId file = analysis.fileId(VfsPath.of("mem:///links.blocks"));
 *     final DocumentLink link = analysis.links(file, Cancellation.NONE).getFirst();
 *     return link.target().value();
 * }
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocumentLink
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface DocumentLinkProvider {

    /**
     * Computes links in the context file.
     *
     * @param context the active per-request feature context
     * @return a non-null link list in any order
     */
    @NotNull
    List<DocumentLink> links(@NotNull final FeatureContext context);
}
