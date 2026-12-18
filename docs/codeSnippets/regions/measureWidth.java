final String text = "key = 中文";
final int columns = TextWidth.displayWidth(text, 0, text.length(), 4);
return Integer.toString(columns);
