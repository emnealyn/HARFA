#ifndef TEST_CHECK_H
#define TEST_CHECK_H

#include <stdio.h>

#define CHECK(condition) check((condition), #condition, __LINE__)

static int checks;
static int failures;

static void check(int ok, const char *text, int line)
{
    checks++;
    if (!ok) {
        failures++;
        printf("FAIL line %d: %s\n", line, text);
    }
}

static int report(void)
{
    printf("%d/%d checks passed\n", checks - failures, checks);
    return failures == 0 ? 0 : 1;
}

#endif
