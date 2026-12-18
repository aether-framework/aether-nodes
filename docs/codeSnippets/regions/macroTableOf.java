final TokenBuffer bodyTokens = Tokenizer.tokenize(
        SourceText.of("<macro>", "42"), VOCABULARY, LEXER);
final ObjectMacro answer = ObjectMacro.of(
        "ANSWER", TokenSlice.of(bodyTokens, 0, bodyTokens.size() - 1));
final MacroTable predefined = MacroTable.of(List.of(answer));
return predefined;
