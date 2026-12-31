package dev.motty.pair

import dev.motty.data.Host

/** Where "Pair with a QR code" is. */
sealed interface PairingState {
    data object Idle : PairingState

    data class Connecting(val address: String) : PairingState

    /** The host asks its user to accept this phone's key, shown here to compare. */
    data class Waiting(val hostName: String, val fingerprint: String) : PairingState

    data class Paired(val host: Host) : PairingState

    data class Failed(val message: String) : PairingState

    val busy: Boolean get() = this is Connecting || this is Waiting
}
