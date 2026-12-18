final Expectation<String> expectation = checking ? Expectation.check("Int") : Expectation.infer();
final String answer = switch (expectation) {
    case Expectation.Infer<String> ignored -> "infer";
    case Expectation.Check<String>(final String expected) -> "check " + expected;
};
