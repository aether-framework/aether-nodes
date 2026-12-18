final String literal = "1_234.5e-1";
final FloatResult result = FloatLiterals.parseDouble(literal, 0, literal.length(), '_', false);
final double value = switch (result) {
    case FloatResult.Value(final double decoded) -> decoded;
    case FloatResult.OutOfRange(final boolean tooLarge, final int offset) ->
            throw new IllegalStateException("floating-point range failure at " + offset
                    + ": " + tooLarge);
    case FloatResult.Malformed(final int offset, final FloatResult.Problem problem) ->
            throw new IllegalStateException("malformed floating point at " + offset
                    + ": " + problem);
};
return value;
