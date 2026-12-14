package app.lumen.player.downloads

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** P1-3 WorkManager 恢复：约束策略纯逻辑。 */
class DownloadWorkPolicyTest {

    @Test
    fun wifiOnlyStrengthensNetworkConstraint() {
        val online = DownloadWork.policy(wifiOnly = false)
        assertTrue(online.requiresNetwork)
        assertFalse(online.unmeteredOnly)
        assertTrue(online.requiresBatteryNotLow)

        val wifi = DownloadWork.policy(wifiOnly = true)
        assertTrue(wifi.requiresNetwork)
        // 开启「仅 Wi-Fi 下载」时必须要求非计费网络
        assertTrue(wifi.unmeteredOnly)
        assertTrue(wifi.requiresBatteryNotLow)
    }
}
