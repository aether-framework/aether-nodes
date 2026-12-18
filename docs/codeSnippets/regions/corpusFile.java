final Corpus corpus = Corpus.of(Path.of("src/test/resources/parser/cases.corpus"))
        .expected(input -> parseAndDump(input))
        .check((name, input) -> requireNonEmpty(name, input));
final TestGroup tests = corpus.toTests();
