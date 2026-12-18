@NotNull
static final Language LANGUAGE = Language.builder(
                "packets",
                PacketKind.KINDS,
                RuleLexer.builder(PacketKind.KINDS)
                        .whitespace(CharClass.PATTERN_WHITE_SPACE, WHITESPACE)
                        .lineComment("//", COMMENT)
                        .identifiers(CharClass.ASCII_IDENT_START, CharClass.ASCII_IDENT_PART, IDENT)
                        .number(NumberShape.decimalInteger().withRadixPrefixes(), NUMBER)
                        .punctuation()
                        .build())
        .codes(PacketCodes.class)
        .build();
