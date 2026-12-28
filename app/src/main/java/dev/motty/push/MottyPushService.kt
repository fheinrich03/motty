package dev.motty.push

import org.unifiedpush.android.connector.FailedReason
import org.unifiedpush.android.connector.PushService
import org.unifiedpush.android.connector.data.PushEndpoint
import org.unifiedpush.android.connector.data.PushMessage

/**
 * Receives UnifiedPush events from the distributor (the ntfy app). The instance is the host id.
 * Messages carry no content; each one just means "ask this host what happened".
 */
class MottyPushService : PushService() {
    private val repository get() = PushRepository.get(this)

    override fun onNewEndpoint(endpoint: PushEndpoint, instance: String) {
        val updated = repository.update(instance) { it.copy(endpoint = endpoint.url, error = null) }
        // A first endpoint is paired by the push screen, which can ask for a password. A changed
        // one of a paired host is re-paired in the background (key logins only).
        if (updated.pairedEndpoint != null && !updated.isPaired) WakeWorker.enqueue(this, instance, repair = true)
    }

    override fun onMessage(message: PushMessage, instance: String) {
        WakeWorker.enqueue(this, instance)
    }

    override fun onRegistrationFailed(reason: FailedReason, instance: String) {
        repository.update(instance) { it.copy(error = "Push registration failed: $reason") }
    }

    override fun onUnregistered(instance: String) {
        repository.update(instance) { it.copy(endpoint = null, error = "The push service dropped this host; enable it again.") }
    }
}
