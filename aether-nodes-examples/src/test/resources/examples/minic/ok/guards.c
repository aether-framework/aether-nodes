#include "config.h"
#include "config.h"
#include "once.h"
#include "once.h"
#if VERSION >= 2
int configured = ONCE_VALUE;
#else
int configured = 0;
#endif
