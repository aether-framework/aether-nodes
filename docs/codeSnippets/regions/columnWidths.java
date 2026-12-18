final String text = "日本";
final int codePoints = ColumnWidth.codePoints().width(text);
final int utf16Units = ColumnWidth.utf16Units().width(text);
final int terminalColumns = ColumnWidth.terminal(4).width(text);
return codePoints + " " + utf16Units + " " + terminalColumns;
