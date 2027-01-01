package hu.orajegyzet.ui

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import android.os.SystemClock
import android.view.WindowManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.withResumed

/**
 * Zárolás (1.5.5): az app megnyitásához a telefon ujjlenyomata vagy képernyőzára kell.
 * Az ellenőrzést az Android végzi, az app semmilyen kódot nem lát és nem tárol.
 */
object AppLock {
    /** Ennyi ideig lehet kilépni (fájlválasztó, hívás) újbóli feloldás nélkül. */
    const val GRACE_MS = 60_000L

    /** Az app indulásakor mindig zárva. */
    var locked by mutableStateOf(true)
        private set
    private var leftAt = 0L

    fun expired(leftAt: Long, now: Long) = leftAt > 0 && now - leftAt >= GRACE_MS

    fun left() { if (!locked) leftAt = SystemClock.elapsedRealtime() }
    fun returned() { if (expired(leftAt, SystemClock.elapsedRealtime())) locked = true; leftAt = 0 }

    /** Képernyőzár nélküli telefonon nincs mivel feloldani, ott nem zárunk. */
    fun available(ctx: Context) = ctx.getSystemService(KeyguardManager::class.java).isDeviceSecure

    /** Az alkalmazásváltóban ne látszódjon a tartalom; képernyőképet továbbra is lehet készíteni. */
    fun hideInRecents(a: Activity, hide: Boolean) {
        if (android.os.Build.VERSION.SDK_INT >= 33) a.setRecentsScreenshotEnabled(!hide)
        else if (hide) a.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else a.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    fun unlocked() { locked = false; leftAt = 0 }

    fun authenticate(ctx: Context, title: String, onResult: (error: String?) -> Unit) {
        runCatching {
            BiometricPrompt.Builder(ctx).setTitle(title)
                .setAllowedAuthenticators(Authenticators.BIOMETRIC_STRONG or Authenticators.DEVICE_CREDENTIAL)
                .build()
                .authenticate(CancellationSignal(), ctx.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onResult(null)
                    override fun onAuthenticationError(code: Int, msg: CharSequence) = onResult(msg.toString().ifBlank { "Nem sikerült a feloldás." })
                })
        }.onFailure { onResult(it.message ?: "Nem sikerült a feloldás.") }
    }
}

/** Külön ablak, hogy a nyitva maradt párbeszédablakokat is eltakarja. */
@Composable
fun LockScreen(activity: Activity) {
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    fun unlock() {
        if (busy) return
        busy = true; error = null
        AppLock.authenticate(activity, "AssiSten-s feloldása") { e -> busy = false; if (e == null) AppLock.unlocked() else error = e }
    }
    LaunchedEffect(Unit) { (activity as LifecycleOwner).lifecycle.withResumed { unlock() } }
    Dialog(
        onDismissRequest = { activity.moveTaskToBack(true) },
        properties = DialogProperties(dismissOnClickOutside = false, usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().padding(32.dp), Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                Text("Az AssiSten-s zárolva van", style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                error?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center) }
                Button(onClick = { unlock() }) { Text("Feloldás") }
            }
        }
    }
}
