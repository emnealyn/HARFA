#include "harfa_device.h"

#include "stm32wbxx_ll_system.h"

uint32_t harfa_device_id(void){
    return LL_FLASH_GetUDN();
}