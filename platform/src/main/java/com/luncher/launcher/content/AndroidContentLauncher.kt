package com.luncher.launcher.content

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import com.luncher.domain.content.ContentLauncher
import com.luncher.domain.content.ContentProgram
import java.net.URISyntaxException

/** Opens a published VIEW action in its owner only, rebuilding rather than forwarding its intent. */
class AndroidContentLauncher(context: Context) : ContentLauncher {

    private val context = context.applicationContext

    override fun open(program: ContentProgram): Boolean {
        if (!validContentPackage(program.packageName) || program.intentUri.length > 8_192) return false
        return try {
            val parsed = Intent.parseUri(program.intentUri, Intent.URI_INTENT_SCHEME)
            if (parsed.action != Intent.ACTION_VIEW || parsed.selector != null) return false
            if (parsed.`package` != null && parsed.`package` != program.packageName) return false
            val component = parsed.component
            if (component != null && !publishedActivity(component, program.packageName)) return false
            val data = parsed.data
            if (data == null) {
                // Published explicit activities sometimes identify the video entirely in extras.
                if (component == null) return false
            } else {
                val scheme = data.scheme?.lowercase(java.util.Locale.ROOT) ?: return false
                if (scheme in REFUSED_SCHEMES || !SCHEME.matches(scheme)) return false
            }
            // No selector, ClipData, supplied task/URI-grant flags or embedded objects. Keep a
            // validated explicit target: making it implicit can open a different activity.
            val safe = Intent(Intent.ACTION_VIEW)
                .setDataAndType(data, parsed.type)
                .setPackage(program.packageName)
                .setComponent(component)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val extras = parsed.extras
            if (extras != null) {
                if (extras.size() > MAX_EXTRAS) return false
                copyScalars(extras, safe)
            }
            context.startActivity(safe)
            true
        } catch (_: URISyntaxException) {
            false
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        } catch (_: PackageManager.NameNotFoundException) {
            false
        } catch (_: RuntimeException) {
            // Malformed URI encodings and vendor resolver failures must not crash the home.
            false
        }
    }

    private fun publishedActivity(component: ComponentName, owner: String): Boolean {
        if (component.packageName != owner) return false
        val activity = context.packageManager.getActivityInfo(component, 0)
        return activity.packageName == owner && activity.exported && activity.enabled && activity.applicationInfo?.enabled == true
    }

    // Bundle.get is needed to whitelist the actual scalar type on API 22 too. Never forward
    // Parcelable, Serializable, arrays, nested Bundles, Uris, Intents or binder objects.
    @Suppress("DEPRECATION")
    private fun copyScalars(extras: Bundle, target: Intent) {
        for (key in extras.keySet()) {
            // TV deep links use this boolean to request playback, not to route an intent.
            if (key == START_PLAYBACK) {
                (extras.get(key) as? Boolean)?.let { target.putExtra(key, it) }
                continue
            }
            // Framework/browser control extras can redirect a launch or spoof its origin.
            if (key.isBlank() || key.length > MAX_KEY || key.startsWith("android.", ignoreCase = true) ||
                key.startsWith("com.android.", ignoreCase = true) || key.equals("browser_fallback_url", ignoreCase = true)
            ) continue
            when (val value = extras.get(key)) {
                is String -> if (value.length <= MAX_STRING) target.putExtra(key, value)
                is Boolean -> target.putExtra(key, value)
                is Byte -> target.putExtra(key, value)
                is Short -> target.putExtra(key, value)
                is Char -> target.putExtra(key, value)
                is Int -> target.putExtra(key, value)
                is Long -> target.putExtra(key, value)
                is Float -> if (value.isFinite()) target.putExtra(key, value)
                is Double -> if (value.isFinite()) target.putExtra(key, value)
            }
        }
    }

    private companion object {
        const val MAX_EXTRAS = 64
        const val MAX_KEY = 256
        const val MAX_STRING = 4_096
        const val START_PLAYBACK = "android.intent.extra.START_PLAYBACK"
        val SCHEME = Regex("[a-z][a-z0-9+.-]*")
        val REFUSED_SCHEMES = setOf("file", "javascript", "data", "intent", "android-app", "about", "blob", "package")
    }
}
