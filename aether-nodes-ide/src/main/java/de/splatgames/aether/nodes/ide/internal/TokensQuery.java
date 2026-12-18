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

package de.splatgames.aether.nodes.ide.internal;

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.IdeCodes;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.relex.IncrementalRelexer;
import de.splatgames.aether.nodes.ide.relex.RelexResult;
import de.splatgames.aether.nodes.ide.relex.RelexVerifier;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.source.SourceUnit;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Implements the no-backdate incremental token query.
 *
 * <p>The generation-local token cache is only a performance hint. A correct incremental result is observably equal to
 * full tokenization, so query semantics remain a deterministic function of tracked text inputs. Verification mode
 * checks selected incremental results and substitutes the full result when it detects a difference.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class TokensQuery {

    /**
     * Prevents construction of the static query function holder.
     */
    private TokensQuery() {
        throw new AssertionError("no instances");
    }

    /**
     * Tokenizes one registered served file.
     *
     * @param context the running query context
     * @param file the registered host-local file
     * @return the complete token buffer for current text
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if no relexer is registered or the file has no served text
     * @throws IllegalArgumentException if {@code file} is unknown
     */
    @NotNull
    @SuppressWarnings("ReferenceEquality")
    public static TokenBuffer compute(@NotNull final QueryContext context, @NotNull final FileId file) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(file, "file");
        final HostEnvironment environment = HostInputs.environment(context);
        final IncrementalRelexer relexer = environment.features().relexer();
        if (relexer == null) {
            throw new IllegalStateException("no restartable lexer is registered");
        }
        final VfsPath path = environment.registry().path(file);
        if (path == null) {
            throw new IllegalArgumentException("unknown file " + file);
        }
        final FileTexts.CurrentText current = FileTexts.read(context, environment, file);
        if (current == null) {
            throw new IllegalStateException(path + " has no text");
        }
        final int length = current.text().length();
        final int limit = environment.limits().maxDocumentLength();
        if (length > limit) {
            throw new IllegalStateException(path + " has " + length
                    + " characters, more than the limit of " + limit);
        }

        final SourceUnit unit = environment.sources().addRoot(current.text(), path.resource());
        final TokenState previous = environment.tokenCache().get(file);
        final OverlayEdit edit = environment.edits().get(file);
        TokenBuffer tokens;
        if (current.fromOverlay() && previous != null && edit != null
                && previous.text() == edit.from() && current.text() == edit.to()) {
            final RelexResult result = Objects.requireNonNull(environment.callUserCode(() -> relexer.relex(
                    previous.tokens(), unit, edit.delta(), context.cancellation())), "relex result");
            tokens = result.tokens();
            final int cadence = environment.limits().relexVerification();
            if (result.incremental() && cadence > 0
                    && environment.relexCount().incrementAndGet() % cadence == 0) {
                final TokenBuffer full = Objects.requireNonNull(environment.callUserCode(
                        () -> relexer.tokenize(unit, context.cancellation())), "full tokenization");
                final String difference = RelexVerifier.firstDifference(tokens, full);
                if (difference != null) {
                    context.diagnostics().report(
                            IdeCodes.RELEX_DIVERGED,
                            unit.span(0, 0),
                            Arg.path("path", path.value()),
                            Arg.text("difference", difference));
                    tokens = full;
                }
            }
        } else {
            tokens = Objects.requireNonNull(environment.callUserCode(
                    () -> relexer.tokenize(unit, context.cancellation())), "tokenization");
        }
        if (current.fromOverlay()) {
            environment.tokenCache().put(file, new TokenState(current.text(), tokens));
        }
        return tokens;
    }
}
