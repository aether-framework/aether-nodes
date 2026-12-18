final Limits limits = Limits.of(AddressType.I64, 0, -1L);
return limits + " " + (Long.compareUnsigned(limits.max(), 65_536L) > 0);
