package platform

import core.DeliveryResult
import core.EqInstance
import core.VirtualKey

/** Delivers a key to one EQ instance without changing focus (technical design §6). */
interface BackgroundKeySender {
    /**
     * Sends [key] to [instance]. Never throws. [DeliveryResult.API_CALL_SUCCEEDED]
     * only means the API accepted the call, not that the game processed the key.
     */
    fun sendKey(instance: EqInstance, key: VirtualKey): DeliveryResult
}
