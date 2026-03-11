package com.lingyun.sensact.runtime.capability

interface CapabilityRegistry {
    fun handlerFor(capabilityKey: String): CapabilityHandler?
    fun handlers(): List<CapabilityHandler>
}

class DefaultCapabilityRegistry(
    private val handlerList: List<CapabilityHandler>,
) : CapabilityRegistry {

    override fun handlerFor(capabilityKey: String): CapabilityHandler? =
        handlerList.firstOrNull { it.descriptor.capabilityKey == capabilityKey }

    override fun handlers(): List<CapabilityHandler> = handlerList
}
