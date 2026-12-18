final String literal = "123_456_789_012_345_678_901";
final BigIntegerResult result = IntegerLiterals.parseBig(
        literal, 0, literal.length(), 10, '_', 64);
final BigInteger value = switch (result) {
    case BigIntegerResult.Value(final BigInteger decoded) -> decoded;
    case BigIntegerResult.Overflow(final int offset) ->
            throw new IllegalStateException("digit limit exceeded at " + offset);
    case BigIntegerResult.Malformed(final int offset, final IntegerResult.Problem problem) ->
            throw new IllegalStateException("malformed integer at " + offset + ": " + problem);
};
// 123456789012345678901
return value;
