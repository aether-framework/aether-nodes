try (ExpectationScope ignored = parser.expecting("value")) {
    parser.at(kind(RecoveryKind.NUMBER));
    parser.at(kind(RecoveryKind.IDENT));
}
parser.errorExpected();
return diagnostics.finish().get(0).message().toPlainString();
