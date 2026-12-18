final FragmentVocabulary vocabulary = FragmentVocabulary.of(List.of("+", "let", "x"));
final long seed = Seed.forTest("PropertySnippets.seededEdits");
final Invariant<IncrementalCase> invariant = Invariants.incrementalEqualsFull(
        DumpSnippets::parseTiny,
        (tree, testCase) -> DumpSnippets.parseTiny(testCase.after()),
        result -> Dumps.tree(Objects.requireNonNull(result.value(), "tree")));
try (Stream<IncrementalCase> cases = EditGenerator.of(vocabulary, seed).cases("a + ?", 8)) {
    cases.forEach(testCase -> FuzzChecks.check(
            testCase.after(),
            List.of(input -> invariant.check(testCase)),
            seed));
}
