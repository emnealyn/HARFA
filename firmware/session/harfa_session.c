#include "harfa_session.h"

#include <string.h>

#include "harfa_tuning.h"

static void end_session(harfa_session_t *s){
    s->active = false;
    s->proto_minor = 0;
    s->requested_states = 0;
    memset(&s->lesson, 0, sizeof(s->lesson));
}

static void leds_off(harfa_session_t *s){
    s->cfg.set_leds(0, HARFA_LED_MODE_STEADY);
}

static bool has_cap(const harfa_session_t *s, uint16_t cap){
    return (s->cfg.device_info.caps & cap) != 0u;
}

void harfa_session_init(harfa_session_t *s, harfa_link_t *link, const harfa_session_config_t *cfg){
    s->cfg = *cfg;
    s->link = link;
    end_session(s);
    harfa_link_init(link);
}

void harfa_session_on_connect(harfa_session_t *s){
    end_session(s);
    harfa_link_on_connect(s->link);
}

void harfa_session_on_disconnect(harfa_session_t *s){
    end_session(s);
    leds_off(s);
    harfa_link_on_disconnect(s->link);
}

static void send_error(harfa_session_t *s, harfa_status_t code, uint8_t ref_seq, uint8_t ref_type){
    harfa_msg_t msg = {0};

    msg.type = HARFA_MSG_ERROR;
    msg.body.error.code = (uint8_t)code;
    msg.body.error.ref_seq = ref_seq;
    msg.body.error.ref_type = ref_type;
    (void)harfa_link_send(s->link, &msg);
}

static void send_device_info(harfa_session_t *s){
    harfa_msg_t msg = {0};

    msg.type = HARFA_MSG_DEVICE_INFO;
    msg.body.device_info = s->cfg.device_info;
    msg.body.device_info.proto_minor = s->proto_minor;
    (void)harfa_link_send(s->link, &msg);
}

static bool sync_config(harfa_session_t *s){
    harfa_msg_t msg = {0};
    bool requested = (s->requested_states & HARFA_STATE_CONFIG) != 0u;

    msg.type = HARFA_MSG_CONFIG_STATE;
    s->cfg.get_config(&msg.body.config_state);
    if (!requested && memcmp(&msg.body.config_state, &s->sent_config, sizeof(s->sent_config)) == 0){
        return true;
    }
    if (!harfa_link_send(s->link, &msg)){
        return false;
    }
    s->sent_config = msg.body.config_state;
    s->requested_states &= (uint8_t)~HARFA_STATE_CONFIG;
    return true;
}

static void sync_battery(harfa_session_t *s, uint32_t now_ms){
    harfa_msg_t msg = {0};
    const harfa_battery_state_t *battery = &msg.body.battery_state;
    bool requested = (s->requested_states & HARFA_STATE_BATTERY) != 0u;
    bool flags_changed;
    bool percent_due;

    if (!has_cap(s, HARFA_CAP_BATTERY)){
        return;
    }

    msg.type = HARFA_MSG_BATTERY_STATE;
    s->cfg.get_battery(&msg.body.battery_state);
    flags_changed = battery->flags != s->sent_battery.flags;
    percent_due = battery->percent != s->sent_battery.percent &&
                  now_ms - s->battery_sent_ms >= HARFA_BATTERY_PERCENT_INTERVAL_MS;
    if (!requested && !flags_changed && !percent_due){
        return;
    }
    if (!harfa_link_send(s->link, &msg)){
        return;
    }
    s->sent_battery = *battery;
    s->battery_sent_ms = now_ms;
    s->requested_states &= (uint8_t)~HARFA_STATE_BATTERY;
}

void harfa_session_poll(harfa_session_t *s, uint32_t now_ms){
    if (s->active && sync_config(s)){
        sync_battery(s, now_ms);
    }
}

static void request_states(harfa_session_t *s, uint8_t what, uint32_t now_ms){
    if (!has_cap(s, HARFA_CAP_BATTERY)){
        what &= (uint8_t)~HARFA_STATE_BATTERY;
    }
    s->requested_states |= what;
    harfa_session_poll(s, now_ms);
}

void harfa_session_string_played(harfa_session_t *s, uint8_t string_id, uint16_t t_ms){
    harfa_msg_t msg = {0};

    if (!s->active || string_id >= HARFA_STRING_COUNT){
        return;
    }

    (void)sync_config(s);
    msg.type = HARFA_MSG_STRING_EVENT;
    msg.body.string_event.string_id = string_id;
    msg.body.string_event.midi = harfa_effective_midi(&s->sent_config, string_id);
    msg.body.string_event.t_ms = t_ms;
    (void)harfa_link_send(s->link, &msg);
}

void harfa_session_hardware_error(harfa_session_t *s){
    if (s->active){
        send_error(s, HARFA_STATUS_INTERNAL, 0xFFu, 0xFFu);
    }
}

