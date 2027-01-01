package dev.motty

import android.app.Application
import dev.motty.data.AppSettings
import dev.motty.theme.Themes
import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.security.Security

class MottyApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // Android registers a stripped-down Bouncy Castle as "BC". sshj looks the provider up by
        // that name and would miss Ed25519 and X25519, so swap in the full library.
        Security.removeProvider(BouncyCastleProvider.PROVIDER_NAME)
        Security.addProvider(BouncyCastleProvider())
        AppSettings.init(this)
        Themes.init(this)
    }
}
