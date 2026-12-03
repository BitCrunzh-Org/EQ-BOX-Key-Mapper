package platform

import core.EqInstance
import core.EqProcess
import core.InstanceDiscovery

/** Lists running EQ clients (technical design §6). Implemented with JNA in `platform.windows`. */
interface EqInstanceProvider {
    /** Every matching process with all its top-level windows (AC-1, AC-2). */
    fun findProcesses(): List<EqProcess>

    /** One [EqInstance] per top-level window; derived from [findProcesses]. */
    fun findInstances(): List<EqInstance> = InstanceDiscovery.instances(findProcesses())
}
