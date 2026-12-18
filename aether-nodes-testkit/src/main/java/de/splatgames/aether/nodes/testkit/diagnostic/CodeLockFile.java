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

package de.splatgames.aether.nodes.testkit.diagnostic;

import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Implements the bounded UTF-8 lock-file format used to reserve diagnostic code ids permanently.
 *
 * <p>Parsing treats malformed content as V14 problems. File-system failures and malformed UTF-8 remain environmental
 * failures because no trustworthy code id can be associated with them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CodeLockFile {

    /**
     * Text written for a code that may still be emitted.
     */
    private static final String ACTIVE = "active";

    /**
     * Text written for a code retained only as a permanent reservation.
     */
    private static final String RETIRED = "retired";

    /**
     * Prevents utility-class instantiation.
     */
    private CodeLockFile() {
    }

    /**
     * Renders declarations in id order with one tab-separated state per LF-terminated line.
     *
     * @param codes current declarations, including retired declarations
     * @return canonical lock-file text, or an empty string for no declarations
     * @throws NullPointerException if {@code codes}, one of its elements or an element's id is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    static String render(@NotNull final List<? extends DiagnosticCode> codes) {
        final List<? extends DiagnosticCode> copiedCodes = List.copyOf(Objects.requireNonNull(codes, "codes"));
        final List<DiagnosticCode> sortedCodes = new ArrayList<>(copiedCodes);
        sortedCodes.sort(Comparator.comparing(DiagnosticCode::id));
        final StringBuilder result = new StringBuilder(sortedCodes.size() * 16);
        for (final DiagnosticCode code : sortedCodes) {
            final String id = Objects.requireNonNull(code.id(), "code.id()");
            result.append(id)
                    .append('\t')
                    .append(code.retired() ? RETIRED : ACTIVE)
                    .append('\n');
        }
        return result.toString();
    }

    /**
     * Reads one resolved regular file with a strict size and UTF-8 bound.
     *
     * @param resolvedFile resolved lock-file path
     * @return decoded text, or an empty string when the path does not name a regular file
     * @throws NullPointerException if {@code resolvedFile} is {@code null}
     * @throws IllegalStateException if the file exceeds {@link CodeSpaceVerifier#MAX_LOCK_FILE_BYTES} bytes or is not
     *                               valid UTF-8
     * @throws UncheckedIOException if file metadata or content cannot be read
     */
    @NotNull
    @Blocking
    static String read(@NotNull final Path resolvedFile) {
        Objects.requireNonNull(resolvedFile, "resolvedFile");
        if (!Files.isRegularFile(resolvedFile)) {
            return "";
        }
        final byte[] bytes;
        try {
            final long size = Files.size(resolvedFile);
            if (size > CodeSpaceVerifier.MAX_LOCK_FILE_BYTES) {
                throw oversized(resolvedFile, size);
            }
            bytes = Files.readAllBytes(resolvedFile);
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read " + resolvedFile, exception);
        }
        if (bytes.length > CodeSpaceVerifier.MAX_LOCK_FILE_BYTES) {
            throw oversized(resolvedFile, bytes.length);
        }
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (final CharacterCodingException exception) {
            throw new IllegalStateException("code lock file " + resolvedFile + " is not valid UTF-8", exception);
        }
    }

    /**
     * Parses lock-file lines while retaining every valid first occurrence in file order.
     *
     * <p>One trailing carriage return is accepted as the second half of a CRLF line terminator. A missing final line
     * feed is accepted. A byte-order mark is malformed and rendered visibly. Every other syntax error becomes a V14
     * problem rather than an exception.
     *
     * @param text decoded lock-file text
     * @return parsed entries and format problems in encounter order
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static Parsed parse(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        if (text.isEmpty()) {
            return new Parsed(List.of(), List.of());
        }
        final String[] lines = text.split("\n", -1);
        final int lineCount = lines[lines.length - 1].isEmpty() ? lines.length - 1 : lines.length;
        final List<Entry> entries = new ArrayList<>();
        final List<CodeProblem> problems = new ArrayList<>();
        final Map<String, Entry> entriesById = new LinkedHashMap<>();
        for (int index = 0; index < lineCount; index++) {
            final String rawLine = lines[index];
            final String line = rawLine.endsWith("\r")
                    ? rawLine.substring(0, rawLine.length() - 1)
                    : rawLine;
            final String[] parts = line.split("\t", -1);
            if (parts.length != 2 || invalidId(parts[0])
                    || !(ACTIVE.equals(parts[1]) || RETIRED.equals(parts[1]))) {
                problems.add(new CodeProblem(
                        14,
                        "line " + (index + 1),
                        "malformed lock-file line: \"" + visible(line) + "\""));
                continue;
            }
            final Entry entry = new Entry(parts[0], RETIRED.equals(parts[1]));
            if (entriesById.putIfAbsent(entry.id(), entry) != null) {
                problems.add(new CodeProblem(14, entry.id(), "listed twice in the lock file"));
            } else {
                entries.add(entry);
            }
        }
        return new Parsed(entries, problems);
    }

    /**
     * Finds removed declarations and attempted re-activations without treating permitted additions or retirements as
     * errors.
     *
     * @param parsed parsed lock-file state
     * @param codes current declarations
     * @return unmodifiable V14 and V15 problems sorted by rule, id and text
     * @throws NullPointerException if an argument, code or code id is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    static @Unmodifiable List<CodeProblem> reconcile(@NotNull final Parsed parsed,
            @NotNull final List<? extends DiagnosticCode> codes) {
        Objects.requireNonNull(parsed, "parsed");
        final List<? extends DiagnosticCode> copiedCodes = List.copyOf(Objects.requireNonNull(codes, "codes"));
        final Map<String, DiagnosticCode> declaredById = new LinkedHashMap<>();
        for (final DiagnosticCode code : copiedCodes) {
            declaredById.putIfAbsent(Objects.requireNonNull(code.id(), "code.id()"), code);
        }
        final List<CodeProblem> problems = new ArrayList<>();
        for (final Entry entry : parsed.entries()) {
            final DiagnosticCode code = declaredById.get(entry.id());
            if (code == null) {
                problems.add(new CodeProblem(
                        14,
                        entry.id(),
                        "listed in the lock file but no longer declared by the enum; codes are never removed "
                                + "or reused"));
            } else if (entry.retired() && !code.retired()) {
                problems.add(new CodeProblem(
                        15,
                        entry.id(),
                        "the lock file records it as retired, but the code is active again; a retired code is never "
                                + "re-activated"));
            }
        }
        problems.sort(CodeProblem::compareTo);
        return List.copyOf(problems);
    }

    /**
     * Creates the stable failure for a lock file above its defensive byte limit.
     *
     * @param path resolved lock-file path
     * @param size observed file size in bytes
     * @return the size-limit failure
     */
    @NotNull
    private static IllegalStateException oversized(@NotNull final Path path, final long size) {
        return new IllegalStateException("code lock file " + path + " has " + size
                + " bytes, more than the limit of " + CodeSpaceVerifier.MAX_LOCK_FILE_BYTES);
    }

    /**
     * Reports whether a field cannot be a code id in either supported wire grammar.
     *
     * @param id candidate lock-file id
     * @return {@code true} for an empty id, one containing a byte-order mark or one containing whitespace
     */
    @Contract(pure = true)
    private static boolean invalidId(@NotNull final String id) {
        if (id.isEmpty()) {
            return true;
        }
        for (int index = 0; index < id.length(); index++) {
            final char unit = id.charAt(index);
            if (unit == '\uFEFF' || Character.isWhitespace(unit)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Makes otherwise invisible byte-order-mark, tab and carriage-return characters explicit in a format problem.
     *
     * @param line malformed line without its accepted CRLF terminator
     * @return visible line text
     */
    @NotNull
    @Contract(pure = true)
    private static String visible(@NotNull final String line) {
        return line.replace("\uFEFF", "\\uFEFF").replace("\t", "\\t").replace("\r", "\\r");
    }

    /**
     * Stores one unique well-formed lock-file line.
     *
     * @param id listed code id
     * @param retired whether the file records the id as retired
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Entry(@NotNull String id, boolean retired) {

        /**
         * Rejects a null id before an entry reaches reconciliation.
         *
         * @throws NullPointerException if {@code id} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Entry {
            Objects.requireNonNull(id, "id");
        }
    }

    /**
     * Stores valid entries in file order together with every format problem found during parsing.
     *
     * @param entries unique valid entries in file order
     * @param problems format problems in encounter order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Parsed(@NotNull @Unmodifiable List<Entry> entries,
                  @NotNull @Unmodifiable List<CodeProblem> problems) {

        /**
         * Defensively copies both lists so parsed lock-file state remains immutable.
         *
         * @throws NullPointerException if a list or one of its elements is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Parsed {
            entries = List.copyOf(entries);
            problems = List.copyOf(problems);
        }
    }
}