static void start_session(harfa_session_t *s, const harfa_hello_t *hello, uint32_t now_ms){
    uint8_t own_minor = s->cfg.device_info.proto_minor;

    end_session(s);
    leds_off(s);
    harfa_link_reset_session(s->link);
    s->active = true;
    s->proto_minor = hello->proto_minor < own_minor ? hello->proto_minor : own_minor;

    send_device_info(s);
    request_states(s, HARFA_STATE_CONFIG | HARFA_STATE_BATTERY, now_ms);
}

static void start_lesson(harfa_session_t *s, uint16_t total_steps){
    s->lesson.active = true;
    s->lesson.paused = false;
    s->lesson.total_steps = total_steps;
    s->lesson.step_mask = 0;
    leds_off(s);
}

static void end_lesson(harfa_session_t *s){
    memset(&s->lesson, 0, sizeof(s->lesson));
    leds_off(s);
}

static harfa_status_t set_step(harfa_session_t *s, const harfa_lesson_step_t *step){
    if (step->index >= s->lesson.total_steps){
        return HARFA_STATUS_INVALID_ARGUMENT;
    }
    s->lesson.step_mask = step->mask;
    if (!s->lesson.paused){
        s->cfg.set_leds(step->mask, HARFA_LED_MODE_STEADY);
    }
    return HARFA_STATUS_OK;
}

static void apply_result(harfa_session_t *s, uint8_t result){
    if (result == HARFA_LESSON_COMPLETE){
        s->lesson.step_mask = 0;
        leds_off(s);
    }
    s->cfg.lesson_feedback(result);
}

static void set_paused(harfa_session_t *s, bool paused){
    if (paused == s->lesson.paused){
        return;
    }
    s->lesson.paused = paused;
    s->cfg.set_leds(paused ? 0u : s->lesson.step_mask, HARFA_LED_MODE_STEADY);
}

static harfa_status_t execute_lesson_command(harfa_session_t *s, const harfa_msg_t *msg){
    if (!has_cap(s, HARFA_CAP_LESSON)){
        return HARFA_STATUS_UNKNOWN_TYPE;
    }
    if (msg->type == HARFA_MSG_LESSON_START){
        start_lesson(s, msg->body.lesson_start.total_steps);
        return HARFA_STATUS_OK;
    }
    if (msg->type == HARFA_MSG_LESSON_END){
        end_lesson(s);
        return HARFA_STATUS_OK;
    }
    if (!s->lesson.active){
        return HARFA_STATUS_NOT_READY;
    }

    switch (msg->type){
    case HARFA_MSG_LESSON_STEP:
        return set_step(s, &msg->body.lesson_step);
    case HARFA_MSG_LESSON_RESULT:
        apply_result(s, msg->body.lesson_result.result);
        return HARFA_STATUS_OK;
    case HARFA_MSG_LESSON_PAUSE:
        set_paused(s, msg->body.lesson_pause.paused == HARFA_LESSON_PAUSE);
        return HARFA_STATUS_OK;
    default:
        return HARFA_STATUS_UNKNOWN_TYPE;
    }
}

static harfa_status_t execute_command(harfa_session_t *s, const harfa_msg_t *msg, uint32_t now_ms){
    switch (msg->type){
    case HARFA_MSG_STATE_REQUEST:
        request_states(s, msg->body.state_request.what, now_ms);
        return HARFA_STATUS_OK;
    case HARFA_MSG_LED_SET:
        if (!has_cap(s, HARFA_CAP_LEDS)){
            return HARFA_STATUS_UNKNOWN_TYPE;
        }
        s->cfg.set_leds(msg->body.led_set.mask, msg->body.led_set.mode);
        return HARFA_STATUS_OK;
    case HARFA_MSG_LESSON_START:
    case HARFA_MSG_LESSON_STEP:
    case HARFA_MSG_LESSON_RESULT:
    case HARFA_MSG_LESSON_END:
    case HARFA_MSG_LESSON_PAUSE:
        return execute_lesson_command(s, msg);
    default:
        return HARFA_STATUS_UNKNOWN_TYPE;
    }
}

static harfa_status_t process_frame(harfa_session_t *s, const uint8_t *frame, size_t len, uint32_t now_ms){
    harfa_msg_t msg;
    harfa_status_t status;

    if (len < HARFA_HEADER_SIZE){
        return HARFA_STATUS_MALFORMED;
    }

    status = harfa_decode(frame, len, &msg);
    if (status == HARFA_STATUS_UNSUPPORTED_VERSION){
        send_error(s, status, frame[HARFA_OFF_SEQ], frame[HARFA_OFF_TYPE]);
        return status;
    }

    if (frame[HARFA_OFF_TYPE] == HARFA_MSG_HELLO){
        if (status != HARFA_STATUS_OK){
            return HARFA_STATUS_MALFORMED;
        }
        start_session(s, &msg.body.hello, now_ms);
        return HARFA_STATUS_OK;
    }

    if (!s->active){
        return HARFA_STATUS_NOT_READY;
    }
    if (status != HARFA_STATUS_OK){
        return status;
    }
    return execute_command(s, &msg, now_ms);
}

uint8_t harfa_session_on_rx(harfa_session_t *s, const uint8_t *frame, size_t len, uint32_t now_ms){
    return harfa_status_to_att_error((uint8_t)process_frame(s, frame, len, now_ms));
}
