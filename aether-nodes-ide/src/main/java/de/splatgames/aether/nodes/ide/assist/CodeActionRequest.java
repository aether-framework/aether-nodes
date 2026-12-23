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

package de.splatgames.aether.nodes.ide.assist;

import de.splatgames.aether.nodes.ide.Analysis;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Says for which place, and for which kinds of action, an editor asks.
 *
 * <p>A request starts with {@link #of(FileId, TextRange)}: no filter, invoked by the user, and the diagnostics of the
 * file itself. The {@code with} methods return changed copies.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see Analysis#codeActions
 */
@ApiStatus.Experimental
public final class CodeActionRequest {

    /**
     * File the request asks about.
     */
    @NotNull
    private final FileId file;

    /**
     * Caret or selection in the file.
     */
    @NotNull
    private final TextRange range;

    /**
     * Wanted kinds in their natural order; empty without a filter.
     */
    @NotNull
    private final Set<CodeActionKind> only;

    /**
     * Reason for the request.
     */
    @NotNull
    private final Trigger trigger;

    /**
     * Files whose check is read.
     */
    @NotNull
    private final Set<FileId> checkedFiles;

    /**
     * Keeps validated parts.
     *
     * @param file the file the request asks about
     * @param range the caret or selection
     * @param only an owned unmodifiable set of wanted kinds
     * @param trigger the reason for the request
     * @param checkedFiles an owned unmodifiable set of files to check
     */
    private CodeActionRequest(@NotNull final FileId file, @NotNull final TextRange range,
                              @NotNull final Set<CodeActionKind> only, @NotNull final Trigger trigger,
                              @NotNull final Set<FileId> checkedFiles) {
        this.file = file;
        this.range = range;
        this.only = only;
        this.trigger = trigger;
        this.checkedFiles = checkedFiles;
    }

    /**
     * Creates a request without a filter.
     *
     * @param file the file to ask about
     * @param range the selection, or an empty range for a caret
     * @return a new request with the trigger {@link Trigger#INVOKED} that checks {@code file} alone
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static CodeActionRequest of(@NotNull final FileId file, @NotNull final TextRange range) {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(range, "range");
        return new CodeActionRequest(file, range, Set.of(), Trigger.INVOKED, Set.of(file));
    }

    /**
     * Returns a copy that asks for some kinds only.
     *
     * @param kinds the wanted kinds, each including the more specific ones; an empty collection removes the filter
     * @return a new request
     * @throws NullPointerException if the collection or an element is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public CodeActionRequest withOnly(@NotNull final Collection<CodeActionKind> kinds) {
        Objects.requireNonNull(kinds, "kinds");
        final TreeSet<CodeActionKind> copy = new TreeSet<>();
        for (final CodeActionKind kind : kinds) {
            copy.add(Objects.requireNonNull(kind, "kinds element"));
        }
        return new CodeActionRequest(
                this.file, this.range, Collections.unmodifiableSortedSet(copy), this.trigger, this.checkedFiles);
    }

    /**
     * Returns a copy with another reason.
     *
     * @param value the reason for the request
     * @return a new request
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public CodeActionRequest withTrigger(@NotNull final Trigger value) {
        return new CodeActionRequest(
                this.file, this.range, this.only, Objects.requireNonNull(value, "value"), this.checkedFiles);
    }

    /**
     * Returns a copy that reads the diagnostics of other files.
     *
     * <p>A file that others include is often checked as a part of them: the diagnostics that stand in it come from the
     * check of the including files. Name these files here, and the file itself where its own check counts too.
     *
     * <p>Several of these files can report the same problem. A {@link CodeActionProvider} then gets it once, from the
     * check of the file whose {@linkplain de.splatgames.aether.nodes.ide.VfsPath path} comes first. When that file
     * includes this one, the last entry of
     * {@link de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic#includedFrom()} lies in it. Two problems are the
     * same when range, severity, code, message and suggestions are equal. A problem with another suggestion is given
     * as well. A provider that needs the other files with the same problem looks for them among
     * {@link #checkedFiles()}, whose trees it gets from
     * {@link de.splatgames.aether.nodes.ide.FeatureContext#syntax(FileId)}.
     *
     * @param files the files whose checks may report into {@link #file()}; they replace the present ones
     * @return a new request; with an empty collection it finds no diagnostics
     * @throws NullPointerException if the collection or an element is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public CodeActionRequest withCheckedFiles(@NotNull final Collection<FileId> files) {
        Objects.requireNonNull(files, "files");
        final LinkedHashSet<FileId> copy = new LinkedHashSet<>();
        for (final FileId checked : files) {
            copy.add(Objects.requireNonNull(checked, "files element"));
        }
        return new CodeActionRequest(
                this.file, this.range, this.only, this.trigger, Collections.unmodifiableSet(copy));
    }

    /**
     * Returns the file to ask about.
     *
     * @return the host-local file
     */
    @NotNull
    @Contract(pure = true)
    public FileId file() {
        return this.file;
    }

    /**
     * Returns the caret or selection.
     *
     * @return a half-open range in the current text of the file, empty for a caret
     */
    @NotNull
    @Contract(pure = true)
    public TextRange range() {
        return this.range;
    }

    /**
     * Returns the wanted kinds.
     *
     * @return an unmodifiable set in natural order; empty when there is no filter
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public Set<CodeActionKind> only() {
        return this.only;
    }

    /**
     * Returns the reason for the request.
     *
     * @return whether the user asked, or the editor on its own
     */
    @NotNull
    @Contract(pure = true)
    public Trigger trigger() {
        return this.trigger;
    }

    /**
     * Returns the files whose checks may report into the file.
     *
     * @return an unmodifiable set; the file alone unless changed
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public Set<FileId> checkedFiles() {
        return this.checkedFiles;
    }

    /**
     * Reports whether an action of a kind may be in the answer.
     *
     * @param kind the kind of the action
     * @return {@code true} without a filter, or when a wanted kind contains {@code kind}
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    @Contract(pure = true)
    public boolean wants(@NotNull final CodeActionKind kind) {
        Objects.requireNonNull(kind, "kind");
        return this.only.isEmpty() || this.asksFor(kind);
    }

    /**
     * Reports whether the filter names a kind.
     *
     * <p>Unlike {@link #wants}, a request without a filter asks for nothing in particular. Use it for an action that
     * must not stand among the others, such as one that changes the whole file.
     *
     * @param kind the kind of the action
     * @return whether a wanted kind contains {@code kind}; {@code false} without a filter
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    @Contract(pure = true)
    public boolean asksFor(@NotNull final CodeActionKind kind) {
        Objects.requireNonNull(kind, "kind");
        for (final CodeActionKind wanted : this.only) {
            if (wanted.contains(kind)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns the place and the size of the request.
     *
     * @return file index, range, trigger and the numbers of wanted kinds and checked files
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "CodeActionRequest[file=" + this.file.index() + ", range=[" + this.range.start() + ", "
                + this.range.end() + "), only=" + this.only.size() + ", trigger=" + this.trigger
                + ", checkedFiles=" + this.checkedFiles.size() + "]";
    }

    /**
     * Tells a request of the user from one that the editor makes on its own.
     *
     * <p>The set of constants is fixed.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @ApiStatus.Experimental
    public enum Trigger {
        /**
         * The user opened the list of actions or ran a command.
         */
        INVOKED,
        /**
         * The editor asked by itself, for example because the caret moved. Such requests are frequent.
         */
        AUTOMATIC
    }
}
