private void binding() {
    final Marker binding = this.open();
    this.bump();
    this.expect(MoteKind.IDENT);
    this.expect(MoteKind.EQ);
    this.expression();
    this.expect(MoteKind.SEMI);
    this.complete(binding, MoteKind.LET_STMT);
}
