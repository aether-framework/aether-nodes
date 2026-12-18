final StringizeRule strings = StringizeRule.cStyle(
        KindSet.of(KINDS.kind(Kind.STRING)));
final String spelling = strings.stringize(TokenSlice.of(
        Tokenizer.tokenize(SourceText.of("<arg>", "a b"), VOCABULARY, LEXER), 0, 3));
return spelling;
