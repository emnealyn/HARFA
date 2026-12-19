#include "harfa_link.h"
#include <string.h>

static void reset(harfa_link_t *l){
    l->count = 0;
    l->tx_seq = 0;
    l->notify_enabled = false;
    l->tx_blocked = false;
}

void harfa_link_init(harfa_link_t *l){
    reset(l);
    l->connected = false;
}

void harfa_link_on_connect(harfa_link_t *l){
    reset(l);
    l->connected = true;
}

void harfa_link_on_disconnect(harfa_link_t *l){
    reset(l);
    l->connected = false;
}

void harfa_link_on_cccd(harfa_link_t *l, bool enabled){
    l->notify_enabled = enabled;
    if (!enabled){
        l->count = 0;
    }
}

void harfa_link_on_tx_busy(harfa_link_t *l){
    l->tx_blocked = true;
}

void harfa_link_on_tx_pool_available(harfa_link_t *l){
    l->tx_blocked = false;
}

static void remove_at(harfa_link_t *l, uint8_t index){
    memmove(&l->queue[index], &l->queue[index + 1u],
            (size_t)(l->count - 1u - index) * sizeof(l->queue[0]));
    l->count--;
}

static bool drop_oldest_string_event(harfa_link_t *l){
    uint8_t i;

    for (i = 0; i < l->count; i++){
        if (l->queue[i].type == HARFA_MSG_STRING_EVENT){
            remove_at(l, i);
            return true;
        }
    }
    return false;
}

bool harfa_link_send(harfa_link_t *l, const harfa_msg_t *msg){
    harfa_msg_t m;
    harfa_link_frame_t frame;
    size_t len;

    if (!l->connected || !l->notify_enabled){
        return false;
    }

    m = *msg;
    m.seq = l->tx_seq;
    len = harfa_encode(&m, frame.data, sizeof(frame.data));
    if (len == 0){
        return false;
    }
    frame.len = (uint8_t)len;
    frame.type = (uint8_t)m.type;

    if (l->count == HARFA_LINK_QUEUE_CAP && !drop_oldest_string_event(l)){
        if (m.type == HARFA_MSG_STRING_EVENT){
            l->tx_seq++;
        }
        return false;
    }

    l->queue[l->count] = frame;
    l->count++;
    l->tx_seq++;
    return true;
}

const harfa_link_frame_t *harfa_link_peek(const harfa_link_t *l){
    if (l->count == 0 || !l->notify_enabled || l->tx_blocked){
        return NULL;
    }
    return &l->queue[0];
}

void harfa_link_pop(harfa_link_t *l){
    if (l->count > 0){
        remove_at(l, 0);
    }
}

uint8_t harfa_link_on_rx(harfa_link_t *l, const uint8_t *frame, size_t len){
    harfa_msg_t msg;
    harfa_status_t status = harfa_decode(frame, len, &msg);

    if (status == HARFA_STATUS_UNSUPPORTED_VERSION){
        harfa_msg_t err = {0};
        err.type = HARFA_MSG_ERROR;
        err.body.error.code = HARFA_STATUS_UNSUPPORTED_VERSION;
        err.body.error.ref_seq = frame[HARFA_OFF_SEQ];
        err.body.error.ref_type = frame[HARFA_OFF_TYPE];
        (void)harfa_link_send(l, &err);
    }

    if (status == HARFA_STATUS_OK){
        status = HARFA_STATUS_NOT_READY;
    }
    return harfa_status_to_att_error((uint8_t)status);
}

void harfa_format_adv_name(uint32_t device_id, char out[HARFA_ADV_NAME_LEN + 1]){
    static const char hex[] = "0123456789ABCDEF";
    uint16_t id = (uint16_t)(device_id & 0xFFFFu);

    memcpy(out, "HARFA-", 6);
    out[6] = hex[(id >> 12) & 0xFu];
    out[7] = hex[(id >> 8) & 0xFu];
    out[8] = hex[(id >> 4) & 0xFu];
    out[9] = hex[id & 0xFu];
    out[10] = '\0';
}
