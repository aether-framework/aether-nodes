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

package de.splatgames.aether.nodes.architecture;

import de.splatgames.aether.nodes.architecture.support.CompiledClasses;
import de.splatgames.aether.nodes.architecture.support.Findings;
import de.splatgames.aether.nodes.architecture.support.Repository;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies completeness and content floors for framework diagnostic explanations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExplanationCompletenessTest {

    /**
     * File name accepted below a framework explanation directory.
     */
    private static final Pattern EXPLANATION_FILE = Pattern.compile("(AN\\d{4})\\.md");

    /**
     * Words counted in explanation prose.
     */
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}]+(?:['’-][\\p{L}\\p{N}]+)*");

    /**
     * Sentence-ending punctuation followed by a boundary.
     */
    private static final Pattern SENTENCE_END = Pattern.compile("[.!?](?=\\s|$)");

    /**
     * ASCII words eligible for a summary-to-first-paragraph match.
     */
    private static final Pattern CONTENT_WORD = Pattern.compile("[a-z]+");

    /**
     * Placeholder text forbidden in every explanation.
     */
    private static final Pattern PLACEHOLDER = Pattern.compile(
            "\\b(?:TODO|TBD|FIXME|placeholder|lorem|XXX)\\b|to\\s+be\\s+written|coming\\s+soon|"
                    + "not\\s+available\\s+yet|(?m)^\\.\\.\\.$",
            Pattern.CASE_INSENSITIVE);

    /**
     * Whitespace collapsed before comparing explanation bodies.
     */
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    /**
     * Repository-relative path of the ratcheting content baseline.
     */
    private static final String BASELINE_PATH =
            "aether-nodes-architecture-tests/src/test/resources/explanations/below-standard.txt";

    /**
     * Largest permitted number of baseline entries.
     */
    private static final int MAXIMUM_BASELINE_IDS = 154;

    /**
     * Ids present when the ratcheting content baseline was introduced.
     */
    private static final Set<String> FROZEN_BASELINE_IDS = Set.of(
            "AN0020",
            "AN0021",
            "AN0023",
            "AN0024",
            "AN0100",
            "AN0101",
            "AN0102",
            "AN0103",
            "AN0104",
            "AN0105",
            "AN0106",
            "AN0107",
            "AN0109",
            "AN0110",
            "AN0111",
            "AN0112",
            "AN0203",
            "AN0204",
            "AN0206",
            "AN0400",
            "AN0401",
            "AN0424",
            "AN0432",
            "AN0433",
            "AN0434",
            "AN0435",
            "AN0441",
            "AN0442",
            "AN0444",
            "AN0446",
            "AN0447",
            "AN0451",
            "AN0452",
            "AN0453",
            "AN0460",
            "AN0463",
            "AN0465",
            "AN0467",
            "AN0469",
            "AN0480",
            "AN0650",
            "AN0651",
            "AN0652",
            "AN0653",
            "AN0654",
            "AN0655",
            "AN0656",
            "AN0657",
            "AN0658",
            "AN0659",
            "AN0784",
            "AN0786",
            "AN0800",
            "AN0801",
            "AN0802",
            "AN0803",
            "AN0804",
            "AN0805",
            "AN0806",
            "AN0807",
            "AN0808",
            "AN0809",
            "AN0810",
            "AN0811",
            "AN0812",
            "AN0820",
            "AN0821",
            "AN0822",
            "AN0823",
            "AN0824",
            "AN0825",
            "AN0826",
            "AN0827",
            "AN0828",
            "AN0829",
            "AN0835",
            "AN0838",
            "AN0839",
            "AN0853",
            "AN0859",
            "AN0860",
            "AN0861",
            "AN0862",
            "AN0875",
            "AN0876",
            "AN0877",
            "AN0890",
            "AN0891",
            "AN0892",
            "AN0893",
            "AN0894",
            "AN0920",
            "AN0921",
            "AN0922",
            "AN0923",
            "AN0924",
            "AN0925",
            "AN0928",
            "AN0929",
            "AN1000",
            "AN1001",
            "AN1002",
            "AN1003",
            "AN1005",
            "AN1006",
            "AN1007",
            "AN1008",
            "AN1009",
            "AN1010",
            "AN1011",
            "AN1012",
            "AN1013",
            "AN1020",
            "AN1021",
            "AN1022",
            "AN1023",
            "AN1024",
            "AN1025",
            "AN1026",
            "AN1027",
            "AN1028",
            "AN1029",
            "AN1040",
            "AN1041",
            "AN1042",
            "AN1043",
            "AN1044",
            "AN1046",
            "AN1047",
            "AN1063",
            "AN1075",
            "AN1076",
            "AN1077",
            "AN1078",
            "AN1079",
            "AN1080",
            "AN1081",
            "AN1082",
            "AN1083",
            "AN1084",
            "AN1085",
            "AN1086",
            "AN1087",
            "AN1088",
            "AN1089",
            "AN1090",
            "AN1091",
            "AN1092",
            "AN1093",
            "AN1094",
            "AN1096",
            "AN1097",
            "AN1098",
            "AN1099");

    @Test
    @DisplayName("framework explanations match their severities and meet the content floor")
    void explanationsAreCompleteAndWellFormed() throws IOException {
        final Repository repository = Repository.current();
        final Findings findings = Findings.create();
        final Map<String, DiagnosticCode> codes = declaredCodes();
        final Map<String, Path> resources = explanationFiles(repository, findings);
        final Path baselineFile = repository.root().resolve(BASELINE_PATH);
        final List<String> baseline = Files.readAllLines(baselineFile, StandardCharsets.UTF_8);
        final Set<String> baselineIds = new LinkedHashSet<>(baseline);
        final Map<String, Severity> severities = new TreeMap<>();
        for (final Map.Entry<String, DiagnosticCode> entry : codes.entrySet()) {
            severities.put(entry.getKey(), entry.getValue().defaultSeverity());
        }
        for (final String violation : baselineViolations(
                baseline, codes.keySet(), resources.keySet(), severities)) {
            findings.add(BASELINE_PATH, 0, violation);
        }

        final Map<String, String> texts = new TreeMap<>();
        for (final Map.Entry<String, DiagnosticCode> entry : codes.entrySet()) {
            final String id = entry.getKey();
            final DiagnosticCode code = entry.getValue();
            final Path resource = resources.get(id);
            if (!code.retired() && requiresExplanation(code.defaultSeverity()) && resource == null) {
                findings.add(resourcePath(id), 0,
                        id + " is an active " + code.defaultSeverity() + " code without an explanation");
            }
            if (code.defaultSeverity() == Severity.BUG && resource != null) {
                findings.add(repository.relative(resource), 0, id + " is a BUG code and must not have an explanation");
            }
            if (resource == null) {
                continue;
            }
            final String text = Files.readString(resource, StandardCharsets.UTF_8);
            texts.put(id, text);
            for (final String violation : contentViolations(id, code.summary(), text, baselineIds.contains(id))) {
                findings.add(repository.relative(resource), 0, violation);
            }
        }
        for (final Map.Entry<String, Path> entry : resources.entrySet()) {
            if (!codes.containsKey(entry.getKey())) {
                findings.add(repository.relative(entry.getValue()), 0,
                        "no framework code declares " + entry.getKey());
            }
        }
        for (final String violation : duplicateBodyViolations(texts)) {
            findings.add(resourcePath(violation.substring(0, 6)), 0, violation);
        }

        assertThat(findings.list()).as("framework diagnostic explanations").isEmpty();
    }

    /**
     * Returns every discovered framework code keyed by id.
     *
     * @return immutable id-to-code map in id order
     */
    @NotNull
    private static @Unmodifiable Map<String, DiagnosticCode> declaredCodes() {
        final Map<String, DiagnosticCode> result = new TreeMap<>();
        for (final DiagnosticCode code : DiagnosticCodeRegistryTest.liveFrameworkCodes()) {
            result.putIfAbsent(code.id(), code);
        }
        return Collections.unmodifiableMap(result);
    }

    /**
     * Finds every explanation file in published module resources.
     *
     * @param repository repository to inspect
     * @param findings destination for malformed names and duplicate ids
     * @return immutable id-to-file map
     */
    @NotNull
    private static @Unmodifiable Map<String, Path> explanationFiles(@NotNull final Repository repository,
            @NotNull final Findings findings) {
        final Map<String, Path> result = new LinkedHashMap<>();
        for (final String module : CompiledClasses.scannedModules(repository)) {
            final Path root = repository.moduleDirectory(module)
                    .resolve("src/main/resources/META-INF/aether-nodes/explain/AN");
            for (final Path file : repository.walk(root, (final Path candidate) -> true)) {
                final Matcher matcher = EXPLANATION_FILE.matcher(file.getFileName().toString());
                if (!matcher.matches()) {
                    findings.add(repository.relative(file), 0,
                            "a framework explanation file is named ANnnnn.md");
                    continue;
                }
                final String id = matcher.group(1);
                final Path previous = result.putIfAbsent(id, file);
                if (previous != null) {
                    findings.add(repository.relative(file), 0,
                            id + " already has an explanation at " + repository.relative(previous));
                }
            }
        }
        return Map.copyOf(result);
    }

    /**
     * Decides whether a diagnostic severity requires an explanation.
     *
     * @param severity diagnostic default severity
     * @return {@code true} for errors, warnings and information diagnostics
     */
    private static boolean requiresExplanation(@NotNull final Severity severity) {
        return severity == Severity.ERROR || severity == Severity.WARNING || severity == Severity.INFO;
    }

    /**
     * Returns content findings for one explanation.
     *
     * <p>Baseline entries retain the universal floor but suppress the stricter prose checks until improved. An entry
     * that reaches the stricter standard becomes a finding so the baseline can only shrink.
     *
     * @param id diagnostic id expected in the heading
     * @param summary diagnostic summary matched against the first paragraph
     * @param text complete UTF-8 resource text
     * @param onBaseline whether the id is on the ratcheting baseline
     * @return immutable findings without file locations
     */
    @NotNull
    static @Unmodifiable List<String> contentViolations(@NotNull final String id,
                                                        @NotNull final String summary,
                                                        @NotNull final String text,
                                                        final boolean onBaseline) {
        final List<String> findings = new ArrayList<>();
        final String[] lines = text.split("\\n", -1);
        if (text.isEmpty()) {
            findings.add("the explanation is empty");
            return List.copyOf(findings);
        }
        if (text.charAt(0) == 0xFEFF) {
            findings.add("the explanation starts with a byte-order mark");
        }
        if (!lines[0].equals("# " + id)) {
            findings.add("the first line must be # " + id);
        }
        if (lines.length < 2 || !lines[1].isEmpty()) {
            findings.add("the heading must be followed by a blank line");
        }
        if (!text.endsWith("\n") || text.endsWith("\n\n")) {
            findings.add("the explanation must end with exactly one line feed");
        }
        if (text.indexOf('\r') >= 0) {
            findings.add("the explanation contains a carriage return");
        }
        if (text.indexOf('\t') >= 0) {
            findings.add("the explanation contains a tab");
        }
        for (int index = 0; index < lines.length; index++) {
            if (lines[index].endsWith(" ")) {
                findings.add("line " + (index + 1) + " has trailing spaces");
            }
        }
        final String body = body(text);
        if (body.isEmpty()) {
            findings.add("the explanation body is empty");
        }
        if (PLACEHOLDER.matcher(text).find()) {
            findings.add("the explanation contains placeholder text");
        }

        final Prose prose = prose(text);
        final int words = count(WORD, prose.text());
        final int sentences = count(SENTENCE_END, prose.text());
        if (words < 15) {
            findings.add("the prose must contain at least 15 words (found " + words + ")");
        }
        if (sentences < 1) {
            findings.add("the prose must contain a complete sentence");
        }

        final List<String> strict = new ArrayList<>();
        if (words < 40 || words > 300) {
            strict.add("the prose must contain 40 to 300 words (found " + words + ")");
        }
        if (sentences < 3) {
            strict.add("the prose must contain at least three sentences (found " + sentences + ")");
        }
        if (prose.paragraphs() < 2) {
            strict.add("the prose must contain at least two paragraphs (found " + prose.paragraphs() + ")");
        }
        final int firstWords = count(WORD, prose.firstParagraph());
        if (firstWords < 8) {
            strict.add("the first paragraph must contain at least eight words (found " + firstWords + ")");
        }
        if (!sharesContentWord(summary, prose.firstParagraph())) {
            strict.add("the first paragraph must share a content word with the diagnostic summary");
        }
        for (final String line : lines) {
            if (line.startsWith("## ")) {
                strict.add("the explanation must use the plain shape without level-two headings");
                break;
            }
        }
        if (onBaseline) {
            if (strict.isEmpty()) {
                findings.add(id + " meets the current standard; remove it from the baseline");
            }
        } else {
            findings.addAll(strict);
        }
        return List.copyOf(findings);
    }

    /**
     * Extracts prose outside headings and fenced blocks while retaining paragraph boundaries.
     *
     * @param text complete explanation text
     * @return extracted prose and paragraph facts
     */
    @NotNull
    private static Prose prose(@NotNull final String text) {
        final List<String> paragraphs = new ArrayList<>();
        final StringBuilder paragraph = new StringBuilder();
        boolean fenced = false;
        for (final String line : text.split("\\n", -1)) {
            if (line.startsWith("```")) {
                finishParagraph(paragraphs, paragraph);
                fenced = !fenced;
            } else if (!fenced && line.startsWith("#")) {
                finishParagraph(paragraphs, paragraph);
            } else if (!fenced && line.isBlank()) {
                finishParagraph(paragraphs, paragraph);
            } else if (!fenced) {
                if (!paragraph.isEmpty()) {
                    paragraph.append(' ');
                }
                paragraph.append(line);
            }
        }
        finishParagraph(paragraphs, paragraph);
        final String first = paragraphs.isEmpty() ? "" : paragraphs.getFirst();
        return new Prose(String.join("\n\n", paragraphs), paragraphs.size(), first);
    }

    /**
     * Moves a completed prose paragraph into the destination.
     *
     * @param paragraphs collected paragraph texts
     * @param paragraph current mutable paragraph
     */
    private static void finishParagraph(@NotNull final List<String> paragraphs,
                                        @NotNull final StringBuilder paragraph) {
        if (!paragraph.isEmpty()) {
            paragraphs.add(paragraph.toString());
            paragraph.setLength(0);
        }
    }

    /**
     * Counts matches of one pattern in text.
     *
     * @param pattern pattern to count
     * @param text text to inspect
     * @return number of non-overlapping matches
     */
    private static int count(@NotNull final Pattern pattern, @NotNull final String text) {
        int result = 0;
        final Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            result++;
        }
        return result;
    }

    /**
     * Tests whether the first paragraph reflects at least one substantive summary word.
     *
     * @param summary diagnostic summary
     * @param paragraph first prose paragraph
     * @return {@code true} when a word of at least four letters shares its first five letters
     */
    private static boolean sharesContentWord(@NotNull final String summary, @NotNull final String paragraph) {
        final Set<String> summaryWords = contentWords(summary);
        summaryWords.retainAll(contentWords(paragraph));
        return !summaryWords.isEmpty();
    }

    /**
     * Extracts lower-case ASCII content-word prefixes.
     *
     * @param text text to inspect
     * @return mutable set of four-or-more-letter words shortened to five letters
     */
    @NotNull
    private static Set<String> contentWords(@NotNull final String text) {
        final Set<String> words = new HashSet<>();
        final Matcher matcher = CONTENT_WORD.matcher(text.toLowerCase(Locale.ROOT));
        while (matcher.find()) {
            final String word = matcher.group();
            if (word.length() >= 4) {
                words.add(word.substring(0, Math.min(5, word.length())));
            }
        }
        return words;
    }

    /**
     * Returns the resource body without its first heading line or surrounding white space.
     *
     * @param text complete explanation text
     * @return normalized body used for empty and duplicate checks
     */
    @NotNull
    private static String body(@NotNull final String text) {
        final int newline = text.indexOf('\n');
        return newline < 0 ? "" : text.substring(newline + 1).strip();
    }

    /**
     * Finds resources whose bodies differ only by insignificant whitespace or letter case.
     *
     * @param texts explanation text keyed by id
     * @return immutable duplicate-body findings in id order
     */
    @NotNull
    static @Unmodifiable List<String> duplicateBodyViolations(@NotNull final Map<String, String> texts) {
        final Map<String, String> firstByBody = new LinkedHashMap<>();
        final List<String> findings = new ArrayList<>();
        for (final Map.Entry<String, String> entry : new TreeMap<>(texts).entrySet()) {
            final String first = firstByBody.putIfAbsent(normalizedBody(entry.getValue()), entry.getKey());
            if (first != null) {
                findings.add(entry.getKey() + " has a near-duplicate explanation body as " + first);
            }
        }
        return List.copyOf(findings);
    }

    /**
     * Normalizes a body for duplicate detection without changing its substantive text.
     *
     * @param text complete explanation text
     * @return whitespace-collapsed, case-insensitive body
     */
    @NotNull
    private static String normalizedBody(@NotNull final String text) {
        return WHITESPACE.matcher(body(text).toLowerCase(Locale.ROOT)).replaceAll(" ");
    }

    /**
     * Finds malformed or stale entries in the ratcheting baseline.
     *
     * @param baseline ids in file order
     * @param declared declared framework ids
     * @param resources ids with an explanation resource
     * @param severities default severities keyed by id
     * @return immutable baseline findings
     */
    @NotNull
    static @Unmodifiable List<String> baselineViolations(@NotNull final List<String> baseline,
                                                         @NotNull final Set<String> declared,
                                                         @NotNull final Set<String> resources,
                                                         @NotNull final Map<String, Severity> severities) {
        final List<String> findings = new ArrayList<>();
        if (baseline.size() > MAXIMUM_BASELINE_IDS) {
            findings.add("the baseline may contain at most " + MAXIMUM_BASELINE_IDS + " ids (found "
                    + baseline.size() + ")");
        }
        final List<String> normalized = baseline.stream().distinct().sorted().toList();
        if (!baseline.equals(normalized)) {
            findings.add("baseline ids must be unique and sorted");
        }
        for (final String id : baseline) {
            if (!EXPLANATION_FILE.matcher(id + ".md").matches()) {
                findings.add("invalid baseline id " + id);
            } else if (!declared.contains(id)) {
                findings.add(id + " is not a declared framework code; remove it from the baseline");
            } else if (!resources.contains(id)) {
                findings.add(id + " has no explanation resource; remove it from the baseline");
            } else if (severities.get(id) == Severity.BUG || severities.get(id) == Severity.INFO) {
                findings.add(id + " is a " + severities.get(id) + " code and may not be on the baseline");
            }
            if (!FROZEN_BASELINE_IDS.contains(id)) {
                findings.add(id + " was not in the frozen baseline");
            }
        }
        return List.copyOf(findings);
    }

    /**
     * Renders the conventional class-path resource location for an id.
     *
     * @param id framework diagnostic id
     * @return stable resource location for an unlocated finding
     */
    @NotNull
    private static String resourcePath(@NotNull final String id) {
        return "META-INF/aether-nodes/explain/AN/" + id + ".md";
    }

    /**
     * Supplies one strict explanation used by checker self-tests.
     *
     * @return complete well-formed explanation text
     */
    @NotNull
    private static String acceptedText() {
        return """
                # AN0001

                A source failed because its configured location could not be read. The failure prevents the requested
                source text from entering the compilation.

                The diagnostic identifies the unavailable source and preserves the reported reason. Check the source
                location and permissions, then run the operation again.
                """;
    }

    /**
     * Carries extracted prose facts.
     *
     * @param text prose joined with blank lines between paragraphs
     * @param paragraphs number of prose paragraphs
     * @param firstParagraph first prose paragraph, or the empty string
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Prose(@NotNull String text, int paragraphs, @NotNull String firstParagraph) {
    }

    /**
     * Verifies the pure explanation-content checkers.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    class CheckerItself {

        @Test
        @DisplayName("rejects a heading-only explanation")
        void rejectsHeadingOnlyExplanation() {
            assertThat(contentViolations("AN0001", "source failed", "# AN0001\n", false))
                    .contains("the explanation body is empty");
        }

        @Test
        @DisplayName("rejects a body containing only the diagnostic summary")
        void rejectsSummaryOnlyBody() {
            final String text = "# AN0001\n\nA source failed.\n";

            assertThat(contentViolations("AN0001", "source failed", text, false))
                    .contains("the prose must contain at least 15 words (found 3)");
        }

        @Test
        @DisplayName("rejects placeholder text")
        void rejectsPlaceholderText() {
            final String text = acceptedText().replace("Check the source", "TODO: check the source");

            assertThat(contentViolations("AN0001", "source failed", text, false))
                    .contains("the explanation contains placeholder text");
        }

        @Test
        @DisplayName("rejects expanded placeholder phrases")
        void rejectsExpandedPlaceholderPhrases() {
            for (final String placeholder : List.of("to be written", "coming soon", "not available yet", "XXX")) {
                final String text = acceptedText().replace("Check the source", placeholder + "; check the source");

                assertThat(contentViolations("AN0001", "source failed", text, false))
                        .contains("the explanation contains placeholder text");
            }
            final String ellipsis = acceptedText().replace("\n\nThe diagnostic", "\n\n...\n\nThe diagnostic");

            assertThat(contentViolations("AN0001", "source failed", ellipsis, false))
                    .contains("the explanation contains placeholder text");
        }

        @Test
        @DisplayName("accepts a complete plain explanation")
        void acceptsCompleteExplanation() {
            assertThat(contentViolations("AN0001", "source failed", acceptedText(), false)).isEmpty();
        }

        @Test
        @DisplayName("requires a passing id to leave the baseline")
        void passingBaselineEntryMustBeRemoved() {
            assertThat(contentViolations("AN0001", "source failed", acceptedText(), true))
                    .containsExactly("AN0001 meets the current standard; remove it from the baseline");
        }

        @Test
        @DisplayName("allows an existing short explanation only on the baseline")
        void baselineRetainsShortExistingExplanation() {
            final String text = """
                    # AN0001

                    A source failed because its location was unavailable, so no source text entered the requested
                    compilation operation.
                    """;

            assertThat(contentViolations("AN0001", "source failed", text, true)).isEmpty();
            assertThat(contentViolations("AN0001", "source failed", text, false))
                    .contains("the prose must contain 40 to 300 words (found 17)");
        }

        @Test
        @DisplayName("requires the first paragraph to reflect the diagnostic summary")
        void firstParagraphSharesSummaryContent() {
            assertThat(contentViolations("AN0001", "network unavailable", acceptedText(), false))
                    .contains("the first paragraph must share a content word with the diagnostic summary");
        }

        @Test
        @DisplayName("rejects identical explanation bodies")
        void rejectsDuplicateBodies() {
            assertThat(duplicateBodyViolations(Map.of(
                    "AN0001", acceptedText(),
                    "AN0002", acceptedText().replace("# AN0001", "# AN0002"))))
                    .containsExactly("AN0002 has a near-duplicate explanation body as AN0001");
        }

        @Test
        @DisplayName("rejects explanation bodies differing only by case and whitespace")
        void rejectsNearDuplicateBodies() {
            final String variant = acceptedText()
                    .replace("# AN0001", "# AN0002")
                    .toUpperCase(Locale.ROOT);

            assertThat(duplicateBodyViolations(Map.of("AN0001", acceptedText(), "AN0002", variant)))
                    .containsExactly("AN0002 has a near-duplicate explanation body as AN0001");
        }

        @Test
        @DisplayName("rejects a baseline id that is not declared")
        void rejectsUndeclaredBaselineId() {
            assertThat(baselineViolations(
                    List.of("AN0002"), Set.of("AN0001"), Set.of("AN0001"),
                    Map.of("AN0001", Severity.ERROR)))
                    .containsExactly(
                            "AN0002 is not a declared framework code; remove it from the baseline",
                            "AN0002 was not in the frozen baseline");
        }

        @Test
        @DisplayName("rejects an id added after the baseline was frozen")
        void rejectsNewFrozenBaselineId() {
            assertThat(baselineViolations(
                    List.of("AN0999"), Set.of("AN0999"), Set.of("AN0999"),
                    Map.of("AN0999", Severity.ERROR)))
                    .containsExactly("AN0999 was not in the frozen baseline");
        }

        @Test
        @DisplayName("rejects a baseline above its frozen maximum")
        void rejectsOversizedBaseline() {
            assertThat(baselineViolations(
                    Collections.nCopies(155, "AN0020"), Set.of("AN0020"), Set.of("AN0020"),
                    Map.of("AN0020", Severity.ERROR)))
                    .contains("the baseline may contain at most 154 ids (found 155)");
        }
    }
}
