final PositionConverter positions = PositionConverter.of(SourceText.of("example", "a𐐀b"));
final int offset = positions.toOffset(new LspPosition(0, 2));
final LspPosition position = positions.toPosition(3);
return offset + ":" + position.line() + ":" + position.character();
