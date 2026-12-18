void file() {
    while (!this.atEof()) {
        final int mark = this.parser().position();
        if (this.at(LineKind.L_BRACKET)) {
            this.section();
        } else if (this.isEntryAtLineStart()) {
            this.entry();
        } else {
            this.bumpError("expected a section or an entry");
        }
        this.parser().requireAdvanced(mark);
    }
}
