final GreenToken token = GreenToken.of(
        NUMBER,
        "42",
        List.of(new GreenTrivia(WHITESPACE, " ")),
        List.of(new GreenTrivia(WHITESPACE, "\n")));
final List<Object> result = List.of(
        token.text(), token.tokenText(), token.textLength(), token.leadingLength());
// [" 42\n", "42", 4, 1]
return result;
