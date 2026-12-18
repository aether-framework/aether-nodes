final TokenBuffer tokens = Tokenizer.tokenize(
        SourceText.of("macro.c", "alpha + beta"), VOCABULARY, LEXER);
final TokenSlice operands = TokenSlice.of(tokens, 0, tokens.size() - 1);
return operands.text();
