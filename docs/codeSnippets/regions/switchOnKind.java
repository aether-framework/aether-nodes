final CalcKind constant = CalcKind.KINDS.constant(kind);
if (constant == null) {
    return "foreign";
}
return switch (constant) {
    case PLUS, MINUS, STAR -> "operator";
    default -> "other";
};
// PLUS, MINUS and STAR produce "operator".
