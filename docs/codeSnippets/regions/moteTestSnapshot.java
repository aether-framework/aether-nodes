@Test
@DisplayName("a parser result matches an inline snapshot")
void matchesInlineSnapshot() {
    final LanguageResult<SyntaxTree> result = Mote.parse("answer.mote", "let answer = 6 * 7;");

    Expect.expect("""
            FILE@0..19
              LET_STMT@0..19
                LET@0..3 "let"
                WHITESPACE@3..4 " "
                IDENT@4..10 "answer"
                WHITESPACE@10..11 " "
                EQ@11..12 "="
                WHITESPACE@12..13 " "
                BINARY@13..18
                  LITERAL@13..15
                    INT@13..14 "6"
                    WHITESPACE@14..15 " "
                  STAR@15..16 "*"
                  WHITESPACE@16..17 " "
                  LITERAL@17..18
                    INT@17..18 "7"
                SEMI@18..19 ";"
              EOF@19..19 ""
            """).assertMatches(Dumps.parse(result));
}
