final SourceUnit unit = SourceUnit.standalone(SourceText.of("value.conf", "a\\\nb"));
final Diagnostics diagnostics = Diagnostics.create();
final LogicalLineReader reader = LogicalLineReader.open(
        unit, Continuation.backslash(), LineLimits.defaults(), diagnostics);
final LogicalLine line = reader.next();
final TextRange first = line.piece(0);
final TextRange second = line.piece(1);
final Span whole = line.toSourceSpan(0, line.length());
// line.text()                  -> "ab"
// first.start(), first.end()   -> 0, 1
// second.start(), second.end() -> 3, 4
// whole.start(), whole.end()   -> 0, 4
