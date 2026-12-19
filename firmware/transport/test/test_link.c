#include <stdio.h>
#include <string.h>

#include "harfa_link.h"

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

static harfa_link_t ready_link(void)
{
    harfa_link_t l;

    memset(&l, 0xAA, sizeof(l));
    harfa_link_init(&l);
    harfa_link_on_connect(&l);
    harfa_link_on_cccd(&l, true);
    return l;
}

static bool send_string(harfa_link_t *l, uint8_t string_id)
{
    harfa_msg_t m = {0};

    m.type = HARFA_MSG_STRING_EVENT;
    m.body.string_event.string_id = string_id;
    return harfa_link_send(l, &m);
}

static bool send_battery(harfa_link_t *l)
{
    harfa_msg_t m = {0};

    m.type = HARFA_MSG_BATTERY_STATE;
    m.body.battery_state.percent = 50;
    return harfa_link_send(l, &m);
}

static uint8_t queued_seq(const harfa_link_t *l, unsigned index)
{
    return l->queue[index].data[HARFA_OFF_SEQ];
}

static void test_rx_responses(void)
{
    static const uint8_t hello[] = {0x03, 0x01, 0x00, 0x02, 0x03, 0x00};
    static const uint8_t unknown[] = {0x03, 0x99, 0x00, 0x00};
    static const uint8_t bad_len[] = {0x03, 0x01, 0x00, 0x05, 0x03, 0x00};
    static const uint8_t too_long[HARFA_MAX_FRAME_SIZE + 1] = {0x03, 0x01, 0x00, 0x11};
    harfa_link_t l = ready_link();

    CHECK(harfa_link_on_rx(&l, hello, 0) == 0x83);
    CHECK(harfa_link_on_rx(&l, hello, 3) == 0x83);
    CHECK(harfa_link_on_rx(&l, bad_len, sizeof(bad_len)) == 0x83);
    CHECK(harfa_link_on_rx(&l, too_long, sizeof(too_long)) == 0x83);
    CHECK(harfa_link_on_rx(&l, unknown, sizeof(unknown)) == 0x82);
    CHECK(harfa_link_on_rx(&l, hello, sizeof(hello)) == 0x85);
    CHECK(l.count == 0);
}

static void test_unsupported_version(void)
{
    static const uint8_t old_hello[] = {0x02, 0x01, 0x07, 0x00};
    static const uint8_t expected[] = {0x03, 0x11, 0x00, 0x03, 0x01, 0x07, 0x01};
    const harfa_link_frame_t *frame;
    harfa_link_t l = ready_link();

    CHECK(harfa_link_on_rx(&l, old_hello, sizeof(old_hello)) == 0x81);
    frame = harfa_link_peek(&l);
    CHECK(frame != NULL && frame->len == sizeof(expected) &&
          memcmp(frame->data, expected, sizeof(expected)) == 0);

    harfa_link_on_cccd(&l, false);
    CHECK(harfa_link_on_rx(&l, old_hello, sizeof(old_hello)) == 0x81);
    CHECK(l.count == 0);
}

static void test_queue_order(void)
{
    harfa_link_t l = ready_link();
    unsigned i;

    CHECK(harfa_link_peek(&l) == NULL);
    for (i = 0; i < HARFA_LINK_QUEUE_CAP; i++) {
        CHECK(send_battery(&l));
    }
    CHECK(l.count == HARFA_LINK_QUEUE_CAP);
    for (i = 0; i < HARFA_LINK_QUEUE_CAP; i++) {
        const harfa_link_frame_t *frame = harfa_link_peek(&l);
        CHECK(frame != NULL && frame->data[HARFA_OFF_SEQ] == i);
        harfa_link_pop(&l);
    }
    CHECK(harfa_link_peek(&l) == NULL);
    harfa_link_pop(&l);
    CHECK(l.count == 0);
}

static void test_overflow_drops_oldest_string_event(void)
{
    harfa_link_t l = ready_link();
    unsigned i;

    CHECK(send_battery(&l));
    for (i = 1; i < HARFA_LINK_QUEUE_CAP; i++) {
        CHECK(send_string(&l, (uint8_t)(i - 1)));
    }
    CHECK(send_battery(&l));

    CHECK(l.count == HARFA_LINK_QUEUE_CAP);
    CHECK(queued_seq(&l, 0) == 0);
    for (i = 1; i < HARFA_LINK_QUEUE_CAP; i++) {
        CHECK(queued_seq(&l, i) == i + 1);
    }
}

static void test_invalid_message_changes_nothing(void)
{
    harfa_link_t l = ready_link();
    unsigned i;

    for (i = 0; i < HARFA_LINK_QUEUE_CAP; i++) {
        CHECK(send_string(&l, 0));
    }
    CHECK(!send_string(&l, HARFA_STRING_COUNT));
    CHECK(l.count == HARFA_LINK_QUEUE_CAP);
    CHECK(l.tx_seq == 16);
    CHECK(queued_seq(&l, 0) == 0);
}

static void test_seq_wraps_and_resets(void)
{
    harfa_link_t l = ready_link();
    unsigned i;

    for (i = 0; i < 256; i++) {
        CHECK(send_string(&l, 0));
        CHECK(queued_seq(&l, 0) == i);
        harfa_link_pop(&l);
    }
    CHECK(send_string(&l, 0));
    CHECK(queued_seq(&l, 0) == 0);

    harfa_link_on_disconnect(&l);
    harfa_link_on_connect(&l);
    harfa_link_on_cccd(&l, true);
    CHECK(send_string(&l, 0));
    CHECK(l.count == 1);
    CHECK(queued_seq(&l, 0) == 0);
}

static void test_disconnect_clears_cccd(void)
{
    harfa_link_t l = ready_link();

    harfa_link_on_disconnect(&l);
    harfa_link_on_connect(&l);
    CHECK(!l.notify_enabled);
}

static void test_tx_busy_keeps_frames(void)
{
    const harfa_link_frame_t *frame;
    harfa_link_t l = ready_link();

    CHECK(send_string(&l, 3));
    harfa_link_on_tx_busy(&l);
    CHECK(harfa_link_peek(&l) == NULL);
    CHECK(send_string(&l, 4));
    CHECK(l.count == 2);

    harfa_link_on_tx_pool_available(&l);
    frame = harfa_link_peek(&l);
    CHECK(frame != NULL && frame->data[HARFA_OFF_SEQ] == 0);

    harfa_link_on_tx_busy(&l);
    harfa_link_on_disconnect(&l);
    harfa_link_on_connect(&l);
    harfa_link_on_cccd(&l, true);
    CHECK(send_string(&l, 0));
    CHECK(harfa_link_peek(&l) != NULL);
}

static void test_adv_name(void)
{
    char name[HARFA_ADV_NAME_LEN + 1];

    harfa_format_adv_name(0x00D6569Cu, name);
    CHECK(strcmp(name, "HARFA-569C") == 0);
    harfa_format_adv_name(0x1234ABCDu, name);
    CHECK(strcmp(name, "HARFA-ABCD") == 0);
    harfa_format_adv_name(0x0000000Fu, name);
    CHECK(strcmp(name, "HARFA-000F") == 0);
}

int main(void)
{
    test_rx_responses();
    test_unsupported_version();
    test_queue_order();
    test_overflow_drops_oldest_string_event();
    test_invalid_message_changes_nothing();
    test_seq_wraps_and_resets();
    test_disconnect_clears_cccd();
    test_tx_busy_keeps_frames();
    test_adv_name();

    printf("%d/%d checks passed\n", checks - failures, checks);
    return failures == 0 ? 0 : 1;
}
