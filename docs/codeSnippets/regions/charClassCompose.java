final CharClass sigilStart = CharClass.ASCII_IDENT_START.or(CharClass.of("$"));
final boolean letter = sigilStart.contains('A');
final boolean sigil = sigilStart.contains('$');
final boolean endOfInput = sigilStart.contains(-1);
return List.of(letter, sigil, endOfInput);
