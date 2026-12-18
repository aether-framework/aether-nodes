// The kit classifies files; trailing-comma.sig deliberately records a combinator error under ok.
final GoldenDirectory directory = GoldenDirectory.of(
                Path.of("src/test/resources/examples/signatures"), ".sig")
        .snapshot("hand", input -> renderParse(SigParser.tryParse(input)))
        .snapshot("combinator", input -> renderParse(SigGrammar.tryParse(input)))
        .snapshot("kit", SignaturesGoldenTest::renderKit)
        .check((name, input) -> parseEveryPrefix(input))
        .errorPredicate(SignaturesGoldenTest::kitHasError);
