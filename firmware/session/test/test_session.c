#include <string.h>

#include "harfa_session.h"
#include "test_check.h"

#define RX(s, frame) harfa_session_on_rx(&(s)->session, (frame), sizeof(frame))
#define SENT(s, index, frame) sent((s), (index), (frame), sizeof(frame))

typedef struct {
    harfa_link_t link;
    harfa_session_t session;
} setup_t;

static const uint8_t hello[] = {0x03, 0x01, 0x00, 0x02, 0x03, 0x00};
static const uint8_t device_info[] = {0x03, 0x02, 0x00, 0x0D, 0x03, 0x00, 0x01, 0x00, 0x00,
                                      0x01, 0x0F, 0x0F, 0x00, 0xCD, 0xAB, 0x34, 0x12};
static const uint8_t config_state[] = {0x03, 0x21, 0x01, 0x09, 0x01, 0x01, 0x01,
                                       0x01, 0x01, 0x01, 0x01, 0x01, 0x02};
static const uint8_t battery_state[] = {0x03, 0x12, 0x02, 0x04, 0x50, 0x3C, 0x0F, 0x00};

static void get_config(harfa_config_state_t *out)
{
    memset(out, 0, sizeof(*out));
    out->base_octave = 2;
}

static void get_battery(harfa_battery_state_t *out)
{
    out->percent = 80;
    out->millivolts = 3900;
    out->flags = 0;
}

static harfa_session_config_t default_config(void)
{
    harfa_session_config_t cfg = {
        {3, 0, 1, 0, 0, 1, HARFA_STRING_COUNT, HARFA_CAP_KNOWN_MASK, 0x1234ABCDu},
        get_config,
        get_battery};

    return cfg;
}

static void connect(setup_t *s, const harfa_session_config_t *cfg)
{
    memset(s, 0xAA, sizeof(*s));
    harfa_session_init(&s->session, &s->link, cfg);
    harfa_session_on_connect(&s->session);
    harfa_link_on_cccd(&s->link, true);
}

static void connect_default(setup_t *s)
{
    harfa_session_config_t cfg = default_config();

    connect(s, &cfg);
}

static int sent(const setup_t *s, unsigned index, const uint8_t *frame, size_t len)
{
    return index < s->link.count && s->link.queue[index].len == len &&
           memcmp(s->link.queue[index].data, frame, len) == 0;
}

static void test_handshake(void)
{
    setup_t s;

    connect_default(&s);
    CHECK(s.link.count == 0);
    CHECK(RX(&s, hello) == 0x00);
    CHECK(s.session.active);
    CHECK(s.link.count == 3);
    CHECK(SENT(&s, 0, device_info));
    CHECK(SENT(&s, 1, config_state));
    CHECK(SENT(&s, 2, battery_state));
}

static void test_handshake_without_battery(void)
{
    harfa_session_config_t cfg = default_config();
    setup_t s;

    cfg.device_info.caps = HARFA_CAP_LEDS | HARFA_CAP_LESSON;
    connect(&s, &cfg);
    CHECK(RX(&s, hello) == 0x00);
    CHECK(s.link.count == 2);
    CHECK(s.link.queue[0].type == HARFA_MSG_DEVICE_INFO);
    CHECK(s.link.queue[1].type == HARFA_MSG_CONFIG_STATE);
}

static void check_negotiated_minor(uint8_t own, uint8_t app, uint8_t expected)
{
    const uint8_t frame[] = {0x03, 0x01, 0x00, 0x02, 0x03, app};
    harfa_session_config_t cfg = default_config();
    setup_t s;

    cfg.device_info.proto_minor = own;
    connect(&s, &cfg);
    CHECK(RX(&s, frame) == 0x00);
    CHECK(s.link.queue[0].data[HARFA_HEADER_SIZE + 1] == expected);
}

static void test_minor_negotiation(void)
{
    check_negotiated_minor(0, 5, 0);
    check_negotiated_minor(2, 1, 1);
    check_negotiated_minor(2, 2, 2);
    check_negotiated_minor(2, 5, 2);
}

static void test_malformed_hello(void)
{
    static const uint8_t bad_len[] = {0x03, 0x01, 0x00, 0x05, 0x03, 0x00};
    static const uint8_t too_short[] = {0x03, 0x01, 0x00, 0x01, 0x03};
    static const uint8_t too_long[HARFA_MAX_FRAME_SIZE + 1] = {0x03, 0x01, 0x00, 0x11};
    setup_t s;

    connect_default(&s);
    CHECK(harfa_session_on_rx(&s.session, hello, 0) == 0x83);
    CHECK(harfa_session_on_rx(&s.session, hello, 3) == 0x83);
    CHECK(RX(&s, bad_len) == 0x83);
    CHECK(RX(&s, too_short) == 0x83);
    CHECK(RX(&s, too_long) == 0x83);
    CHECK(!s.session.active);
    CHECK(s.link.count == 0);
}

