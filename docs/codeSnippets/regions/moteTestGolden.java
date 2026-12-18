@TestFactory
@DisplayName("successful programs match their output goldens")
@NotNull
Stream<DynamicNode> matchesGoldenDirectory() {
    final GoldenDirectory programs = GoldenDirectory.of(
                    Path.of("src/test/resources/examples/mote/ok"), ".mote")
            .snapshot("out", input -> snapshot(runBounded(input)))
            .check((name, input) -> parseEveryPrefix(input))
            .errorPredicate(input -> !runBounded(input).succeeded());
    return AetherDynamicTests.golden(programs);
}

@NotNull
static MoteRunner.Outcome runBounded(@NotNull final String input) {
    return assertTimeoutPreemptively(
            Duration.ofSeconds(30L),
            () -> MoteRunner.run("<golden>", input, ExecutionLimits.DEFAULTS));
}

@NotNull
static String snapshot(@NotNull final MoteRunner.Outcome outcome) {
    final String value = outcome.value() == null
            ? "<failed>"
            : MoteInterpreter.show(outcome.value());
    return outcome.output() + "value: " + value + "\n" + outcome.rendered();
}

static void parseEveryPrefix(@NotNull final String input) {
    for (int end = 0; end <= input.length(); end++) {
        final String prefix = input.substring(0, end);
        final SourceMap sources = SourceMap.create(Mote.LANGUAGE.sourceLimits());
        final SourceUnit unit = sources.addRoot(SourceText.of("<prefix>", prefix));
        final Diagnostics diagnostics = Mote.LANGUAGE.newDiagnostics();
        final SyntaxTree tree = MoteChecks.parseAndCheck(unit, diagnostics);
        diagnostics.finish();
        assertEquals(prefix, tree.text());
        Objects.requireNonNull(tree.root());
    }
}
