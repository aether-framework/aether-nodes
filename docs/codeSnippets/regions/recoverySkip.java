final ParseResult<Void> result = Parsing.parseTree(
        tokens, kind(RecoveryKind.ROOT), parser -> parser, parser -> {
            try (RecoveryScope ignored = parser.recoverAt(statementEnd)) {
                parser.skipToRecovery("expected statement");
                parser.expect(kind(RecoveryKind.SEMI));
            }
            parser.expect(kind(RecoveryKind.IDENT));
        });
return Objects.requireNonNull(result.events()).dump();
