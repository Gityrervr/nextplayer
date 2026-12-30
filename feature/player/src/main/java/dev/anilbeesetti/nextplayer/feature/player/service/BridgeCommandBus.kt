package dev.anilbeesetti.nextplayer.feature.player.service

data class BridgeCommand(
    val cmd: String,
    val ms: Long? = null,
    val deltaMs: Long? = null,
    val dir: Int? = null,
    val speed: Float? = null,
    val on: Boolean? = null,
    val preset: String? = null,
    val aMs: Long? = null,
    val bMs: Long? = null,
    val clear: Boolean = false,
    val mb: Int? = null,
    val label: String? = null,
    val uri: String? = null,
    val posMs: Long? = null,
    val displayId: Int? = null,
)

object BridgeCommandBus {
    @Volatile
    var handler: ((BridgeCommand) -> Unit)? = null
}
