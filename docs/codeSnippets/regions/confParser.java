void file() {
    while (!this.atEof()) {
        final int mark = this.parser().position();
        if (this.atAny(ITEM_FIRST)) {
            this.item();
        } else {
            this.bumpError("expected a section, an entry or a directive");
        }
        this.parser().requireAdvanced(mark);
    }
}

private void item() {
    final Marker item = this.open();
    if (this.eat(ConfKind.DIRECTIVE)) {
        this.complete(item, ConfKind.DIRECTIVE_LINE);
    } else if (this.eat(ConfKind.L_BRACKET)) {
        this.expect(ConfKind.KEY);
        this.expect(ConfKind.R_BRACKET);
        this.complete(item, ConfKind.HEADER);
    } else {
        this.expect(ConfKind.KEY);
        if (this.expect(ConfKind.EQ)) {
            this.eat(ConfKind.VALUE_TEXT);
        }
        this.complete(item, ConfKind.ENTRY);
    }
}
