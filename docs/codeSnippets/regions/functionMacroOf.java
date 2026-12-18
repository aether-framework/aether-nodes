final TokenBuffer bodyTokens = Tokenizer.tokenize(
        SourceText.of("<macro>", "left + right"), VOCABULARY, LEXER);
final FunctionMacro add = FunctionMacro.of(
        "ADD", List.of("left", "right"), false,
        TokenSlice.of(bodyTokens, 0, bodyTokens.size() - 1));
return add;
