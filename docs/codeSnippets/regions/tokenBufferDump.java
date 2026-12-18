final TokenBuffer tokens = tinyBuffer();
final String dump = tokens.dump();
return List.of(dump, "IDENT@1..2 \"x\" [JOINT_WITH_NEXT]\nEOF@2..2 \"\"\n".equals(dump));
