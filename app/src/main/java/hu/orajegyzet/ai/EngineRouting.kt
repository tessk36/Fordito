package hu.orajegyzet.ai

import hu.orajegyzet.data.ProcessingMode

/**
 * Mi hol fusson (1.3) – tiszta logika, Android nélkül, így tesztelhető.
 * A mód dönt; csendes átváltás nincs: ha a módhoz hálózat vagy kulcs kell és nincs, azt a terv jelzi.
 */
object EngineRouting {

    enum class Step { LOCAL, GEMINI, WAIT_NETWORK, NEED_KEY }

    data class Plan(val transcript: Step, val summary: Step)

    fun plan(mode: ProcessingMode, hasApiKey: Boolean, network: Boolean, hideNames: Boolean = false): Plan {
        val cloud = when {
            !hasApiKey -> Step.NEED_KEY
            !network -> Step.WAIT_NETWORK
            else -> Step.GEMINI
        }
        return when (mode) {
            ProcessingMode.OFFLINE -> Plan(Step.LOCAL, Step.LOCAL)
            ProcessingMode.HYBRID -> Plan(Step.LOCAL, cloud)
            ProcessingMode.ONLINE -> Plan(if (hideNames) Step.LOCAL else cloud, cloud)   // hangból nem lehet nevet kitakarni
        }
    }

    /** Ami a választott mód használatához még hiányzik (üres = használatra kész). */
    fun missing(
        mode: ProcessingMode, hasApiKey: Boolean, whisperInstalled: Boolean, gemmaInstalled: Boolean, summary: Boolean,
        hideNames: Boolean = false
    ): List<String> = buildList {
        if ((mode != ProcessingMode.ONLINE || hideNames) && !whisperInstalled) add("Whisper-modell")
        if (mode == ProcessingMode.OFFLINE && summary && !gemmaInstalled) add("Gemma-modell")
        if ((mode == ProcessingMode.ONLINE || (mode == ProcessingMode.HYBRID && summary)) && !hasApiKey) add("Gemini API-kulcs")
    }
}
