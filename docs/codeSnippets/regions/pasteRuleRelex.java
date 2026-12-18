final PasteRule paste = PasteRule.relex(LEXER, VOCABULARY);
final SyntaxKind arrow = paste.glue("-", ">");
return arrow == null ? "invalid" : arrow.fixedText();
