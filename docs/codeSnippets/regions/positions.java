final SourceText text = SourceText.of("input.calc", "1 +\n  * 2");
final int offset = text.asString().indexOf('*');
final LineColumn position = text.lines().lineColumn(offset, ColumnUnit.CODE_POINT);
final String location = text.name() + ":" + (position.line() + 1) + ":" + (position.column() + 1);
// "input.calc:2:3"
return location;
