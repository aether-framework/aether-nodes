final String digits = "9223372036854775808";
final IntegerResult result = IntegerLiterals.parseLong(
        digits, 0, digits.length(), 10, -1, true);
final long bits = switch (result) {
    case IntegerResult.Value(final long value) -> value;
    case IntegerResult.Overflow(final int offset) ->
            throw new IllegalStateException("integer overflow at " + offset);
    case IntegerResult.Malformed(final int offset, final IntegerResult.Problem problem) ->
            throw new IllegalStateException("malformed integer at " + offset + ": " + problem);
};
if (Long.compareUnsigned(bits, Long.MIN_VALUE) <= 0) {
    return -bits;
}
throw new IllegalStateException("magnitude is too large to negate");
