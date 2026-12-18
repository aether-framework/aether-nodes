final TokenStream stream = Tokenizer.stream(unit, KINDS.vocabulary(), LEXER, LexOptions.defaults());
final List<String> names = new ArrayList<>();
while (stream.advance()) {
    names.add(stream.kind().name());
}
return names;