static void test_not_ready_before_hello(void)
{
    static const uint8_t led_set[] = {0x03, 0x30, 0x04, 0x03, 0x01, 0x00, 0x00};
    static const uint8_t bad_mask[] = {0x03, 0x30, 0x05, 0x03, 0x00, 0x80, 0x00};
    static const uint8_t bad_len[] = {0x03, 0x30, 0x05, 0x09, 0x00};
    static const uint8_t unknown[] = {0x03, 0x99, 0x00, 0x00};
    setup_t s;

    connect_default(&s);
    CHECK(RX(&s, led_set) == 0x85);
    CHECK(RX(&s, bad_mask) == 0x85);
    CHECK(RX(&s, bad_len) == 0x85);
    CHECK(RX(&s, unknown) == 0x85);
    CHECK(s.link.count == 0);
}

static void test_decoder_errors_in_session(void)
{
    static const uint8_t bad_mask[] = {0x03, 0x30, 0x05, 0x03, 0x00, 0x80, 0x00};
    static const uint8_t bad_len[] = {0x03, 0x30, 0x05, 0x09, 0x00};
    static const uint8_t unknown[] = {0x03, 0x99, 0x00, 0x00};
    static const uint8_t event[] = {0x03, 0x20, 0x03, 0x04, 0x05, 0x2D, 0xE8, 0x03};
    setup_t s;

    connect_default(&s);
    CHECK(RX(&s, hello) == 0x00);
    CHECK(harfa_session_on_rx(&s.session, hello, 3) == 0x83);
    CHECK(RX(&s, bad_mask) == 0x84);
    CHECK(RX(&s, bad_len) == 0x83);
    CHECK(RX(&s, unknown) == 0x82);
    CHECK(RX(&s, event) == 0x82);
    CHECK(s.session.active);
    CHECK(s.link.count == 3);
}

static void test_unsupported_version(void)
{
    static const uint8_t old_hello[] = {0x02, 0x01, 0x07, 0x00};
    static const uint8_t error[] = {0x03, 0x11, 0x00, 0x03, 0x01, 0x07, 0x01};
    setup_t s;

    connect_default(&s);
    CHECK(RX(&s, old_hello) == 0x81);
    CHECK(s.link.count == 1);
    CHECK(SENT(&s, 0, error));
    CHECK(!s.session.active);

    CHECK(RX(&s, hello) == 0x00);
    CHECK(s.link.count == 3);
    CHECK(SENT(&s, 0, device_info));

    connect_default(&s);
    harfa_link_on_cccd(&s.link, false);
    CHECK(RX(&s, old_hello) == 0x81);
    CHECK(s.link.count == 0);
}

static void test_repeated_hello_restarts_session(void)
{
    harfa_msg_t event = {0};
    setup_t s;

    event.type = HARFA_MSG_STRING_EVENT;
    connect_default(&s);
    CHECK(RX(&s, hello) == 0x00);
    harfa_link_pop(&s.link);
    CHECK(harfa_link_send(&s.link, &event));

    CHECK(RX(&s, hello) == 0x00);
    CHECK(s.link.count == 3);
    CHECK(SENT(&s, 0, device_info));
    CHECK(SENT(&s, 1, config_state));
    CHECK(SENT(&s, 2, battery_state));
}

static void test_malformed_hello_keeps_session(void)
{
    static const uint8_t too_short[] = {0x03, 0x01, 0x00, 0x01, 0x03};
    setup_t s;

    connect_default(&s);
    CHECK(RX(&s, hello) == 0x00);
    CHECK(RX(&s, too_short) == 0x83);
    CHECK(s.session.active);
    CHECK(s.link.count == 3);
}

static void test_hello_without_notifications(void)
{
    setup_t s;

    connect_default(&s);
    harfa_link_on_cccd(&s.link, false);
    CHECK(RX(&s, hello) == 0x00);
    CHECK(s.session.active);
    CHECK(s.link.count == 0);
}

static void test_reconnect_requires_hello(void)
{
    static const uint8_t lesson_step[] = {0x03, 0x32, 0x01, 0x04, 0x00, 0x00, 0x00, 0x08};
    setup_t s;

    connect_default(&s);
    CHECK(RX(&s, hello) == 0x00);
    harfa_session_on_disconnect(&s.session);
    CHECK(!s.session.active);
    CHECK(s.link.count == 0);

    harfa_session_on_connect(&s.session);
    harfa_link_on_cccd(&s.link, true);
    CHECK(RX(&s, lesson_step) == 0x85);
    CHECK(RX(&s, hello) == 0x00);
    CHECK(SENT(&s, 0, device_info));
}

int main(void)
{
    test_handshake();
    test_handshake_without_battery();
    test_minor_negotiation();
    test_malformed_hello();
    test_not_ready_before_hello();
    test_decoder_errors_in_session();
    test_unsupported_version();
    test_repeated_hello_restarts_session();
    test_malformed_hello_keeps_session();
    test_hello_without_notifications();
    test_reconnect_requires_hello();
    return report();
}
