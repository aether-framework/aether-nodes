final int wrapped = GuestMath.narrowToInt(
        GuestMath.add(Integer.MAX_VALUE, 1L, OverflowPolicy.WRAP), OverflowPolicy.WRAP);
final int saturated = GuestMath.narrowToInt(
        GuestMath.add(Integer.MAX_VALUE, 1L, OverflowPolicy.WRAP), OverflowPolicy.SATURATE);
try {
    GuestMath.narrowToInt(
            GuestMath.add(Integer.MAX_VALUE, 1L, OverflowPolicy.WRAP), OverflowPolicy.TRAP);
    return "unexpected";
} catch (final ArithmeticException exception) {
    return wrapped + " " + saturated + " " + exception.getMessage();
}
