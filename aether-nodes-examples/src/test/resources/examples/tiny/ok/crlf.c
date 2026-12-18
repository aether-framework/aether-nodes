#include <stdio.h>
int64_t an_main(void);
int64_t an_main(void) {
    #line 1 "crlf.tiny"
    int64_t v0 = INT64_C(40);
    #line 2 "crlf.tiny"
    int64_t v1 = INT64_C(2);
    #line 2 "crlf.tiny"
    int64_t v2 = ((int64_t)((uint64_t)(v0) + (uint64_t)(v1)));
    #line 2 "crlf.tiny"
    return v2;
}
int main(void) {
    printf("%lld\n", (long long) an_main());
    return 0;
}
