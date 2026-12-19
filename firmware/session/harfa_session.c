#include "harfa_session.h"

static void end_session(harfa_session_t *s){
    s->active = false;
    s->proto_minor = 0;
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
    harfa_link_on_disconnect(s->link);
}

static void send_unsupported_version(harfa_session_t *s, const uint8_t *frame){
    harfa_msg_t msg = {0};

    msg.type = HARFA_MSG_ERROR;
    msg.body.error.code = HARFA_STATUS_UNSUPPORTED_VERSION;
    msg.body.error.ref_seq = frame[HARFA_OFF_SEQ];
    msg.body.error.ref_type = frame[HARFA_OFF_TYPE];
    (void)harfa_link_send(s->link, &msg);
}

static void send_device_info(harfa_session_t *s){
    harfa_msg_t msg = {0};

    msg.type = HARFA_MSG_DEVICE_INFO;
    msg.body.device_info = s->cfg.device_info;
    msg.body.device_info.proto_minor = s->proto_minor;
    (void)harfa_link_send(s->link, &msg);
}

static void send_config_state(harfa_session_t *s){
    harfa_msg_t msg = {0};

    msg.type = HARFA_MSG_CONFIG_STATE;
    s->cfg.get_config(&msg.body.config_state);
    (void)harfa_link_send(s->link, &msg);
}

static void send_battery_state(harfa_session_t *s){
    harfa_msg_t msg = {0};

    msg.type = HARFA_MSG_BATTERY_STATE;
    s->cfg.get_battery(&msg.body.battery_state);
    (void)harfa_link_send(s->link, &msg);
}

static void start_session(harfa_session_t *s, const harfa_hello_t *hello){
    uint8_t own_minor = s->cfg.device_info.proto_minor;

    end_session(s);
    harfa_link_reset_session(s->link);
    s->active = true;
    s->proto_minor = hello->proto_minor < own_minor ? hello->proto_minor : own_minor;

    send_device_info(s);
    send_config_state(s);
    if ((s->cfg.device_info.caps & HARFA_CAP_BATTERY) != 0u){
        send_battery_state(s);
    }
}

static harfa_status_t process_frame(harfa_session_t *s, const uint8_t *frame, size_t len){
    harfa_msg_t msg;
    harfa_status_t status;

    if (len < HARFA_HEADER_SIZE){
        return HARFA_STATUS_MALFORMED;
    }

    status = harfa_decode(frame, len, &msg);
    if (status == HARFA_STATUS_UNSUPPORTED_VERSION){
        send_unsupported_version(s, frame);
        return status;
    }

    if (frame[HARFA_OFF_TYPE] == HARFA_MSG_HELLO){
        if (status != HARFA_STATUS_OK){
            return HARFA_STATUS_MALFORMED;
        }
        start_session(s, &msg.body.hello);
        return HARFA_STATUS_OK;
    }

    if (!s->active){
        return HARFA_STATUS_NOT_READY;
    }
    if (status != HARFA_STATUS_OK){
        return status;
    }
    return HARFA_STATUS_UNKNOWN_TYPE;
}

uint8_t harfa_session_on_rx(harfa_session_t *s, const uint8_t *frame, size_t len){
    return harfa_status_to_att_error((uint8_t)process_frame(s, frame, len));
}
