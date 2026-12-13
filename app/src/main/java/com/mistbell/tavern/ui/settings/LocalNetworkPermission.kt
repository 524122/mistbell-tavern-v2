package com.mistbell.tavern.ui.settings

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.mistbell.tavern.network.LocalEndpoint

/** Android 16 起才有「本地网络访问」权限。 */
private const val LOCAL_NETWORK_SDK = 36

/**
 * 存本机或局域网的端点时，把「本地网络访问」权限要过来。
 *
 * Android 16 起这类地址要运行时权限：没有就一条连接超时，
 * 界面上看不出是权限的事。已经在别处给过的话系统直接返回已授权。
 */
@Composable
internal fun rememberLocalNetworkRequest(): (String) -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    return remember(launcher) {
        { address ->
            if (Build.VERSION.SDK_INT >= LOCAL_NETWORK_SDK && LocalEndpoint.isLocal(address)) {
                launcher.launch(LocalEndpoint.PERMISSION)
            }
        }
    }
}
