#include <stdio.h>
#include <time.h>
#include <unistd.h>
int main(int argc, char **argv) {
    struct timespec ts;
    if (clock_gettime(CLOCK_MONOTONIC, &ts)) return 1;
    printf("%lld%09ld\n", (long long)ts.tv_sec, ts.tv_nsec);
    fflush(stdout);
    if (argc > 1) { execvp(argv[1], argv + 1); return 2; }
    return 0;
}
