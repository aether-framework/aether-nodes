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

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeForm;
import de.splatgames.aether.nodes.diagnostic.code.CodeRange;
import de.splatgames.aether.nodes.diagnostic.code.CodeRegistry;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.code.ExplanationRequirement;
import de.splatgames.aether.nodes.diagnostic.code.LintInfo;
import de.splatgames.aether.nodes.diagnostic.message.MessageStyle;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import de.splatgames.aether.nodes.testkit.ExpectMode;
import de.splatgames.aether.nodes.testkit.Golden;
import de.splatgames.aether.nodes.testkit.SnapshotMismatchError;
import de.splatgames.aether.nodes.testkit.internal.BaseDirectory;
import de.splatgames.aether.nodes.testkit.internal.GoldenFile;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Verifies diagnostic-code declarations, explanation resources and permanent id reservations.
 *
 * <h2>Usage</h2>
 * A code enum normally has one test that verifies both its declarations and its committed lock file:
 * <!-- @formatter:off -->
 * {@snippet lang=java id=verifyCodeSpace :
 * CodeSpaceVerifier.assertValid(PortCodes.class,
 *         Path.of("src/test/resources/aether-codes/PK/PortCodes.codes"));
 * }
 * <!-- @formatter:on -->
 * The conventional path is
 * {@code src/test/resources/aether-codes/<space-key>/<EnumSimpleName>.codes}. Each line contains a code id, one tab and
 * {@code active} or {@code retired}. Lines are sorted by id and encoded as UTF-8 with LF endings.
 *
 * <h2>Validation</h2>
 * {@link #verify(CodeSpace, Collection, List)} checks declaration rules V1 through V13 and returns every problem in
 * rule-number, id and text order. The assertion overloads add V14 lock-file retention and V15 no-reactivation checks.
 * Codes that are malformed or belong to another space do not trigger explanation lookup. Malformed declaration or
 * lock-file content is reported as assertion text rather than through diagnostic values.
 *
 * <h2>Update modes</h2>
 * The lock-file overload without an explicit mode uses {@link ExpectMode#current()}. Verify mode creates a missing file
 * and fails once, update mode creates or rewrites permitted changes, and strict mode never writes. Update mode may add
 * ids and change {@code active} to {@code retired}; it never removes an id, repairs malformed content or re-activates a
 * retired id.
 *
 * <h2>Thread safety and performance</h2>
 * The verifier is stateless and thread-safe. Work is linear in the supplied declarations plus one bounded explanation
 * lookup per declaration. Lock files are limited to {@value #MAX_LOCK_FILE_BYTES} bytes. Golden-file operations
 * serialize access to each resolved path within one JVM.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CodeSpace
 * @see Golden
 */
public final class CodeSpaceVerifier {

    /**
     * Largest accepted code lock file, in bytes.
     */
    public static final int MAX_LOCK_FILE_BYTES = 1_048_576;

    /**
     * Maximum numeric suffix admitted by the numeric code grammar.
     */
    private static final int MAX_NUMERIC_SUFFIX = 9_999;

    /**
     * Maximum explanation size required by the explanation-resource contract.
     */
    private static final int MAX_EXPLANATION_BYTES = 65_536;

    /**
     * Prevents static-verifier instantiation.
     */
    private CodeSpaceVerifier() {
    }

    /**
     * Checks declaration, registry, message and explanation rules V1 through V13.
     *
     * <p>Both incoming collections are copied before validation. Duplicate occurrences of the same code reference are
     * idempotent, while distinct references carrying one id violate V2. Explanation lookups may block. An empty code
     * collection returns an empty list. The result is unmodifiable and sorted by numeric rule, id and problem text.
     *
     * @param space code space every declaration is expected to use by identity
     * @param codes declarations to verify in caller iteration order
     * @param allowedRanges optional additional numeric suffix restrictions
     * @return all rendered V1 through V13 problems in deterministic order
     * @throws NullPointerException if an argument, collection element, required code accessor or allowed range is
     *                              {@code null}
     * @throws IllegalArgumentException if {@code allowedRanges} is non-empty for an identifier-form space
     */
    @NotNull
    @Blocking
    public static @Unmodifiable List<String> verify(@NotNull final CodeSpace space,
            @NotNull final Collection<? extends DiagnosticCode> codes,
            @NotNull final List<CodeRange> allowedRanges) {
        final List<CodeProblem> problems = verifyProblems(space, codes, allowedRanges);
        final List<String> rendered = new ArrayList<>(problems.size());
        for (final CodeProblem problem : problems) {
            rendered.add(problem.render());
        }
        return List.copyOf(rendered);
    }

    /**
     * Verifies one enum without a lock file and fails when any V1 through V13 rule is violated.
     *
     * <p>An enum with no constants is valid. The method performs read-only reflection only on the supplied class.
     *
     * @param <E> diagnostic-code enum type
     * @param codeEnum enum class to verify
     * @throws NullPointerException if {@code codeEnum} or a required code accessor is {@code null}
     * @throws IllegalArgumentException if a raw call supplies a non-enum class or an enum that does not implement
     *                                  {@link DiagnosticCode}
     * @throws AssertionError if one or more verifier rules fail
     */
    @Blocking
    public static <E extends Enum<E> & DiagnosticCode> void assertValid(@NotNull final Class<E> codeEnum) {
        final List<DiagnosticCode> codes = enumConstants(codeEnum);
        if (codes.isEmpty()) {
            return;
        }
        final CodeSpace space = requiredSpace(codes.getFirst());
        final List<CodeProblem> problems = verifyProblems(space, codes, List.of());
        assertNoProblems(codeEnum, space, problems);
    }

    /**
     * Verifies one enum and its lock file under the process-wide expectation mode.
     *
     * <p>Relative paths resolve against the Maven module base and then the process working directory. A valid enum is
     * compared with canonical id-sorted lock-file text. Update mode restores a tolerated missing final line feed. A
     * declaration or lock-file rule failure never rewrites the file. {@link SnapshotMismatchError} from a permitted
     * lock-file difference propagates unchanged.
     *
     * @param <E> diagnostic-code enum type
     * @param codeEnum enum class to verify
     * @param lockFile absolute or module-base-relative lock-file path
     * @param allowedRanges optional additional numeric suffix restrictions
     * @throws NullPointerException if an argument, range, required code accessor or declaration is {@code null}
     * @throws IllegalArgumentException if a raw class is not a diagnostic-code enum, ranges are supplied for an
     *                                  identifier space or the resolved path is a directory
     * @throws IllegalStateException if expectation-mode configuration is invalid, the lock file is oversized or the
     *                               lock file is not valid UTF-8
     * @throws AssertionError if a verifier rule fails or one path receives contradictory updates in one JVM
     * @throws SnapshotMismatchError if the selected mode requires a mismatch or missing-file failure
     * @throws UncheckedIOException if reading or writing the lock file fails
     */
    @Blocking
    public static <E extends Enum<E> & DiagnosticCode> void assertValid(@NotNull final Class<E> codeEnum,
            @NotNull final Path lockFile,
            @NotNull final CodeRange... allowedRanges) {
        assertValid(
                codeEnum,
                lockFile,
                ExpectMode.current(),
                BaseDirectory.current(),
                allowedRanges);
    }

    /**
     * Verifies one enum and lock file with explicit process settings for deterministic runner integration.
     *
     * @param <E> diagnostic-code enum type
     * @param codeEnum enum class to verify
     * @param lockFile absolute or base-relative lock-file path
     * @param mode explicit expectation mode
     * @param baseDirectory base used only when {@code lockFile} is relative
     * @param allowedRanges optional additional numeric suffix restrictions
     * @throws NullPointerException if an argument, range, required code accessor or declaration is {@code null}
     * @throws IllegalArgumentException if a raw class is not a diagnostic-code enum, ranges are supplied for an
     *                                  identifier space or the resolved path is a directory
     * @throws IllegalStateException if the lock file is oversized or not valid UTF-8
     * @throws AssertionError if a verifier rule fails or one path receives contradictory updates in one JVM
     * @throws SnapshotMismatchError if the selected mode requires a mismatch or missing-file failure
     * @throws UncheckedIOException if reading or writing the lock file fails
     */
    @Blocking
    static <E extends Enum<E> & DiagnosticCode> void assertValid(@NotNull final Class<E> codeEnum,
            @NotNull final Path lockFile,
            @NotNull final ExpectMode mode,
            @NotNull final Path baseDirectory,
            @NotNull final CodeRange... allowedRanges) {
        Objects.requireNonNull(codeEnum, "codeEnum");
        Objects.requireNonNull(lockFile, "lockFile");
        Objects.requireNonNull(mode, "mode");
        Objects.requireNonNull(baseDirectory, "baseDirectory");
        Objects.requireNonNull(allowedRanges, "allowedRanges");
        final List<CodeRange> ranges = List.of(allowedRanges);
        final List<DiagnosticCode> codes = enumConstants(codeEnum);
        final CodeSpace space = codes.isEmpty() ? null : requiredSpace(codes.getFirst());
        final List<CodeProblem> problems = space == null
                ? new ArrayList<>()
                : new ArrayList<>(verifyProblems(space, codes, ranges));
        final Path resolvedFile = GoldenFile.resolve(lockFile, baseDirectory);
        final CodeLockFile.Parsed parsed = CodeLockFile.parse(CodeLockFile.read(resolvedFile));
        problems.addAll(parsed.problems());
        problems.addAll(CodeLockFile.reconcile(parsed, codes));
        problems.sort(CodeProblem::compareTo);
        assertNoProblems(codeEnum, space, problems);
        GoldenFile.assertMatchesEnsuringFinalLineFeed(lockFile, CodeLockFile.render(codes), mode, baseDirectory);
    }

    /**
     * Performs all non-file validation and retains structured problems for assertion composition.
     *
     * @param space expected owning space
     * @param codes declarations in caller iteration order
     * @param allowedRanges additional numeric restrictions
     * @return sorted immutable structured problems
     * @throws NullPointerException if an argument or collection element is {@code null}
     * @throws IllegalArgumentException if ranges are supplied for an identifier-form space
     */
    @NotNull
    @Blocking
    private static List<CodeProblem> verifyProblems(@NotNull final CodeSpace space,
            @NotNull final Collection<? extends DiagnosticCode> codes,
            @NotNull final List<CodeRange> allowedRanges) {
        Objects.requireNonNull(space, "space");
        final List<? extends DiagnosticCode> copiedCodes = List.copyOf(Objects.requireNonNull(codes, "codes"));
        final List<CodeRange> copiedRanges = List.copyOf(Objects.requireNonNull(allowedRanges, "allowedRanges"));
        if (space.form() == CodeForm.IDENTIFIER && !copiedRanges.isEmpty()) {
            throw new IllegalArgumentException(
                    "allowed ranges do not apply to the identifier-form code space `" + space.key() + "`");
        }
        final List<CodeData> data = readCodeData(uniqueCodesByIdentity(copiedCodes));
        final List<CodeProblem> problems = new ArrayList<>();
        final Set<DiagnosticCode> invalidIds = identitySet();
        final Set<DiagnosticCode> foreignSpaces = identitySet();

        checkIdsAndSpaces(space, data, problems, invalidIds, foreignSpaces);
        final boolean duplicateIds = checkDuplicateIds(data, problems);
        checkSummaries(space, data, problems);
        checkRanges(space, data, copiedRanges, invalidIds, foreignSpaces, problems);
        checkStringForms(data, problems);
        final boolean lintUniquenessProblems = checkLints(data, problems);
        if (invalidIds.isEmpty() && foreignSpaces.isEmpty() && !duplicateIds && !lintUniquenessProblems) {
            checkRegistry(space, data, problems);
        }
        checkTemplatesRequired(space, data, problems);
        checkExplanations(space, data, invalidIds, foreignSpaces, problems);
        checkTemplates(space, data, problems);
        checkFrameworkWording(space, data, problems);
        problems.sort(CodeProblem::compareTo);
        return List.copyOf(problems);
    }

    /**
     * Reads each declaration's required and optional metadata once for stable rule evaluation.
     *
     * @param codes copied declarations
     * @return metadata in caller iteration order
     * @throws NullPointerException if a required accessor returns {@code null}
     */
    @NotNull
    private static List<CodeData> readCodeData(@NotNull final List<? extends DiagnosticCode> codes) {
        final List<CodeData> result = new ArrayList<>(codes.size());
        for (final DiagnosticCode code : codes) {
            final String declaration = declarationName(code);
            final String id = Objects.requireNonNull(code.id(), declaration + ".id()");
            final CodeSpace declaredSpace = Objects.requireNonNull(code.space(), declaration + ".space()");
            final Severity severity = Objects.requireNonNull(
                    code.defaultSeverity(), declaration + ".defaultSeverity()");
            result.add(new CodeData(
                    code,
                    id,
                    declaredSpace,
                    severity,
                    code.summary(),
                    code.template(),
                    code.lint(),
                    code.retired()));
        }
        return List.copyOf(result);
    }

    /**
     * Applies V1 and V3 while recording declarations that later space-dependent rules must skip.
     *
     * @param space expected owning space
     * @param data declaration metadata
     * @param problems destination problems
     * @param invalidIds declarations rejected by the expected space
     * @param foreignSpaces declarations carrying another space identity
     */
    private static void checkIdsAndSpaces(@NotNull final CodeSpace space,
            @NotNull final List<CodeData> data,
            @NotNull final List<CodeProblem> problems,
            @NotNull final Set<DiagnosticCode> invalidIds,
            @NotNull final Set<DiagnosticCode> foreignSpaces) {
        for (final CodeData item : data) {
            if (!space.accepts(item.id())) {
                invalidIds.add(item.code());
                final String form = space.form() == CodeForm.NUMERIC ? "numeric" : "identifier";
                problems.add(new CodeProblem(
                        1,
                        item.id(),
                        "not a valid id for code space " + space.key() + " (" + form + " form)"));
            }
            if (item.space() != space) {
                foreignSpaces.add(item.code());
                final String text = item.space().key().equals(space.key())
                        ? "is declared in a different CodeSpace instance with the key " + space.key()
                        : "is declared in code space " + item.space().key() + ", not in " + space.key();
                problems.add(new CodeProblem(3, item.id(), text));
            }
        }
    }

    /**
     * Applies V2 using identity semantics and caller iteration order for declaration names.
     *
     * @param data declaration metadata
     * @param problems destination problems
     * @return whether any id is carried by more than one distinct reference
     */
    private static boolean checkDuplicateIds(@NotNull final List<CodeData> data,
            @NotNull final List<CodeProblem> problems) {
        final Map<String, List<DiagnosticCode>> declarationsById = new LinkedHashMap<>();
        for (final CodeData item : data) {
            final List<DiagnosticCode> declarations = declarationsById.computeIfAbsent(
                    item.id(), ignored -> new ArrayList<>());
            if (!containsIdentity(declarations, item.code())) {
                declarations.add(item.code());
            }
        }
        boolean duplicate = false;
        for (final Map.Entry<String, List<DiagnosticCode>> entry : declarationsById.entrySet()) {
            if (entry.getValue().size() > 1) {
                duplicate = true;
                final List<String> names = new ArrayList<>(entry.getValue().size());
                for (final DiagnosticCode code : entry.getValue()) {
                    names.add(declarationName(code));
                }
                problems.add(new CodeProblem(
                        2,
                        entry.getKey(),
                        "declared " + names.size() + " times: " + String.join(", ", names)));
            }
        }
        return duplicate;
    }

    /**
     * Applies V4 summary presence, length and configured message-style checks.
     *
     * @param space verified space
     * @param data declaration metadata
     * @param problems destination problems
     */
    private static void checkSummaries(@NotNull final CodeSpace space,
            @NotNull final List<CodeData> data,
            @NotNull final List<CodeProblem> problems) {
        for (final CodeData item : data) {
            final String summary = item.summary();
            if (summary == null) {
                problems.add(new CodeProblem(4, item.id(), "summary() returned null"));
                continue;
            }
            if (summary.isBlank()) {
                problems.add(new CodeProblem(4, item.id(), "summary is blank"));
            }
            if (summary.length() > 120) {
                problems.add(new CodeProblem(
                        4,
                        item.id(),
                        "summary is " + summary.length() + " UTF-16 units long, more than 120"));
            }
            addStyleProblems(4, "summary", space, item.id(), summary, problems);
        }
    }

    /**
     * Applies V5 declared-space and caller-supplied numeric allocation restrictions.
     *
     * @param space verified space
     * @param data declaration metadata
     * @param allowedRanges additional restrictions
     * @param invalidIds declarations that failed V1
     * @param foreignSpaces declarations that failed V3
     * @param problems destination problems
     */
    private static void checkRanges(@NotNull final CodeSpace space,
            @NotNull final List<CodeData> data,
            @NotNull final List<CodeRange> allowedRanges,
            @NotNull final Set<DiagnosticCode> invalidIds,
            @NotNull final Set<DiagnosticCode> foreignSpaces,
            @NotNull final List<CodeProblem> problems) {
        if (space.form() != CodeForm.NUMERIC) {
            return;
        }
        for (final CodeData item : data) {
            if (invalidIds.contains(item.code()) || foreignSpaces.contains(item.code())) {
                continue;
            }
            final int number = numericSuffix(space, item.id());
            if (!space.ranges().isEmpty() && !containsNumber(space.ranges(), number)) {
                problems.add(new CodeProblem(
                        5,
                        item.id(),
                        "number " + number + " is outside every declared range of code space " + space.key()));
            }
            if (!allowedRanges.isEmpty() && !containsNumber(allowedRanges, number)) {
                problems.add(new CodeProblem(
                        5,
                        item.id(),
                        "number " + number + " is outside the allowed ranges " + renderRanges(allowedRanges)));
            }
        }
    }

    /**
     * Applies V6 to the bounded debug representation required from every code.
     *
     * @param data declaration metadata
     * @param problems destination problems
     */
    private static void checkStringForms(@NotNull final List<CodeData> data,
            @NotNull final List<CodeProblem> problems) {
        for (final CodeData item : data) {
            final String rendered = item.code().toString();
            if (!item.id().equals(rendered)) {
                final String value = rendered == null ? "null" : "\"" + rendered + "\"";
                problems.add(new CodeProblem(6, item.id(), "toString() returns " + value + " instead of the id"));
            }
        }
    }

    /**
     * Applies V9 lint severity, unique-name and name/group disjointness checks.
     *
     * @param data declaration metadata
     * @param problems destination problems
     * @return whether a uniqueness problem prevents registry construction
     */
    private static boolean checkLints(@NotNull final List<CodeData> data,
            @NotNull final List<CodeProblem> problems) {
        final List<CodeData> uniqueData = uniqueByIdentity(data);
        final Map<String, List<CodeData>> byName = new LinkedHashMap<>();
        for (final CodeData item : uniqueData) {
            final LintInfo lint = item.lint();
            if (lint != null) {
                if (item.severity() != Severity.WARNING) {
                    problems.add(new CodeProblem(
                            9,
                            item.id(),
                            "is a lint but its default severity is " + item.severity() + ", not WARNING"));
                }
                byName.computeIfAbsent(lint.name(), ignored -> new ArrayList<>()).add(item);
            }
        }
        boolean uniquenessProblem = false;
        for (final Map.Entry<String, List<CodeData>> entry : byName.entrySet()) {
            final List<CodeData> owners = entry.getValue();
            owners.sort(CodeSpaceVerifier::compareCodeData);
            if (owners.size() > 1) {
                uniquenessProblem = true;
                final List<String> otherIds = new ArrayList<>(owners.size() - 1);
                for (int index = 1; index < owners.size(); index++) {
                    otherIds.add(owners.get(index).id());
                }
                problems.add(new CodeProblem(
                        9,
                        owners.getFirst().id(),
                        "lint name \"" + entry.getKey() + "\" is also declared by "
                                + String.join(", ", otherIds)));
            }
        }
        for (final CodeData item : uniqueData) {
            final LintInfo lint = item.lint();
            if (lint != null && lint.group() != null) {
                final List<CodeData> owners = byName.get(lint.group());
                if (owners != null) {
                    uniquenessProblem = true;
                    owners.sort(CodeSpaceVerifier::compareCodeData);
                    problems.add(new CodeProblem(
                            9,
                            item.id(),
                            "lint group \"" + lint.group() + "\" is also the lint name of "
                                    + owners.getFirst().id()));
                }
            }
        }
        return uniquenessProblem;
    }

    /**
     * Applies V7 by building the production registry and probing exact, folded and unknown ids.
     *
     * @param space verified space
     * @param data declaration metadata
     * @param problems destination problems
     */
    @SuppressWarnings("ReferenceEquality")
    private static void checkRegistry(@NotNull final CodeSpace space,
            @NotNull final List<CodeData> data,
            @NotNull final List<CodeProblem> problems) {
        final List<DiagnosticCode> codes = new ArrayList<>(data.size());
        for (final CodeData item : data) {
            codes.add(item.code());
        }
        final CodeRegistry registry;
        try {
            registry = CodeRegistry.builder().addAll(codes).build();
        } catch (final IllegalArgumentException exception) {
            problems.add(new CodeProblem(
                    7,
                    space.key(),
                    "the code registry rejected these codes: " + exception.getMessage()));
            return;
        }
        for (final CodeData item : data) {
            if (registry.find(item.id()) != item.code()) {
                problems.add(new CodeProblem(7, item.id(), "a registry of these codes does not resolve its own id"));
            }
            if (space.form() == CodeForm.NUMERIC) {
                final String lower = item.id().toLowerCase(Locale.ROOT);
                if (registry.find(lower) != item.code()) {
                    problems.add(new CodeProblem(
                            7,
                            item.id(),
                            "a registry of these codes does not resolve the lower-case spelling " + lower));
                }
            }
        }
        final String probe = unknownProbe(space, data);
        if (probe != null && registry.find(probe) != null) {
            problems.add(new CodeProblem(
                    7,
                    space.key(),
                    "a registry of these codes resolves the unknown id " + probe));
        }
    }

    /**
     * Applies V8's framework requirement for an active declaration's reusable template.
     *
     * @param space verified space
     * @param data declaration metadata
     * @param problems destination problems
     */
    private static void checkTemplatesRequired(@NotNull final CodeSpace space,
            @NotNull final List<CodeData> data,
            @NotNull final List<CodeProblem> problems) {
        if (space != CodeSpace.FRAMEWORK) {
            return;
        }
        for (final CodeData item : data) {
            if (!item.retired() && item.template() == null) {
                problems.add(new CodeProblem(
                        8,
                        item.id(),
                        "has no message template; every active framework code declares one"));
            }
        }
    }

    /**
     * Applies V10 explanation coverage and V11 explanation encoding and heading rules.
     *
     * @param space verified space
     * @param data declaration metadata
     * @param invalidIds declarations that failed V1
     * @param foreignSpaces declarations that failed V3
     * @param problems destination problems
     */
    private static void checkExplanations(@NotNull final CodeSpace space,
            @NotNull final List<CodeData> data,
            @NotNull final Set<DiagnosticCode> invalidIds,
            @NotNull final Set<DiagnosticCode> foreignSpaces,
            @NotNull final List<CodeProblem> problems) {
        for (final CodeData item : data) {
            if (invalidIds.contains(item.code()) || foreignSpaces.contains(item.code())) {
                continue;
            }
            final String path = explanationPath(space, item.id());
            final String explanation;
            try {
                explanation = space.explanation(item.code());
            } catch (final IllegalStateException exception) {
                problems.add(new CodeProblem(
                        11,
                        item.id(),
                        "explanation " + path + " cannot be read: " + exception.getMessage()));
                continue;
            } catch (final RuntimeException exception) {
                problems.add(new CodeProblem(
                        11,
                        item.id(),
                        "the explanation source failed for " + path + ": "
                                + exception.getClass().getSimpleName() + ": " + exception.getMessage()));
                continue;
            }
            if (explanation == null) {
                if (requiresExplanation(space.explanationRequirement(), item)) {
                    problems.add(new CodeProblem(
                            10,
                            item.id(),
                            "requires the explanation resource " + path + ", which is missing"));
                }
            } else {
                checkExplanation(item.id(), path, explanation, problems);
            }
        }
    }

    /**
     * Applies V11 to one decoded explanation returned by its source.
     *
     * @param id verified code id
     * @param path derived explanation path
     * @param explanation decoded explanation text
     * @param problems destination problems
     */
    private static void checkExplanation(@NotNull final String id,
            @NotNull final String path,
            @NotNull final String explanation,
            @NotNull final List<CodeProblem> problems) {
        final boolean startsWithBom = !explanation.isEmpty() && explanation.charAt(0) == '\uFEFF';
        if (startsWithBom) {
            problems.add(new CodeProblem(11, id, "explanation " + path + " starts with a byte-order mark"));
        }
        final int carriageReturn = explanation.indexOf('\r');
        if (carriageReturn >= 0) {
            problems.add(new CodeProblem(
                    11,
                    id,
                    "explanation " + path + " contains a carriage return at offset " + carriageReturn
                            + "; explanations use LF line endings"));
        }
        final int unpairedSurrogate = unpairedSurrogateOffset(explanation);
        if (unpairedSurrogate >= 0) {
            problems.add(new CodeProblem(
                    11,
                    id,
                    "explanation " + path + " is not valid UTF-8: unpaired surrogate at offset "
                            + unpairedSurrogate));
        } else {
            final int bytes = explanation.getBytes(StandardCharsets.UTF_8).length;
            if (bytes > MAX_EXPLANATION_BYTES) {
                problems.add(new CodeProblem(
                        11,
                        id,
                        "explanation " + path + " is " + bytes + " bytes, more than 65536"));
            }
        }
        final int firstOffset = startsWithBom ? 1 : 0;
        final int lineFeed = explanation.indexOf('\n', firstOffset);
        final int firstEnd = lineFeed < 0 ? explanation.length() : lineFeed;
        String firstLine = explanation.substring(firstOffset, firstEnd);
        if (firstLine.endsWith("\r")) {
            firstLine = firstLine.substring(0, firstLine.length() - 1);
        }
        if (!firstLine.equals("# " + id)) {
            problems.add(new CodeProblem(
                    11,
                    id,
                    "explanation " + path + " starts with \"" + firstLine + "\" instead of \"# " + id + "\""));
        }
    }

    /**
     * Applies V12 message style and single-line label-template rules.
     *
     * @param space verified space
     * @param data declaration metadata
     * @param problems destination problems
     */
    private static void checkTemplates(@NotNull final CodeSpace space,
            @NotNull final List<CodeData> data,
            @NotNull final List<CodeProblem> problems) {
        for (final CodeData item : data) {
            final MessageTemplate template = item.template();
            if (template != null) {
                addStyleProblems(12, "template", space, item.id(), template.pattern(), problems);
                if (item.code() instanceof final Enum<?> constant
                        && constant.name().endsWith("_LABEL")
                        && template.hasLineBreak()) {
                    problems.add(new CodeProblem(12, item.id(), "label template contains a line break"));
                }
            }
        }
    }

    /**
     * Applies V13's framework wording rule under locale-independent case folding.
     *
     * @param space verified space
     * @param data declaration metadata
     * @param problems destination problems
     */
    private static void checkFrameworkWording(@NotNull final CodeSpace space,
            @NotNull final List<CodeData> data,
            @NotNull final List<CodeProblem> problems) {
        if (space != CodeSpace.FRAMEWORK) {
            return;
        }
        for (final CodeData item : data) {
            if (item.summary() != null && containsIllegal(item.summary())) {
                problems.add(new CodeProblem(
                        13,
                        item.id(),
                        "summary contains \"illegal\"; framework messages say \"invalid\""));
            }
            if (item.template() != null && containsIllegal(item.template().pattern())) {
                problems.add(new CodeProblem(
                        13,
                        item.id(),
                        "template contains \"illegal\"; framework messages say \"invalid\""));
            }
        }
    }

    /**
     * Adds initial- and final-character problems for the configured message style.
     *
     * @param rule owning verifier rule
     * @param role {@code summary} or {@code template}
     * @param space verified space
     * @param id code id
     * @param text raw summary or template pattern
     * @param problems destination problems
     */
    private static void addStyleProblems(final int rule,
            @NotNull final String role,
            @NotNull final CodeSpace space,
            @NotNull final String id,
            @NotNull final String text,
            @NotNull final List<CodeProblem> problems) {
        final MessageStyle style = space.messageStyle();
        if (style == MessageStyle.UNCHECKED || text.isEmpty()) {
            return;
        }
        final char first = text.charAt(0);
        final boolean exemptInitial = first == '{' || first == '`';
        if (!exemptInitial && style == MessageStyle.LOWERCASE_NO_PERIOD
                && Character.isUpperCase(first)
                && (text.length() == 1 || Character.isLowerCase(text.charAt(1)))) {
            problems.add(new CodeProblem(
                    rule,
                    id,
                    role + " starts with an upper-case letter; code space " + space.key()
                            + " uses LOWERCASE_NO_PERIOD"));
        } else if (!exemptInitial && style == MessageStyle.SENTENCE && Character.isLowerCase(first)) {
            problems.add(new CodeProblem(
                    rule,
                    id,
                    role + " starts with a lower-case letter; code space " + space.key() + " uses SENTENCE"));
        }
        final String stripped = text.stripTrailing();
        if (stripped.isEmpty()) {
            return;
        }
        final char last = stripped.charAt(stripped.length() - 1);
        if (style == MessageStyle.LOWERCASE_NO_PERIOD && last == '.') {
            problems.add(new CodeProblem(
                    rule,
                    id,
                    role + " ends with a period; code space " + space.key() + " uses LOWERCASE_NO_PERIOD"));
        } else if (style == MessageStyle.SENTENCE && last != '.' && last != '?' && last != '!') {
            problems.add(new CodeProblem(
                    rule,
                    id,
                    role + " does not end in \".\", \"?\" or \"!\"; code space " + space.key()
                            + " uses SENTENCE"));
        }
    }

    /**
     * Resolves enum constants defensively for raw reflective callers.
     *
     * @param <E> nominal diagnostic-code enum type
     * @param codeEnum caller-supplied class
     * @return constants in declaration order as diagnostic-code references
     * @throws NullPointerException if {@code codeEnum} is {@code null}
     * @throws IllegalArgumentException if the class is not an enum or a constant is not a diagnostic code
     */
    @NotNull
    private static <E extends Enum<E> & DiagnosticCode> List<DiagnosticCode> enumConstants(
            @NotNull final Class<E> codeEnum) {
        Objects.requireNonNull(codeEnum, "codeEnum");
        final Object[] constants = codeEnum.getEnumConstants();
        if (constants == null) {
            throw new IllegalArgumentException("not an enum class: " + codeEnum.getName());
        }
        final List<DiagnosticCode> codes = new ArrayList<>(constants.length);
        for (final Object constant : constants) {
            if (!(constant instanceof final DiagnosticCode code)) {
                throw new IllegalArgumentException("not a diagnostic code enum: " + codeEnum.getName());
            }
            codes.add(code);
        }
        return List.copyOf(codes);
    }

    /**
     * Throws one runner-agnostic assertion containing every sorted problem.
     *
     * @param codeEnum verified enum class
     * @param space owning space, or {@code null} for an empty enum
     * @param problems sorted problems
     * @throws AssertionError if {@code problems} is non-empty
     */
    private static void assertNoProblems(@NotNull final Class<?> codeEnum,
            @Nullable final CodeSpace space,
            @NotNull final List<CodeProblem> problems) {
        if (problems.isEmpty()) {
            return;
        }
        final String subject = space == null
                ? "code enum " + codeEnum.getName()
                : "code space " + space.key() + " of " + codeEnum.getName();
        final StringBuilder message = new StringBuilder(subject)
                .append(" has ")
                .append(problems.size())
                .append(problems.size() == 1 ? " problem:" : " problems:");
        for (final CodeProblem problem : problems) {
            message.append('\n').append(problem.render());
        }
        throw new AssertionError(message.toString());
    }

    /**
     * Returns a mandatory owning space with a declaration-specific null failure.
     *
     * @param code declaration to inspect
     * @return non-null owning space
     * @throws NullPointerException if {@link DiagnosticCode#space()} returns {@code null}
     */
    @NotNull
    private static CodeSpace requiredSpace(@NotNull final DiagnosticCode code) {
        return Objects.requireNonNull(code.space(), declarationName(code) + ".space()");
    }

    /**
     * Builds the stable declaration name used by V2 and invalid-accessor failures.
     *
     * @param code declaration to name
     * @return enum type plus constant name, or the implementation class name
     */
    @NotNull
    private static String declarationName(@NotNull final DiagnosticCode code) {
        if (code instanceof final Enum<?> constant) {
            return constant.getDeclaringClass().getSimpleName() + "." + constant.name();
        }
        return code.getClass().getName();
    }

    /**
     * Reports whether one list already contains a reference by identity.
     *
     * @param values existing references
     * @param candidate candidate reference
     * @return {@code true} when the exact reference is present
     */
    @SuppressWarnings("ReferenceEquality")
    private static boolean containsIdentity(@NotNull final List<DiagnosticCode> values,
            @NotNull final DiagnosticCode candidate) {
        for (final DiagnosticCode value : values) {
            if (value == candidate) {
                return true;
            }
        }
        return false;
    }

    /**
     * Removes repeated declaration references before any rule observes them.
     *
     * @param codes copied declarations in caller iteration order
     * @return immutable declarations retaining each reference's first occurrence
     */
    @NotNull
    private static List<DiagnosticCode> uniqueCodesByIdentity(@NotNull final List<? extends DiagnosticCode> codes) {
        final Set<DiagnosticCode> seen = identitySet();
        final List<DiagnosticCode> result = new ArrayList<>();
        for (final DiagnosticCode code : codes) {
            if (seen.add(code)) {
                result.add(code);
            }
        }
        return List.copyOf(result);
    }

    /**
     * Removes repeated references while preserving their first occurrence.
     *
     * @param data declaration metadata
     * @return mutable list of first occurrences
     */
    @NotNull
    private static List<CodeData> uniqueByIdentity(@NotNull final List<CodeData> data) {
        final Set<DiagnosticCode> seen = identitySet();
        final List<CodeData> result = new ArrayList<>();
        for (final CodeData item : data) {
            if (seen.add(item.code())) {
                result.add(item);
            }
        }
        return result;
    }

    /**
     * Creates an identity-based set for declaration bookkeeping.
     *
     * @param <T> reference type
     * @return empty mutable identity set
     */
    @NotNull
    private static <T> Set<T> identitySet() {
        return java.util.Collections.newSetFromMap(new IdentityHashMap<>());
    }

    /**
     * Compares declaration snapshots by id and then stable declaration name.
     *
     * @param left first snapshot
     * @param right second snapshot
     * @return comparison result
     */
    private static int compareCodeData(@NotNull final CodeData left, @NotNull final CodeData right) {
        final int idComparison = left.id().compareTo(right.id());
        return idComparison != 0
                ? idComparison
                : declarationName(left.code()).compareTo(declarationName(right.code()));
    }

    /**
     * Reports whether any range contains a numeric suffix.
     *
     * @param ranges ranges to search
     * @param number suffix to locate
     * @return {@code true} when a range contains the suffix
     */
    private static boolean containsNumber(@NotNull final List<CodeRange> ranges, final int number) {
        for (final CodeRange range : ranges) {
            if (range.contains(number)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Extracts the already-validated four-digit numeric suffix.
     *
     * @param space numeric owning space
     * @param id accepted id
     * @return suffix from one through 9,999
     */
    private static int numericSuffix(@NotNull final CodeSpace space, @NotNull final String id) {
        return Integer.parseInt(id.substring(space.key().length()));
    }

    /**
     * Renders only the inclusive endpoints of caller-supplied restrictions.
     *
     * @param ranges restrictions in caller order
     * @return bracketed comma-separated endpoint pairs
     */
    @NotNull
    private static String renderRanges(@NotNull final List<CodeRange> ranges) {
        final List<String> rendered = new ArrayList<>(ranges.size());
        for (final CodeRange range : ranges) {
            rendered.add(range.first() + "-" + range.last());
        }
        return "[" + String.join(", ", rendered) + "]";
    }

    /**
     * Chooses an unused deterministic registry probe within the selected wire form.
     *
     * @param space verified space
     * @param data declarations
     * @return unused accepted id, or {@code null} when a numeric space declares every suffix
     */
    @Nullable
    private static String unknownProbe(@NotNull final CodeSpace space, @NotNull final List<CodeData> data) {
        final Set<String> ids = new HashSet<>();
        for (final CodeData item : data) {
            ids.add(item.id());
        }
        if (space.form() == CodeForm.NUMERIC) {
            for (int suffix = MAX_NUMERIC_SUFFIX; suffix >= 1; suffix--) {
                final String candidate = space.key() + String.format(Locale.ROOT, "%04d", suffix);
                if (!ids.contains(candidate)) {
                    return candidate;
                }
            }
            return null;
        }
        final String base = space.key() + ":UNKNOWN_CODE";
        if (!ids.contains(base)) {
            return base;
        }
        for (int suffix = 0; suffix <= ids.size(); suffix++) {
            final String candidate = base + "_" + suffix;
            if (!ids.contains(candidate)) {
                return candidate;
            }
        }
        throw new AssertionError("bounded identifier probe search did not find an unused id");
    }

    /**
     * Reports whether one declaration needs a long-form explanation under the space policy.
     *
     * @param requirement configured policy
     * @param item declaration snapshot
     * @return {@code true} when the code is active, non-bug and selected by the policy
     */
    private static boolean requiresExplanation(@NotNull final ExplanationRequirement requirement,
            @NotNull final CodeData item) {
        if (item.retired() || item.severity() == Severity.BUG || requirement == ExplanationRequirement.NONE) {
            return false;
        }
        return requirement == ExplanationRequirement.ALL
                || item.severity() == Severity.ERROR
                || item.severity() == Severity.WARNING;
    }

    /**
     * Derives the resource path after V1 and V3 have established that the id is safe.
     *
     * @param space owning space
     * @param id accepted id
     * @return relative Markdown resource path
     */
    @NotNull
    private static String explanationPath(@NotNull final CodeSpace space, @NotNull final String id) {
        final String fileName = space.form() == CodeForm.NUMERIC
                ? id
                : id.substring(space.key().length() + 1);
        return "META-INF/aether-nodes/explain/" + space.key() + "/" + fileName + ".md";
    }

    /**
     * Finds the first UTF-16 offset holding a surrogate without its required pair.
     *
     * @param text decoded explanation text
     * @return first invalid offset, or {@code -1} when every surrogate is paired
     */
    private static int unpairedSurrogateOffset(@NotNull final String text) {
        for (int offset = 0; offset < text.length(); offset++) {
            final char unit = text.charAt(offset);
            if (Character.isHighSurrogate(unit)) {
                if (offset + 1 < text.length() && Character.isLowSurrogate(text.charAt(offset + 1))) {
                    offset++;
                } else {
                    return offset;
                }
            } else if (Character.isLowSurrogate(unit)) {
                return offset;
            }
        }
        return -1;
    }

    /**
     * Performs locale-independent forbidden-word matching.
     *
     * @param text summary or template pattern
     * @return {@code true} when lower-cased text contains {@code illegal}
     */
    private static boolean containsIllegal(@NotNull final String text) {
        return text.toLowerCase(Locale.ROOT).contains("illegal");
    }

    /**
     * Retains metadata read once from one declaration for consistent rule evaluation.
     *
     * @param code declaration reference
     * @param id required wire id
     * @param space required owning space
     * @param severity required default severity
     * @param summary possibly broken null summary
     * @param template optional reusable template
     * @param lint optional lint metadata
     * @param retired whether the declaration remains only as a reservation
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record CodeData(@NotNull DiagnosticCode code,
            @NotNull String id,
            @NotNull CodeSpace space,
            @NotNull Severity severity,
            @Nullable String summary,
            @Nullable MessageTemplate template,
            @Nullable LintInfo lint,
            boolean retired) {
    }
}
