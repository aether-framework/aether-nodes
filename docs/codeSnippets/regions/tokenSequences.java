final FragmentVocabulary vocabulary = FragmentVocabulary.of(List.of("+", "let", "x"));
final long seed = Seed.forTest("PropertySnippets.tokenSequences");
final TokenSequenceGenerator generator = TokenSequenceGenerator.of(vocabulary, seed);
final List<Invariant<String>> invariants = List.of(
        Invariants.lossless(text -> DumpSnippets.parseTiny(text).value()),
        Invariants.rangeConsistency(text -> DumpSnippets.parseTiny(text).value()),
        Invariants.total(DumpSnippets::parseTiny));
for (int index = 0; index < 8; index++) {
    FuzzChecks.check(generator.next(12), invariants, seed);
}
