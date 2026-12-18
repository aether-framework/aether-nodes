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

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.IdeCodes;
import de.splatgames.aether.nodes.ide.IdeQueries;
import de.splatgames.aether.nodes.ide.ParsedFile;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.diagnostics.DiagnosticsProvider;
import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.pipeline.query.QueryException;
import de.splatgames.aether.nodes.source.SourceUnit;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Implements the diagnostics firewall query for one file.
 *
 * <p>Parse and optional token dependencies contribute their accumulated diagnostics. A language diagnostics provider
 * emits into this query's own collector. Ordinary provider runtime failures become {@code AN0950}. A cancellation
 * signal propagates only when the running query is cancelled; a provider that throws one independently failed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class CheckFileQuery {

    /**
     * Prevents construction of the static query function holder.
     */
    private CheckFileQuery() {
        throw new AssertionError("no instances");
    }

    /**
     * Checks one registered file and returns this execution's error count.
     *
     * @param context the running query context
     * @param file the registered host-local file
     * @return the number of ERROR and BUG diagnostics emitted directly by this execution
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code file} is unknown
     * @throws QueryException if a query dependency fails
     * @throws CancelledException if cancellation is observed
     */
    @NotNull
    public static Integer compute(@NotNull final QueryContext context, @NotNull final FileId file) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(file, "file");
        final HostEnvironment environment = HostInputs.environment(context);
        final VfsPath path = environment.registry().path(file);
        if (path == null) {
            throw new IllegalArgumentException("unknown file " + file);
        }
        final FileTexts.CurrentText current = FileTexts.read(context, environment, file);
        if (current == null) {
            return 0;
        }
        final int length = current.text().length();
        final int limit = environment.limits().maxDocumentLength();
        if (length > limit) {
            context.diagnostics().report(
                    IdeCodes.DOCUMENT_TOO_LARGE,
                    null,
                    Arg.path("path", path.value()),
                    Arg.number("length", length),
                    Arg.number("limit", limit));
            return context.diagnostics().errorCount();
        }

        if (environment.features().relexer() != null && environment.limits().relexVerification() > 0) {
            context.get(IdeQueries.TOKENS, file);
        }
        final ParsedFile parsed = context.get(IdeQueries.PARSE, file);
        final DiagnosticsProvider provider = environment.features().diagnosticsProvider();
        if (provider != null) {
            final SourceUnit unit = environment.sources().addRoot(current.text(), path.resource());
            final FeatureContextImpl featureContext = new FeatureContextImpl(
                    new FeatureReads.OfQuery(context), environment, file, path, current.text(), parsed, unit);
            try {
                environment.runUserCode(() -> provider.diagnostics(featureContext, context.diagnostics()));
            } catch (final QueryException exception) {
                throw exception;
            } catch (final CancelledException exception) {
                if (context.cancellation().isCancelled()) {
                    throw exception;
                }
                context.diagnostics().report(
                        IdeCodes.PROVIDER_FAILED,
                        unit.span(0, 0),
                        Arg.text("feature", "diagnostics"),
                        Arg.path("path", path.value()),
                        Arg.text("exception", FailureText.of(exception)));
            } catch (final RuntimeException exception) {
                context.diagnostics().report(
                        IdeCodes.PROVIDER_FAILED,
                        unit.span(0, 0),
                        Arg.text("feature", "diagnostics"),
                        Arg.path("path", path.value()),
                        Arg.text("exception", FailureText.of(exception)));
            } finally {
                featureContext.close();
            }
        }
        return context.diagnostics().errorCount();
    }
}
