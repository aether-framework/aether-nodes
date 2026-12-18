@NotNull
List<Layout> file() {
    final List<Layout> layouts = new ArrayList<>();
    while (!this.atEof()) {
        final int mark = this.parser().position();
        if (this.at(STRUCT) || this.at(PACKET)) {
            final Layout layout = this.layout();
            if (layout != null) {
                layouts.add(layout);
            }
        } else {
            this.bumpError("expected `struct` or `packet`");
        }
        this.parser().requireAdvanced(mark);
    }
    return List.copyOf(layouts);
}

@Nullable
private Layout layout() {
    final boolean packet = this.at(PACKET);
    this.bump();
    final Span nameSpan = this.parser().currentSpan();
    final String nameText = this.takeText(IDENT);
    final ParsedId parsedId = packet ? this.packetHeader(nameSpan) : new ParsedId(-1, nameSpan);
    final List<Field> fields = new ArrayList<>();
    if (this.expect(L_BRACE)) {
        try (final var _ = this.recoverAt(this.set(R_BRACE, STRUCT, PACKET))) {
            while (this.at(IDENT)) {
                final Span typeSpan = this.parser().currentSpan();
                final String typeText = this.takeText(IDENT);
                final Span fieldSpan = this.parser().currentSpan();
                final String fieldText = this.takeText(IDENT);
                this.expect(SEMI);
                if (!fieldText.isEmpty()) {
                    fields.add(new Field(Name.of(typeText), typeSpan, Name.of(fieldText), fieldSpan));
                }
            }
        }
        this.expect(R_BRACE);
    }
    if (nameText.isEmpty()) {
        return null;
    }
    return new Layout(
            Name.of(nameText), nameSpan, packet, parsedId.value(), parsedId.span(), List.copyOf(fields));
}
