final LanguageResult<SyntaxTree> result = TINY.parse("a + ?");
expect("""
        ROOT@0..5
          IDENT@0..1 "a"
          WHITESPACE@1..2 " "
          PLUS@2..3 "+"
          WHITESPACE@3..4 " "
          ERROR@4..5
            UNKNOWN@4..5 "?"
          EOF@5..5 ""
        error[AN0100]@4..5: unexpected character `?`
        error[AN0201]@4..5: stray token
        """).assertMatches(Dumps.parse(result));
