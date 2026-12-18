final GoldenDirectory cases = GoldenDirectory.of(Path.of("src/test/resources/parser"), ".tiny")
        .snapshot("tree", input -> parseAndDump(input))
        .check((name, input) -> requireNonEmpty(name, input));
final Stream<DynamicNode> tests = AetherDynamicTests.golden(cases);
