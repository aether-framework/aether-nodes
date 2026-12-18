@NotNull
private static final KindSet STATEMENT_END = MoteKind.KINDS.setOf(
        MoteKind.SEMI, MoteKind.R_BRACE, MoteKind.LET, MoteKind.VAR, MoteKind.FN);

@NotNull
private static final KindSet EXPRESSION_FIRST = MoteKind.KINDS.setOf(
        MoteKind.INT, MoteKind.STRING, MoteKind.TRUE, MoteKind.FALSE, MoteKind.IDENT,
        MoteKind.L_PAREN, MoteKind.L_BRACE, MoteKind.IF, MoteKind.WHILE,
        MoteKind.MINUS, MoteKind.BANG);

private void statement() {
    try (final RecoveryScope _ = this.recoverAt(STATEMENT_END)) {
        this.statementBody();
    }
}
