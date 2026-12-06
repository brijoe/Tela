package app.tela

import android.os.Bundle
import android.content.Intent
import android.view.KeyEvent
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import app.tela.ui.TelaRoot
import app.tela.ui.theme.TelaTheme

class MainActivity : AppCompatActivity() {
    private companion object {
        const val SHARE_PROCESS = "tela-share-process"
        const val SHARE_PENDING = "tela-share-pending"
    }

    /**
     * 遥控页接管手机音量键：返回 true 表示这次按键已经被电视音量消费掉。
     */
    var volumeHandler: ((Boolean) -> Boolean)? = null

    private var volumeKeyConsumed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val container = (application as TelaApp).container
        if (savedInstanceState == null) {
            container.shares.receive(intent)
        } else if (savedInstanceState.getInt(SHARE_PROCESS, -1) != android.os.Process.myPid() &&
            (savedInstanceState.getBoolean(SHARE_PENDING) || intent?.action == Intent.ACTION_SEND || intent?.action == Intent.ACTION_SEND_MULTIPLE)) {
            container.shares.expiredAfterProcessDeath()
        }
        setContent {
            TelaTheme {
                TelaRoot(container)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        (application as TelaApp).container.shares.receive(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt(SHARE_PROCESS, android.os.Process.myPid())
        outState.putBoolean(SHARE_PENDING, (application as TelaApp).container.shares.state.value.current != null)
        super.onSaveInstanceState(outState)
    }

    override fun onStart() {
        super.onStart()
        (application as TelaApp).container.connectionHealth.setForeground(true)
    }

    override fun onStop() {
        (application as TelaApp).container.connectionHealth.setForeground(false)
        super.onStop()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            val consumed = volumeHandler?.invoke(keyCode == KeyEvent.KEYCODE_VOLUME_UP) == true
            volumeKeyConsumed = consumed
            if (consumed) return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            if (volumeKeyConsumed) {
                volumeKeyConsumed = false
                return true
            }
        }
        return super.onKeyUp(keyCode, event)
    }
}
