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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.ParsedFile;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.source.SourceUnit;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Implements the no-backdate parse query over tracked effective file text.
 *
 * <p>Load diagnostics are anchored only after the file root exists. User syntax code runs inside the host callback
 * marker, and its result is checked for exact text and source-unit attachment before publication.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ParseQuery {

    /**
     * Prevents construction of the static query function holder.
     */
    private ParseQuery() {
        throw new AssertionError("no instances");
    }

    /**
     * Parses one registered file.
     *
     * @param context the running incremental query context
     * @param file the registered host-local file
     * @return the validated parsed file
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code file} is unknown to the host
     * @throws IllegalStateException if the query has no host, the file has no served text or the provider result is
     *                               invalid
     */
    @NotNull
    public static ParsedFile compute(@NotNull final QueryContext context, @NotNull final FileId file) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(file, "file");
        final HostEnvironment environment = HostInputs.environment(context);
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
        for (final Diagnostic diagnostic : current.loadDiagnostics()) {
            context.diagnostics().emit(diagnostic.withLabel(Label.primary(unit.span(0, 0))));
        }
        context.checkCancelled();
        final ParsedFile parsed = environment.callUserCode(() -> environment.features().syntaxProvider().parse(
                current.text(), environment.sources(), unit, context.diagnostics(), context.cancellation()));
        if (parsed == null) {
            throw new IllegalStateException("the syntax provider returned null");
        }
        if (!parsed.text().equals(current.text())) {
            throw new IllegalStateException("the syntax provider returned a parsed file for different text");
        }
        if (!unit.id().equals(parsed.tree().unit())) {
            throw new IllegalStateException(
                    "the syntax provider returned a tree that is not attached to the file's unit");
        }
        return parsed;
    }
}
