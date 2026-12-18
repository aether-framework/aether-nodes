final Corpus corpus = Corpus.of(
                Path.of("src/test/resources/examples/signatures-corpus/signatures.corpus"))
        .expected(SignaturesGoldenTest::renderKit)
        .errorPredicate(SignaturesGoldenTest::kitHasError);
