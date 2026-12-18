final SourceText text = SourceText.of("emoji.txt", "a\uD83D\uDE00b");
final LineMap lines = text.lines();
final int offset = text.length();
final int[] columns = {
        lines.column(offset, ColumnUnit.UTF16),
        lines.column(offset, ColumnUnit.CODE_POINT),
        lines.column(offset, ColumnUnit.UTF8),
        lines.column(offset, ColumnUnit.GRAPHEME)
};
// {4, 3, 6, 3}
return columns;
