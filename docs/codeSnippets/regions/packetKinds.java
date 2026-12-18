STRUCT(KindSpec.keyword("struct")),

PACKET(KindSpec.keyword("packet")),

IDENT(KindSpec.token().withDisplay("identifier")),

NUMBER(KindSpec.token().withDisplay("number")),

L_BRACE(KindSpec.fixed("{")),

R_BRACE(KindSpec.fixed("}")),

SEMI(KindSpec.fixed(";")),

EQ(KindSpec.fixed("=")),

WHITESPACE(KindSpec.trivia()),

COMMENT(KindSpec.comment()),

UNKNOWN(KindSpec.errorToken()),

EOF(KindSpec.eof()),

ERROR(KindSpec.errorNode());
