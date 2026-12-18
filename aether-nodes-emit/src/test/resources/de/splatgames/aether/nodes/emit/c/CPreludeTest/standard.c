/* Aether Nodes C prelude: fixed-width integers and defined-behaviour helpers. */
#include <float.h>
#include <limits.h>
#include <math.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#if defined(__GNUC__)
#define AN_UNUSED __attribute__((unused))
#else
#define AN_UNUSED
#endif
_Static_assert(CHAR_BIT == 8, "an prelude: char must have 8 bits");
_Static_assert(sizeof(int) == 4, "an prelude: int must have 32 bits");
_Static_assert((-1 & 3) == 3, "an prelude: int must use two's complement");
_Static_assert((int8_t)UINT8_MAX == -1, "an prelude: conversion to int8_t must wrap");
_Static_assert((int16_t)UINT16_MAX == -1, "an prelude: conversion to int16_t must wrap");
_Static_assert((int32_t)UINT32_MAX == -1, "an prelude: conversion to int32_t must wrap");
_Static_assert((int64_t)UINT64_MAX == -1, "an prelude: conversion to int64_t must wrap");
_Static_assert(FLT_RADIX == 2, "an prelude: floating types must be binary");
_Static_assert(FLT_MANT_DIG == 24, "an prelude: float must be IEEE 754 binary32");
_Static_assert(DBL_MANT_DIG == 53, "an prelude: double must be IEEE 754 binary64");
static inline AN_UNUSED int32_t an_sar_i32(int32_t v, uint32_t s) { return v < 0 ? ~(~v >> s) : v >> s; }
static inline AN_UNUSED int64_t an_sar_i64(int64_t v, uint32_t s) { return v < 0 ? ~(~v >> s) : v >> s; }
static inline AN_UNUSED float an_f32_from_bits(uint32_t bits) { float v; memcpy(&v, &bits, sizeof v); return v; }
static inline AN_UNUSED double an_f64_from_bits(uint64_t bits) { double v; memcpy(&v, &bits, sizeof v); return v; }
static inline AN_UNUSED int8_t an_div_i8(int8_t a, int8_t b) { if (b == 0) { abort(); return 0; } if (a == INT8_MIN && b == -1) { return a; } return (int8_t)(a / b); }
static inline AN_UNUSED int8_t an_rem_i8(int8_t a, int8_t b) { if (b == 0) { abort(); return 0; } if (b == -1) { return 0; } return (int8_t)(a % b); }
static inline AN_UNUSED int8_t an_div_checked_i8(int8_t a, int8_t b) { if (b == 0 || (a == INT8_MIN && b == -1)) { abort(); return 0; } return (int8_t)(a / b); }
static inline AN_UNUSED int8_t an_add_checked_i8(int8_t a, int8_t b) { if ((b > 0 && a > INT8_MAX - b) || (b < 0 && a < INT8_MIN - b)) { abort(); return 0; } return (int8_t)(a + b); }
static inline AN_UNUSED int8_t an_sub_checked_i8(int8_t a, int8_t b) { if ((b < 0 && a > INT8_MAX + b) || (b > 0 && a < INT8_MIN + b)) { abort(); return 0; } return (int8_t)(a - b); }
static inline AN_UNUSED int8_t an_mul_checked_i8(int8_t a, int8_t b) { int64_t r = (int64_t)a * (int64_t)b; if (r < INT8_MIN || r > INT8_MAX) { abort(); return 0; } return (int8_t)r; }
static inline AN_UNUSED int16_t an_div_i16(int16_t a, int16_t b) { if (b == 0) { abort(); return 0; } if (a == INT16_MIN && b == -1) { return a; } return (int16_t)(a / b); }
static inline AN_UNUSED int16_t an_rem_i16(int16_t a, int16_t b) { if (b == 0) { abort(); return 0; } if (b == -1) { return 0; } return (int16_t)(a % b); }
static inline AN_UNUSED int16_t an_div_checked_i16(int16_t a, int16_t b) { if (b == 0 || (a == INT16_MIN && b == -1)) { abort(); return 0; } return (int16_t)(a / b); }
static inline AN_UNUSED int16_t an_add_checked_i16(int16_t a, int16_t b) { if ((b > 0 && a > INT16_MAX - b) || (b < 0 && a < INT16_MIN - b)) { abort(); return 0; } return (int16_t)(a + b); }
static inline AN_UNUSED int16_t an_sub_checked_i16(int16_t a, int16_t b) { if ((b < 0 && a > INT16_MAX + b) || (b > 0 && a < INT16_MIN + b)) { abort(); return 0; } return (int16_t)(a - b); }
static inline AN_UNUSED int16_t an_mul_checked_i16(int16_t a, int16_t b) { int64_t r = (int64_t)a * (int64_t)b; if (r < INT16_MIN || r > INT16_MAX) { abort(); return 0; } return (int16_t)r; }
static inline AN_UNUSED int32_t an_div_i32(int32_t a, int32_t b) { if (b == 0) { abort(); return 0; } if (a == INT32_MIN && b == -1) { return a; } return (int32_t)(a / b); }
static inline AN_UNUSED int32_t an_rem_i32(int32_t a, int32_t b) { if (b == 0) { abort(); return 0; } if (b == -1) { return 0; } return (int32_t)(a % b); }
static inline AN_UNUSED int32_t an_div_checked_i32(int32_t a, int32_t b) { if (b == 0 || (a == INT32_MIN && b == -1)) { abort(); return 0; } return (int32_t)(a / b); }
static inline AN_UNUSED int32_t an_add_checked_i32(int32_t a, int32_t b) { if ((b > 0 && a > INT32_MAX - b) || (b < 0 && a < INT32_MIN - b)) { abort(); return 0; } return (int32_t)(a + b); }
static inline AN_UNUSED int32_t an_sub_checked_i32(int32_t a, int32_t b) { if ((b < 0 && a > INT32_MAX + b) || (b > 0 && a < INT32_MIN + b)) { abort(); return 0; } return (int32_t)(a - b); }
static inline AN_UNUSED int32_t an_mul_checked_i32(int32_t a, int32_t b) { int64_t r = (int64_t)a * (int64_t)b; if (r < INT32_MIN || r > INT32_MAX) { abort(); return 0; } return (int32_t)r; }
static inline AN_UNUSED int64_t an_div_i64(int64_t a, int64_t b) { if (b == 0) { abort(); return 0; } if (a == INT64_MIN && b == -1) { return a; } return (int64_t)(a / b); }
static inline AN_UNUSED int64_t an_rem_i64(int64_t a, int64_t b) { if (b == 0) { abort(); return 0; } if (b == -1) { return 0; } return (int64_t)(a % b); }
static inline AN_UNUSED int64_t an_div_checked_i64(int64_t a, int64_t b) { if (b == 0 || (a == INT64_MIN && b == -1)) { abort(); return 0; } return (int64_t)(a / b); }
static inline AN_UNUSED int64_t an_add_checked_i64(int64_t a, int64_t b) { if ((b > 0 && a > INT64_MAX - b) || (b < 0 && a < INT64_MIN - b)) { abort(); return 0; } return (int64_t)(a + b); }
static inline AN_UNUSED int64_t an_sub_checked_i64(int64_t a, int64_t b) { if ((b < 0 && a > INT64_MAX + b) || (b > 0 && a < INT64_MIN + b)) { abort(); return 0; } return (int64_t)(a - b); }
static inline AN_UNUSED int64_t an_mul_checked_i64(int64_t a, int64_t b) { if (a > 0 ? (b > 0 ? a > INT64_MAX / b : b < INT64_MIN / a) : (b > 0 ? a < INT64_MIN / b : (a != 0 && b < INT64_MAX / a))) { abort(); return 0; } return a * b; }
static inline AN_UNUSED uint8_t an_div_u8(uint8_t a, uint8_t b) { if (b == 0) { abort(); return 0; } return (uint8_t)(a / b); }
static inline AN_UNUSED uint8_t an_rem_u8(uint8_t a, uint8_t b) { if (b == 0) { abort(); return 0; } return (uint8_t)(a % b); }
static inline AN_UNUSED uint8_t an_div_checked_u8(uint8_t a, uint8_t b) { if (b == 0) { abort(); return 0; } return (uint8_t)(a / b); }
static inline AN_UNUSED uint8_t an_add_checked_u8(uint8_t a, uint8_t b) { if (a > UINT8_MAX - b) { abort(); return 0; } return (uint8_t)(a + b); }
static inline AN_UNUSED uint8_t an_sub_checked_u8(uint8_t a, uint8_t b) { if (a < b) { abort(); return 0; } return (uint8_t)(a - b); }
static inline AN_UNUSED uint8_t an_mul_checked_u8(uint8_t a, uint8_t b) { uint64_t r = (uint64_t)a * (uint64_t)b; if (r > UINT8_MAX) { abort(); return 0; } return (uint8_t)r; }
static inline AN_UNUSED uint16_t an_div_u16(uint16_t a, uint16_t b) { if (b == 0) { abort(); return 0; } return (uint16_t)(a / b); }
static inline AN_UNUSED uint16_t an_rem_u16(uint16_t a, uint16_t b) { if (b == 0) { abort(); return 0; } return (uint16_t)(a % b); }
static inline AN_UNUSED uint16_t an_div_checked_u16(uint16_t a, uint16_t b) { if (b == 0) { abort(); return 0; } return (uint16_t)(a / b); }
static inline AN_UNUSED uint16_t an_add_checked_u16(uint16_t a, uint16_t b) { if (a > UINT16_MAX - b) { abort(); return 0; } return (uint16_t)(a + b); }
static inline AN_UNUSED uint16_t an_sub_checked_u16(uint16_t a, uint16_t b) { if (a < b) { abort(); return 0; } return (uint16_t)(a - b); }
static inline AN_UNUSED uint16_t an_mul_checked_u16(uint16_t a, uint16_t b) { uint64_t r = (uint64_t)a * (uint64_t)b; if (r > UINT16_MAX) { abort(); return 0; } return (uint16_t)r; }
static inline AN_UNUSED uint32_t an_div_u32(uint32_t a, uint32_t b) { if (b == 0) { abort(); return 0; } return (uint32_t)(a / b); }
static inline AN_UNUSED uint32_t an_rem_u32(uint32_t a, uint32_t b) { if (b == 0) { abort(); return 0; } return (uint32_t)(a % b); }
static inline AN_UNUSED uint32_t an_div_checked_u32(uint32_t a, uint32_t b) { if (b == 0) { abort(); return 0; } return (uint32_t)(a / b); }
static inline AN_UNUSED uint32_t an_add_checked_u32(uint32_t a, uint32_t b) { if (a > UINT32_MAX - b) { abort(); return 0; } return (uint32_t)(a + b); }
static inline AN_UNUSED uint32_t an_sub_checked_u32(uint32_t a, uint32_t b) { if (a < b) { abort(); return 0; } return (uint32_t)(a - b); }
static inline AN_UNUSED uint32_t an_mul_checked_u32(uint32_t a, uint32_t b) { uint64_t r = (uint64_t)a * (uint64_t)b; if (r > UINT32_MAX) { abort(); return 0; } return (uint32_t)r; }
static inline AN_UNUSED uint64_t an_div_u64(uint64_t a, uint64_t b) { if (b == 0) { abort(); return 0; } return (uint64_t)(a / b); }
static inline AN_UNUSED uint64_t an_rem_u64(uint64_t a, uint64_t b) { if (b == 0) { abort(); return 0; } return (uint64_t)(a % b); }
static inline AN_UNUSED uint64_t an_div_checked_u64(uint64_t a, uint64_t b) { if (b == 0) { abort(); return 0; } return (uint64_t)(a / b); }
static inline AN_UNUSED uint64_t an_add_checked_u64(uint64_t a, uint64_t b) { if (a > UINT64_MAX - b) { abort(); return 0; } return (uint64_t)(a + b); }
static inline AN_UNUSED uint64_t an_sub_checked_u64(uint64_t a, uint64_t b) { if (a < b) { abort(); return 0; } return (uint64_t)(a - b); }
static inline AN_UNUSED uint64_t an_mul_checked_u64(uint64_t a, uint64_t b) { if (b != 0 && a > UINT64_MAX / b) { abort(); return 0; } return a * b; }
