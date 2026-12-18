private void entry() {
    final Marker entry = this.open();
    if (this.at(LineKind.KEY)) {
        final boolean lineStart = (this.parser().currentFlags() & TokenFlags.AT_LINE_START) != 0;
        final Token keyToken = this.take(LineKind.KEY);
        final String key = this.parser().tokens().text(keyToken.index());
        if (!lineStart) {
            this.reportAt(
                    LineCodes.ENTRY_NOT_AT_LINE_START,
                    LineCodes.ENTRY_NOT_AT_LINE_START.message(Arg.code("key", key)),
                    keyToken);
        }
        if (!this.keys.add(key)) {
            this.reportAt(
                    LineCodes.DUPLICATE_KEY,
                    LineCodes.DUPLICATE_KEY.message(Arg.code("key", key)),
                    keyToken);
        }
    } else {
        this.expect(LineKind.KEY);
    }
    if (this.expect(LineKind.EQ)) {
        this.value();
    }
    this.complete(entry, LineKind.ENTRY);
}
