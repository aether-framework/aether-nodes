@Test
@DisplayName("lossless, range and totality invariants hold for representative text")
void checksInvariants() {
    final List<String> inputs = List.of(
            "let answer = 6 * 7; answer",
            "fn broken(value Int) { value + }",
            "print(\"hello\", true);");
    for (final String input : inputs) {
        FuzzChecks.check(input, List.of(
                Invariants.lossless(MoteTutorialTest::parseTree),
                Invariants.rangeConsistency(MoteTutorialTest::parseTree),
                Invariants.total(text -> MoteRunner.run(
                        "invariant.mote",
                        text,
                        ExecutionLimits.RESTRICTIVE.withMaxSteps(10_000L)))));
    }
}

@NotNull
private static SyntaxTree parseTree(@NotNull final String input) {
    return Objects.requireNonNull(Mote.parse("invariant.mote", input).value());
}
