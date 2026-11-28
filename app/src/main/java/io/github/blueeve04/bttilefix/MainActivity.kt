package io.github.blueeve04.bttilefix

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { App() }
    }
}

private const val GITHUB_URL = "https://github.com/BlueEve04"
private const val MARI0US_URL =
    "https://www.coolapk.com/feed/68806312?s=OTAyYTQwMWIxYTI1MDJlZzZiMGFiN2Vlega1661"

@Composable
private fun App() {
    val context = LocalContext.current
    val versionName = remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull().orEmpty()
    }

    val launcherAlias = remember {
        ComponentName(context, "${context.packageName}.LauncherAlias")
    }
    var iconHidden by remember {
        mutableStateOf(
            context.packageManager.getComponentEnabledSetting(launcherAlias) ==
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        )
    }

    val dark = isSystemInDarkTheme()
    MiuixTheme(colors = if (dark) darkColorScheme() else lightColorScheme()) {
        Scaffold(
            topBar = { SmallTopAppBar(title = "BT 磁贴修复") },
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Card {
                    BasicComponent(
                        title = "状态",
                        summary = "已启用：静态注入修改后的 DetailPanelTilesDelegate（bt → hotspot）",
                    )
                    BasicComponent(
                        title = "作用域",
                        summary = "已内置：系统界面组件（miui.systemui.plugin）/ 系统界面",
                    )
                }

                Card {
                    BasicComponent(
                        title = "生效方式",
                        summary = "安装或更新模块后需重启系统界面（或重启手机）",
                    )
                    BasicComponent(
                        title = "说明",
                        summary = "模块内置 patch.dex，在插件 ClassLoader 创建时插入到最前面，直接加载修改后的类字节码；不 hook createTiles/createTile，避免影响展开动画。",
                    )
                    BasicComponent(
                        title = "版本",
                        summary = versionName,
                    )
                }

                Card {
                    BasicComponent(
                        title = "隐藏桌面图标",
                        summary = if (iconHidden) {
                            "已隐藏；可用 adb 打开：adb shell am start -n ${context.packageName}/.MainActivity"
                        } else {
                            "隐藏后仍可从 LSPosed 管理，或用 adb 打开本页"
                        },
                        endActions = {
                            Switch(
                                checked = iconHidden,
                                onCheckedChange = { hide ->
                                    context.packageManager.setComponentEnabledSetting(
                                        launcherAlias,
                                        if (hide) {
                                            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                                        } else {
                                            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                                        },
                                        PackageManager.DONT_KILL_APP,
                                    )
                                    iconHidden = hide
                                    if (hide) {
                                        Toast.makeText(
                                            context,
                                            "桌面图标已隐藏；用 adb 或 LSPosed 打开本页可恢复",
                                            Toast.LENGTH_LONG,
                                        ).show()
                                    }
                                },
                            )
                        },
                    )
                }

                Card {
                    BasicComponent(
                        title = "BlueEve",
                        summary = "作者 · github.com/BlueEve04",
                        startAction = {
                            Image(
                                painter = painterResource(R.drawable.avatar),
                                contentDescription = "BlueEve",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape),
                            )
                        },
                        onClick = {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(GITHUB_URL))
                            )
                        },
                    )
                }

                Card {
                    BasicComponent(
                        title = "Mari0us",
                        summary = "致谢 · 酷安贴文",
                        startAction = {
                            Image(
                                painter = painterResource(R.drawable.mari0us),
                                contentDescription = "Mari0us",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(10.dp)),
                            )
                        },
                        onClick = {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(MARI0US_URL))
                            )
                        },
                    )
                }
            }
        }
    }
}
