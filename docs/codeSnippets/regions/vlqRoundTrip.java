final StringBuilder encoded = new StringBuilder();
Base64Vlq.encode(-17, encoded);
final long decoded = Base64Vlq.decode(encoded, 0);
if (decoded == Base64Vlq.MALFORMED || Base64Vlq.nextIndex(decoded) != encoded.length()) {
    throw new IllegalStateException("encoded value did not round-trip");
}
return Base64Vlq.value(decoded);
