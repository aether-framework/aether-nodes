final TestNode tests = new TestGroup(
        "assignment expressions",
        URI.create("file:///language/ParserCases.java?line=20"),
        List.of(
                new TestCase(
                        "accepts a simple assignment",
                        URI.create("file:///language/ParserCases.java?line=24"),
                        () -> {
                        }),
                new TestCase(
                        "rejects a missing value",
                        URI.create("file:///language/ParserCases.java?line=31"),
                        () -> {
                        })));
