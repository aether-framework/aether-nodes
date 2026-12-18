final SourceUnit unit = SourceUnit.standalone(
        SourceText.of("app.conf", "message = first\n  second\nnext = value\n"));
final Diagnostics diagnostics = Diagnostics.create();
final IndentationContinuation continuation = IndentationContinuation.builder()
        .headPredicate((@NotNull final String text, final int start, final int end) -> {
            final int equals = text.indexOf('=', start);
            return equals >= 0 && equals < end;
        })
        .build();
final LogicalLineReader reader = LogicalLineReader.open(
        unit, continuation, LineLimits.defaults(), diagnostics);
final List<String> texts = new ArrayList<>();
while (true) {
    final LogicalLine line = reader.next();
    if (line == null) {
        break;
    }
    texts.add(line.text());
}
// texts -> ["message = first\nsecond", "next = value"]
