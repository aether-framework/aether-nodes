private int packetId() {
    if (!this.at(NUMBER)) {
        this.parser().errorExpected();
        return -1;
    }
    final Span span = this.parser().currentSpan();
    final String text = this.takeText(NUMBER);
    final int radix = radix(text);
    final int start = radix == 10 ? 0 : 2;
    return switch (IntegerLiterals.parseLong(text, start, text.length(), radix, -1, false)) {
        case IntegerResult.Value(final long bits) when bits <= Integer.MAX_VALUE -> (int) bits;
        case IntegerResult.Value(_), IntegerResult.Overflow(_) -> {
            this.report(PacketCodes.PACKET_ID_RANGE, PacketCodes.PACKET_ID_RANGE.message(), span);
            yield -1;
        }
        case IntegerResult.Malformed(_, _) -> -1;
    };
}
