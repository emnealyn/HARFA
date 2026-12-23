#include <string.h>

#include "harfa_session.h"
#include "test_check.h"

#define RX(s, frame) harfa_session_on_rx(&(s)->session, (frame), sizeof(frame), now_ms)
#define SENT(s, index, frame) sent((s), (index), (frame), sizeof(frame))

typedef struct {
    harfa_link_t link;
    harfa_session_t session;
} setup_t;

static const uint8_t hello[] = {0x03, 0x01, 0x00, 0x02, 0x03, 0x00};
static const uint8_t device_info[] = {0x03, 0x02, 0x00, 0x0D, 0x03, 0x00, 0x01, 0x00, 0x00,
                                      0x01, 0x0F, 0x0F, 0x00, 0xCD, 0xAB, 0x34, 0x12};
static const uint8_t config_state[] = {0x03, 0x21, 0x01, 0x09, 0x01, 0x01, 0x01,
                                       0x01, 0x01, 0x01, 0x01, 0x01, 0x03};
static const uint8_t battery_state[] = {0x03, 0x12, 0x02, 0x04, 0x50, 0x3C, 0x0F, 0x00};

static uint32_t now_ms;
static harfa_config_state_t config;
static harfa_battery_state_t battery;
static uint16_t led_mask;
static uint8_t led_mode;
static unsigned led_calls;
static uint8_t feedback;

static void get_config(harfa_config_state_t *out)
{
    *out = config;
}

static void get_battery(harfa_battery_state_t *out)
{
    *out = battery;
}

static void set_leds(uint16_t mask, uint8_t mode)
{
    led_mask = mask;
    led_mode = mode;
    led_calls++;
}

static void lesson_feedback(uint8_t result)
{
    feedback = result;
}

static harfa_session_config_t default_config(void)
{
    harfa_session_config_t cfg = {
        {3, 0, 1, 0, 0, 1, HARFA_STRING_COUNT, HARFA_CAP_KNOWN_MASK, 0x1234ABCDu},
        get_config,
        get_battery,
        set_leds,
        lesson_feedback};

    return cfg;
}

