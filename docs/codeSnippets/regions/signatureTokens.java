final TokenBuffer tokens = SignatureLexer.tokenize(
        SourceText.of("<signature>", "void foo(String s, int[] a)"));
final String firstLine = tokens.dump().lines().findFirst().orElseThrow();
// firstLine -> VOID@0..4 "void" [AT_LINE_START]
