void file() {
    while (!this.atEof()) {
        final int mark = this.parser().position();
        if (this.currentIs(MoteKind.R_BRACE)) {
            this.bumpError("unmatched `}`");
        } else {
            this.statement();
        }
        this.parser().requireAdvanced(mark);
    }
}
