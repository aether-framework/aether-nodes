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

package de.splatgames.aether.nodes.ide;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Exposes one revision of analysis state during a language feature provider call.
 *
 * <p>Diagnostics providers run inside the memoized check-file query. Their settings, folder, resource and nested-query
 * reads are tracked dependencies and invalidate the cached diagnostics when they change. Request providers for
 * highlighting, folding, symbols, links, hover, definition, references and formatting run once per request through that
 * request's open snapshot; their feature results are not memoized, while calls to {@link #query(QueryDef, Object)}
 * still reuse values memoized by the query engine. An action passed to {@link Analysis#inFile(FileId, Cancellation,
 * java.util.function.Function)} receives the same context as a request provider. In all modes, the syntax, text and
 * unit describe one revision of one file, and {@link #unit()} is the exact root unit supplied to the syntax provider.
 * Resource loading observes overlays or disk text from that same revision.
 *
 * <h2>Locating spans</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=locateSpan :
 * final DefinitionProvider provider = (context, offset) -> {
 *     final SyntaxToken word = wordAt(context, offset);
 *     if (word == null) {
 *         return List.of();
 *     }
 *     final FileRange located = context.locate(
 *             context.unit().span(word.range().start(), word.range().end()));
 *     return located == null ? List.of()
 *             : List.of(NavigationTarget.of(located.file(), located.range()));
 * };
 * final LanguageFeatures features = LanguageFeatures.builder("words")
 *         .syntax(SYNTAX)
 *         .definition(provider)
 *         .build();
 * try (AnalysisHost host = AnalysisHost.builder(features).build()) {
 *     final Analysis analysis = open(host, "mem:///locate.words", "a bcd a");
 *     final FileId file = analysis.fileId(VfsPath.of("mem:///locate.words"));
 *     return analysis.definition(new FilePosition(file, 2), Cancellation.NONE).stream()
 *             .map(target -> target.focusRange().start() + ".." + target.focusRange().end())
 *             .toList();
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Lifetime and cancellation</h2>
 * A context is valid only while its provider call is running. Every method throws
 * {@link IllegalStateException} afterwards. Request providers must poll {@link #cancellation()} during proportional
 * work: it combines request and revision cancellation, and a waiting workspace write cannot finish until the provider
 * returns. The returned {@link Analysis} can be used inside the provider only for its non-computing accessors; those
 * accessors are an untracked snapshot convenience and their values must not affect memoized diagnostics. Use direct
 * context accessors, such as {@link #settings()}, for values that must invalidate diagnostics. Computing analysis
 * methods called on the provider's thread are rejected to prevent a nested snapshot from deadlocking with a writer.
 * Other threads are not checked, so a provider must not wait for another thread that calls the host.
 *
 * <p>A language server repeats a request that a change has interrupted, so one request can reach a provider up to four
 * times. A provider computes its answer from the context and changes nothing outside of the call.
 *
 * <h2>Thread safety</h2>
 * A context is confined to the provider call's thread and is not thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.ide.diagnostics.DiagnosticsProvider
 */
@ApiStatus.NonExtendable
public interface FeatureContext {

    /**
     * Returns a handle for the host's current state.
     *
     * <p>The handle's non-computing accessors return an untracked snapshot and must not affect emitted diagnostics.
     * Computing methods remain unavailable during the provider call. Use this only for host metadata that does not need
     * to invalidate the running provider result.
     *
     * @return an analysis whose non-computing accessors may be used during the provider call
     * @throws IllegalStateException if the provider call has ended
     */
    @NotNull
    Analysis analysis();

    /**
     * Returns the limits configured for the host.
     *
     * <p>A provider that does work of its own can respect the same bounds as the host, for example
     * {@link IdeLimits#maxDocumentLength()} for text it loads through {@link #resolver()}. The limits stay the same for
     * the whole life of a host. A diagnostics provider may therefore let them affect its diagnostics, although reading
     * them records no dependency.
     *
     * @return the exact limits supplied to {@link AnalysisHost.Builder#limits(IdeLimits)}, or the defaults
     * @throws IllegalStateException if the provider call has ended
     * @since 0.2.0
     */
    @NotNull
    default IdeLimits limits() {
        return this.analysis().limits();
    }

    /**
     * Returns the current host-local file identity.
     *
     * @return the file being checked
     * @throws IllegalStateException if the provider call has ended
     */
    @NotNull
    FileId file();

    /**
     * Returns the current canonical virtual-file path.
     *
     * @return the path registered for {@link #file()}
     * @throws IllegalStateException if the provider call has ended
     */
    @NotNull
    VfsPath path();

    /**
     * Returns the current immutable file text.
     *
     * @return the text covered by {@link #syntax()}
     * @throws IllegalStateException if the provider call has ended
     */
    @NotNull
    SourceText text();

    /**
     * Returns the memoized parse of the current text.
     *
     * @return the parsed file for the provider call's revision
     * @throws IllegalStateException if the provider call has ended
     */
    @NotNull
    ParsedFile syntax();

    /**
     * Reads text and tree of another file in the revision of this call.
     *
     * <p>Use it to follow a name into the files of the workspace. The host parses each file once and keeps the result
     * until its text changes, so a repeated call is cheap. An open document has the text of the editor, and a closed
     * one is loaded from disk when nobody has read it yet. A diagnostics provider that reads a file here is run again
     * after that file has changed.
     *
     * <p>The id comes from a {@linkplain #locate(Span) located span} or from {@link Analysis#fileId(VfsPath)}.
     *
     * @param file a file of the host, possibly {@link #file()} itself
     * @return the parsed file, or {@code null} when it does not exist, has no text or is longer than
     *         {@link IdeLimits#maxDocumentLength()}
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IllegalArgumentException if the host does not know {@code file}
     * @throws IllegalStateException if the provider call has ended
     * @throws de.splatgames.aether.nodes.pipeline.query.QueryException if the syntax provider fails, or if a query is
     *         already parsing the file
     * @since 0.2.0
     */
    @Nullable
    default ParsedFile syntax(@NotNull final FileId file) {
        return this.query(IdeQueries.PARSE, file);
    }

    /**
     * Returns the file root in the host source lineage.
     *
     * @return the exact unit supplied to the syntax provider for this revision
     * @throws IllegalStateException if the provider call has ended
     */
    @NotNull
    SourceUnit unit();

    /**
     * Maps a source-lineage span to the file range diagnostics would report.
     *
     * <p>The span must belong to the host lineage: the current {@link #unit()}, another file or included unit in that
     * lineage, or a unit derived from one of them. A source id carries no map identity, so a span from an unrelated
     * source map has an undefined result when its numeric id happens to exist in the host lineage. Mapping uses the
     * complete file range when available and otherwise the file location. A newly seen valid resource path receives a
     * host file id. Diagnostics-provider calls record no query dependency because mapping reads only the immutable
     * lineage.
     *
     * @param span the span from the active host lineage
     * @return the mapped file and UTF-16 range, or {@code null} when the unit is unavailable, has no root or included
     *         file location, maps outside its source text or has no valid virtual-file path
     * @throws NullPointerException if {@code span} is {@code null}
     * @throws IllegalStateException if the provider call has ended
     */
    @Nullable
    FileRange locate(@NotNull final Span span);

    /**
     * Returns cooperative request-and-revision cancellation.
     *
     * @return cancellation for the active query or request snapshot
     * @throws IllegalStateException if the provider call has ended
     */
    @NotNull
    Cancellation cancellation();

    /**
     * Returns a resolver backed by same-revision overlay and disk inputs.
     *
     * @return the active virtual-file-system resolver
     * @throws IllegalStateException if the provider call has ended
     */
    @NotNull
    ResourceResolver resolver();

    /**
     * Reads current workspace settings through the active query or request snapshot.
     *
     * @return the immutable settings of the provider call's revision
     * @throws IllegalStateException if the provider call has ended
     */
    @NotNull
    IdeSettings settings();

    /**
     * Reads the workspace folders through the active query or request snapshot.
     *
     * <p>A provider that searches beyond the files it was given starts here. Each folder ends in a slash, so the
     * {@linkplain VfsPath#value() path} of a file inside starts with the path of the folder. The list keeps the order
     * of the client and stays the same during the call. The language server fills it from the workspace folders of the
     * client, or from its root folder; without either, and in a host that never set folders, it is empty. A folder
     * whose URI has a query or a fragment is missing, see {@link WorkspaceChange.Builder#folders(List)}.
     *
     * @return the immutable folders of the provider call's revision, possibly none
     * @throws IllegalStateException if the provider call has ended
     * @since 0.2.0
     * @see WorkspaceChange.Builder#folders(List)
     */
    @NotNull
    @Unmodifiable
    default List<VfsPath> folders() {
        return this.analysis().folders();
    }

    /**
     * Reads another memoized query without opening a nested snapshot.
     *
     * @param <K> the query key type
     * @param <V> the query result type
     * @param query the query definition to evaluate
     * @param key the non-null query key
     * @return the non-null query result
     * @throws NullPointerException if {@code query} or {@code key} is {@code null}
     * @throws IllegalStateException if the provider call has ended
     * @throws de.splatgames.aether.nodes.pipeline.query.QueryException if the nested query fails
     */
    @ApiStatus.Experimental
    @NotNull
    <K, V> V query(@NotNull final QueryDef<K, V> query, @NotNull final K key);
}