static void connect(setup_t *s, const harfa_session_config_t *cfg)
{
    now_ms = 1000;
    config = (harfa_config_state_t){0, {0}, 3};
    battery = (harfa_battery_state_t){80, 3900, 0};
    led_mask = 0;
    led_mode = HARFA_LED_MODE_STEADY;
    led_calls = 0;
    feedback = 0xFF;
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
    CHECK(harfa_session_on_rx(&s.session, hello, 0, now_ms) == 0x83);
    CHECK(harfa_session_on_rx(&s.session, hello, 3, now_ms) == 0x83);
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
    static const uint8_t event[] = {0x03, 0x20, 0x03, 0x04, 0x05, 0x39, 0xE8, 0x03};
    setup_t s;

    connect_default(&s);
    CHECK(RX(&s, hello) == 0x00);
    CHECK(harfa_session_on_rx(&s.session, hello, 3, now_ms) == 0x83);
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

static uint8_t command(setup_t *s, harfa_msg_type_t type, uint16_t a, uint16_t b)
{
    uint8_t frame[HARFA_MAX_FRAME_SIZE];
    harfa_msg_t msg = {0};
    size_t len;

    msg.type = type;
    switch (type) {
    case HARFA_MSG_STATE_REQUEST: msg.body.state_request.what = (uint8_t)a; break;
    case HARFA_MSG_LED_SET:
        msg.body.led_set.mask = a;
        msg.body.led_set.mode = (uint8_t)b;
        break;
    case HARFA_MSG_LESSON_START: msg.body.lesson_start.total_steps = a; break;
    case HARFA_MSG_LESSON_STEP:
        msg.body.lesson_step.index = a;
        msg.body.lesson_step.mask = b;
        break;
    case HARFA_MSG_LESSON_RESULT: msg.body.lesson_result.result = (uint8_t)a; break;
    case HARFA_MSG_LESSON_PAUSE: msg.body.lesson_pause.paused = (uint8_t)a; break;
    default: break;
    }
    len = harfa_encode(&msg, frame, sizeof(frame));
    CHECK(len > 0);
    return harfa_session_on_rx(&s->session, frame, len, now_ms);
}

static void drain(setup_t *s)
{
    while (s->link.count > 0) {
        harfa_link_pop(&s->link);
    }
}

static void start(setup_t *s)
{
    connect_default(s);
    CHECK(RX(s, hello) == 0x00);
    drain(s);
}

static void start_with_caps(setup_t *s, uint16_t caps)
{
    harfa_session_config_t cfg = default_config();

    cfg.device_info.caps = caps;
    connect(s, &cfg);
    CHECK(RX(s, hello) == 0x00);
    drain(s);
}

static void fill_with_errors(setup_t *s)
{
    while (s->link.count < HARFA_LINK_QUEUE_CAP) {
        harfa_session_hardware_error(&s->session);
    }
}

static uint8_t queued_type(const setup_t *s, unsigned index)
{
    return index < s->link.count ? s->link.queue[index].type : 0;
}

static uint8_t queued_byte(const setup_t *s, unsigned index, unsigned offset)
{
    return s->link.queue[index].data[HARFA_HEADER_SIZE + offset];
}

static void test_state_request(void)
{
    static const uint8_t reserved_bits[] = {0x03, 0x03, 0x05, 0x01, 0xFC};
    setup_t s;

    start(&s);
    CHECK(command(&s, HARFA_MSG_STATE_REQUEST, 3, 0) == 0x00);
    CHECK(s.link.count == 2);
    CHECK(queued_type(&s, 0) == HARFA_MSG_CONFIG_STATE);
    CHECK(queued_type(&s, 1) == HARFA_MSG_BATTERY_STATE);

    drain(&s);
    CHECK(command(&s, HARFA_MSG_STATE_REQUEST, HARFA_STATE_BATTERY, 0) == 0x00);
    CHECK(s.link.count == 1);
    CHECK(queued_type(&s, 0) == HARFA_MSG_BATTERY_STATE);

    drain(&s);
    CHECK(RX(&s, reserved_bits) == 0x00);
    CHECK(s.link.count == 0);

    start_with_caps(&s, HARFA_CAP_LEDS);
    CHECK(command(&s, HARFA_MSG_STATE_REQUEST, 3, 0) == 0x00);
    CHECK(s.link.count == 1);
    CHECK(queued_type(&s, 0) == HARFA_MSG_CONFIG_STATE);
}

static void test_state_request_waits_for_space(void)
{
    setup_t s;

    start(&s);
    fill_with_errors(&s);
    CHECK(command(&s, HARFA_MSG_STATE_REQUEST, 3, 0) == 0x00);
    CHECK(queued_type(&s, HARFA_LINK_QUEUE_CAP - 1) == HARFA_MSG_ERROR);

    harfa_link_pop(&s.link);
    harfa_session_poll(&s.session, now_ms);
    CHECK(queued_type(&s, HARFA_LINK_QUEUE_CAP - 1) == HARFA_MSG_CONFIG_STATE);
    harfa_link_pop(&s.link);
    harfa_session_poll(&s.session, now_ms);
    CHECK(queued_type(&s, HARFA_LINK_QUEUE_CAP - 1) == HARFA_MSG_BATTERY_STATE);
    harfa_link_pop(&s.link);
    harfa_session_poll(&s.session, now_ms);
    CHECK(s.link.count == HARFA_LINK_QUEUE_CAP - 1);
}

static void test_led_set(void)
{
    static const uint8_t bad_mask[] = {0x03, 0x30, 0x05, 0x03, 0x00, 0x80, 0x00};
    static const uint8_t bad_mode[] = {0x03, 0x30, 0x05, 0x03, 0x01, 0x00, 0x02};
    setup_t s;

    start(&s);
    CHECK(command(&s, HARFA_MSG_LED_SET, 0x7FFF, HARFA_LED_MODE_BLINK) == 0x00);
    CHECK(led_mask == 0x7FFF && led_mode == HARFA_LED_MODE_BLINK);
    CHECK(RX(&s, bad_mask) == 0x84);
    CHECK(RX(&s, bad_mode) == 0x84);
    CHECK(led_mask == 0x7FFF && led_mode == HARFA_LED_MODE_BLINK);
    CHECK(command(&s, HARFA_MSG_LED_SET, 0, 0) == 0x00);
    CHECK(led_mask == 0);
    CHECK(s.link.count == 0);
}

static void test_caps(void)
{
    setup_t s;

    start_with_caps(&s, HARFA_CAP_BATTERY);
    CHECK(command(&s, HARFA_MSG_LED_SET, 1, 0) == 0x82);
    CHECK(command(&s, HARFA_MSG_LESSON_START, 3, 0) == 0x82);
    CHECK(command(&s, HARFA_MSG_LESSON_STEP, 0, 1) == 0x82);
    CHECK(command(&s, HARFA_MSG_LESSON_RESULT, 0, 0) == 0x82);
    CHECK(command(&s, HARFA_MSG_LESSON_PAUSE, 1, 0) == 0x82);
    CHECK(command(&s, HARFA_MSG_LESSON_END, 0, 0) == 0x82);
    CHECK(led_mask == 0);
}

static void test_lesson_commands_without_lesson(void)
{
    setup_t s;

    start(&s);
    CHECK(command(&s, HARFA_MSG_LESSON_STEP, 0, 1) == 0x85);
    CHECK(command(&s, HARFA_MSG_LESSON_RESULT, HARFA_LESSON_HIT, 0) == 0x85);
    CHECK(command(&s, HARFA_MSG_LESSON_PAUSE, 1, 0) == 0x85);
    CHECK(led_mask == 0);
    CHECK(feedback == 0xFF);
    CHECK(command(&s, HARFA_MSG_LESSON_END, 0, 0) == 0x00);
}

static void test_lesson_sequence(void)
{
    static const uint8_t lesson_start[] = {0x03, 0x31, 0x01, 0x02, 0x03, 0x00};
    static const uint8_t lesson_step[] = {0x03, 0x32, 0x02, 0x04, 0x00, 0x00, 0x00, 0x08};
    static const uint8_t lesson_hit[] = {0x03, 0x33, 0x03, 0x01, 0x01};
    static const uint8_t lesson_end[] = {0x03, 0x34, 0x08, 0x00};
    setup_t s;

    start(&s);
    CHECK(command(&s, HARFA_MSG_LED_SET, 7, 0) == 0x00);
    CHECK(RX(&s, lesson_start) == 0x00);
    CHECK(led_mask == 0);
    CHECK(RX(&s, lesson_step) == 0x00);
    CHECK(led_mask == 0x0800 && led_mode == HARFA_LED_MODE_STEADY);
    CHECK(RX(&s, lesson_hit) == 0x00);
    CHECK(feedback == HARFA_LESSON_HIT);
    CHECK(led_mask == 0x0800);
    CHECK(command(&s, HARFA_MSG_LESSON_STEP, 2, 5) == 0x00);
    CHECK(command(&s, HARFA_MSG_LESSON_STEP, 3, 1) == 0x84);
    CHECK(led_mask == 5);
    CHECK(command(&s, HARFA_MSG_LESSON_RESULT, HARFA_LESSON_MISS, 0) == 0x00);
    CHECK(feedback == HARFA_LESSON_MISS);

    CHECK(command(&s, HARFA_MSG_LESSON_RESULT, HARFA_LESSON_COMPLETE, 0) == 0x00);
    CHECK(feedback == HARFA_LESSON_COMPLETE);
    CHECK(led_mask == 0);
    CHECK(command(&s, HARFA_MSG_LESSON_PAUSE, 1, 0) == 0x00);
    CHECK(command(&s, HARFA_MSG_LESSON_PAUSE, 0, 0) == 0x00);
    CHECK(led_mask == 0);

    CHECK(command(&s, HARFA_MSG_LESSON_STEP, 0, 2) == 0x00);
    CHECK(RX(&s, lesson_end) == 0x00);
    CHECK(led_mask == 0);
    CHECK(RX(&s, lesson_end) == 0x00);
    CHECK(RX(&s, lesson_step) == 0x85);
    CHECK(s.link.count == 0);
}

static void test_pause(void)
{
    setup_t s;
    unsigned calls;

    start(&s);
    CHECK(command(&s, HARFA_MSG_LESSON_START, 3, 0) == 0x00);
    CHECK(command(&s, HARFA_MSG_LESSON_STEP, 0, 0x0800) == 0x00);
    CHECK(command(&s, HARFA_MSG_LESSON_PAUSE, 1, 0) == 0x00);
    CHECK(led_mask == 0);
    CHECK(command(&s, HARFA_MSG_LESSON_PAUSE, 0, 0) == 0x00);
    CHECK(led_mask == 0x0800);

    CHECK(command(&s, HARFA_MSG_LESSON_PAUSE, 1, 0) == 0x00);
    CHECK(command(&s, HARFA_MSG_LESSON_STEP, 1, 4) == 0x00);
    CHECK(command(&s, HARFA_MSG_LESSON_STEP, 3, 1) == 0x84);
    CHECK(led_mask == 0);
    harfa_session_string_played(&s.session, 0, 0);
    CHECK(queued_type(&s, 0) == HARFA_MSG_STRING_EVENT);
    CHECK(command(&s, HARFA_MSG_LESSON_PAUSE, 0, 0) == 0x00);
    CHECK(led_mask == 4);

    CHECK(command(&s, HARFA_MSG_LED_SET, 1, HARFA_LED_MODE_BLINK) == 0x00);
    calls = led_calls;
    CHECK(command(&s, HARFA_MSG_LESSON_PAUSE, 0, 0) == 0x00);
    CHECK(led_calls == calls);
    CHECK(command(&s, HARFA_MSG_LESSON_PAUSE, 1, 0) == 0x00);
    CHECK(command(&s, HARFA_MSG_LED_SET, 2, 0) == 0x00);
    calls = led_calls;
    CHECK(command(&s, HARFA_MSG_LESSON_PAUSE, 1, 0) == 0x00);
    CHECK(led_calls == calls);
    CHECK(led_mask == 2);

    CHECK(command(&s, HARFA_MSG_LESSON_START, 1, 0) == 0x00);
    CHECK(command(&s, HARFA_MSG_LESSON_STEP, 0, 1) == 0x00);
    CHECK(led_mask == 1);
}

static void test_session_end_stops_lesson(void)
{
    setup_t s;

    start(&s);
    CHECK(command(&s, HARFA_MSG_LESSON_START, 3, 0) == 0x00);
    CHECK(command(&s, HARFA_MSG_LESSON_STEP, 0, 1) == 0x00);
    CHECK(RX(&s, hello) == 0x00);
    CHECK(led_mask == 0);
    CHECK(command(&s, HARFA_MSG_LESSON_STEP, 0, 1) == 0x85);

    CHECK(command(&s, HARFA_MSG_LESSON_START, 3, 0) == 0x00);
    CHECK(command(&s, HARFA_MSG_LESSON_STEP, 0, 1) == 0x00);
    harfa_session_on_disconnect(&s.session);
    CHECK(led_mask == 0);
    harfa_session_on_connect(&s.session);
    harfa_link_on_cccd(&s.link, true);
    CHECK(RX(&s, hello) == 0x00);
    CHECK(command(&s, HARFA_MSG_LESSON_STEP, 0, 1) == 0x85);
}

static void test_free_play_sequence(void)
{
    static const uint8_t a3[] = {0x03, 0x20, 0x03, 0x04, 0x05, 0x39, 0xE8, 0x03};
    static const uint8_t a_sharp[] = {0x03, 0x21, 0x04, 0x09, 0x01, 0x01, 0x01,
                                      0x01, 0x01, 0x01, 0x02, 0x01, 0x03};
    static const uint8_t a_sharp3[] = {0x03, 0x20, 0x05, 0x04, 0x05, 0x3A, 0xE2, 0x04};
    setup_t s;

    start(&s);
    harfa_session_string_played(&s.session, 5, 1000);
    config.lever[5] = 1;
    harfa_session_poll(&s.session, now_ms);
    harfa_session_poll(&s.session, now_ms);
    harfa_session_string_played(&s.session, 5, 1250);
    CHECK(s.link.count == 3);
    CHECK(SENT(&s, 0, a3));
    CHECK(SENT(&s, 1, a_sharp));
    CHECK(SENT(&s, 2, a_sharp3));

    drain(&s);
    config.octave_shift = 1;
    harfa_session_string_played(&s.session, 5, 1300);
    CHECK(s.link.count == 2);
    CHECK(queued_type(&s, 0) == HARFA_MSG_CONFIG_STATE);
    CHECK(queued_byte(&s, 1, 1) == 70);
}

static void test_string_never_precedes_its_config(void)
{
    setup_t s;
    uint8_t seq;

    start(&s);
    fill_with_errors(&s);
    seq = s.link.tx_seq;
    config.lever[0] = 1;
    harfa_session_string_played(&s.session, 0, 0);
    CHECK(queued_type(&s, HARFA_LINK_QUEUE_CAP - 1) == HARFA_MSG_ERROR);
    CHECK(s.link.tx_seq == (uint8_t)(seq + 1));

    harfa_link_pop(&s.link);
    harfa_link_pop(&s.link);
    harfa_session_string_played(&s.session, 0, 0);
    CHECK(queued_type(&s, HARFA_LINK_QUEUE_CAP - 2) == HARFA_MSG_CONFIG_STATE);
    CHECK(queued_type(&s, HARFA_LINK_QUEUE_CAP - 1) == HARFA_MSG_STRING_EVENT);
    CHECK(queued_byte(&s, HARFA_LINK_QUEUE_CAP - 1, 1) == 49);
}

static void test_battery_flags_are_immediate(void)
{
    static const uint8_t low[] = {0x03, 0x12, 0x03, 0x04, 0x0F, 0x7A, 0x0D, 0x04};
    setup_t s;

    start(&s);
    battery = (harfa_battery_state_t){15, 3450, HARFA_BATTERY_LOW};
    harfa_session_poll(&s.session, now_ms);
    CHECK(s.link.count == 1);
    CHECK(SENT(&s, 0, low));
    harfa_session_poll(&s.session, now_ms);
    CHECK(s.link.count == 1);
}

static void test_battery_percent_is_throttled(void)
{
    setup_t s;
    uint32_t sent_at;

    connect_default(&s);
    now_ms = UINT32_MAX - 10000u;
    sent_at = now_ms;
    CHECK(RX(&s, hello) == 0x00);
    drain(&s);

    battery.percent = 79;
    harfa_session_poll(&s.session, now_ms);
    now_ms = sent_at + 29999u;
    harfa_session_poll(&s.session, now_ms);
    CHECK(s.link.count == 0);
    battery.percent = 78;
    now_ms = sent_at + 30000u;
    harfa_session_poll(&s.session, now_ms);
    CHECK(s.link.count == 1);
    CHECK(queued_byte(&s, 0, 0) == 78);

    battery.percent = 77;
    battery.flags = HARFA_BATTERY_CHARGING;
    now_ms += 1000u;
    harfa_session_poll(&s.session, now_ms);
    CHECK(s.link.count == 2);
    battery.percent = 76;
    now_ms += 29999u;
    harfa_session_poll(&s.session, now_ms);
    CHECK(s.link.count == 2);
    now_ms += 1u;
    harfa_session_poll(&s.session, now_ms);
    CHECK(s.link.count == 3);

    battery.millivolts = 3800;
    now_ms += 60000u;
    harfa_session_poll(&s.session, now_ms);
    CHECK(s.link.count == 3);
}

static void test_no_events_before_hello(void)
{
    setup_t s;

    connect_default(&s);
    harfa_session_string_played(&s.session, 0, 0);
    harfa_session_hardware_error(&s.session);
    config.lever[0] = 1;
    battery.flags = HARFA_BATTERY_LOW;
    harfa_session_poll(&s.session, now_ms);
    CHECK(s.link.count == 0);
}

static void test_hardware_error_and_invalid_string(void)
{
    static const uint8_t error[] = {0x03, 0x11, 0x03, 0x03, 0x07, 0xFF, 0xFF};
    setup_t s;

    start(&s);
    harfa_session_string_played(&s.session, HARFA_STRING_COUNT, 0);
    CHECK(s.link.count == 0);
    harfa_session_hardware_error(&s.session);
    CHECK(SENT(&s, 0, error));
}

static void test_status_mapping(void)
{
    CHECK(harfa_status_to_att_error(HARFA_STATUS_BUSY) == 0x86);
    CHECK(harfa_status_to_att_error(HARFA_STATUS_INTERNAL) == 0x87);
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
    test_state_request();
    test_state_request_waits_for_space();
    test_led_set();
    test_caps();
    test_lesson_commands_without_lesson();
    test_lesson_sequence();
    test_pause();
    test_session_end_stops_lesson();
    test_free_play_sequence();
    test_string_never_precedes_its_config();
    test_battery_flags_are_immediate();
    test_battery_percent_is_throttled();
    test_no_events_before_hello();
    test_hardware_error_and_invalid_string();
    test_status_mapping();
    return report();
}
