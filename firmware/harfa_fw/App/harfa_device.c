#include "harfa_device.h"

#include "app_common.h"
#include "shci.h"
#include "stm32wbxx_ll_system.h"

bool harfa_device_stack_supported(void){
    WirelessFwInfo_t info;

    if (SHCI_GetWirelessFwInfo(&info) != SHCI_Success){
        return false;
    }
    return info.StackType == INFO_STACK_TYPE_BLE_FULL
        && info.VersionMajor == HARFA_STACK_VERSION_MAJOR
        && info.VersionMinor == HARFA_STACK_VERSION_MINOR
        && info.VersionSub == HARFA_STACK_VERSION_SUB;
}

uint32_t harfa_device_id(void){
    return LL_FLASH_GetUDN();
}

harfa_device_info_t harfa_device_info(void){
    harfa_device_info_t info = {
        .proto_major = HARFA_PROTO_VERSION_MAJOR,
        .proto_minor = HARFA_PROTO_VERSION_MINOR,
        .fw_major = HARFA_FW_VERSION_MAJOR,
        .fw_minor = HARFA_FW_VERSION_MINOR,
        .fw_patch = HARFA_FW_VERSION_PATCH,
        .hw_rev = HARFA_HW_REV,
        .string_count = HARFA_STRING_COUNT,
        .caps = HARFA_DEVICE_CAPS,
        .device_id = harfa_device_id(),
    };

    return info;
}