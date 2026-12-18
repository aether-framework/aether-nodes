final String literal = "0xFF_FF";
final IntegerResult result = IntegerLiterals.parseLong(
        literal, 2, literal.length(), 16, '_', false);
final long value = switch (result) {
    case IntegerResult.Value(final long bits) -> bits;
    case IntegerResult.Overflow(final int offset) ->
            throw new IllegalStateException("integer overflow at " + offset);
    case IntegerResult.Malformed(final int offset, final IntegerResult.Problem problem) ->
            throw new IllegalStateException("malformed integer at " + offset + ": " + problem);
};
// 65535
return value;
