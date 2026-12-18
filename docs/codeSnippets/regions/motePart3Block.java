@NotNull
private CompletedMarker block() {
    final Marker block = this.open();
    this.expect(MoteKind.L_BRACE);
    while (!this.atEof() && !this.at(MoteKind.R_BRACE)) {
        final int mark = this.parser().position();
        this.statement();
        this.parser().requireAdvanced(mark);
    }
    this.expect(MoteKind.R_BRACE);
    return this.complete(block, MoteKind.BLOCK);
}
