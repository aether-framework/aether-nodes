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
package de.splatgames.aether.nodes.ide.signature;

import de.splatgames.aether.nodes.ide.FeatureContext;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

/**
 * Describes the call around a caret while its arguments are being written.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=signatureHelpAtCaret :
 * final Signature max = Signature.builder()
 *         .text("max(").parameter("a: int").text(", ").parameter("b: int").text(")")
 *         .build();
 * final SignatureHelpProvider provider = (context, offset, trigger) -> {
 *     final String before = context.text().asString().substring(0, offset);
 *     final int call = before.lastIndexOf("max(");
 *     if (call < 0 || before.indexOf(')', call) >= 0) {
 *         return null;
 *     }
 *     final long commas = before.substring(call).chars()
 *             .filter(character -> character == ',').count();
 *     final SignatureHelp help = SignatureHelp.of(List.of(max), 0);
 *     return commas < max.parameters().size() ? help.withActiveParameter((int) commas) : help;
 * };
 * final LanguageFeatures features = LanguageFeatures.builder("words")
 *         .syntax(SYNTAX)
 *         .signatureHelp(provider, Set.of('(', ','))
 *         .build();
 * try (AnalysisHost host = AnalysisHost.builder(features).build()) {
 *     final Analysis analysis = open(host, "mem:///signature.words", "max(1, ");
 *     final FileId file = analysis.fileId(VfsPath.of("mem:///signature.words"));
 *     final SignatureHelp help = analysis.signatureHelp(
 *             new FilePosition(file, 7), SignatureHelpTrigger.character(','), Cancellation.NONE);
 *     return help.signatures().getFirst().label() + " " + help.activeParameter();
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <p>The example reads the text for brevity. A language with nested calls and string literals finds the call in its
 * syntax tree.
 *
 * <h2>Thread safety and lifetime</h2>
 * Implementations must be thread-safe because several requests may invoke one provider concurrently. A language server
 * makes a call up to four times for one request when changes interrupt it. A call runs on the request thread
 * under an open snapshot and must not block. Implementations poll {@link FeatureContext#cancellation()} during work
 * proportional to input, and they retain neither the context nor mutable inputs reachable from the result.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see SignatureHelp
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface SignatureHelpProvider {

    /**
     * Returns the signatures of the innermost call around one caret offset.
     *
     * @param context the active request context
     * @param offset the current-text UTF-16 offset in {@code 0..context.text().length()}; an offset from the language
     *               server is never inside a line break or a surrogate pair
     * @param trigger what made the client ask and what it shows
     * @return the signatures, or {@code null} outside a call; the client then closes its popup
     * @throws NullPointerException if a reference argument is {@code null}
     */
    @Nullable
    SignatureHelp signatureHelp(@NotNull final FeatureContext context,
                                @Range(from = 0, to = Integer.MAX_VALUE) final int offset,
                                @NotNull final SignatureHelpTrigger trigger);
}
