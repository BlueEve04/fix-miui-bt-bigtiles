package io.github.blueeve04.hotspottile

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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

@Composable
private fun App() {
    val context = LocalContext.current
    val prefs = remember {
        context.getSharedPreferences(Prefs.GROUP, Context.MODE_PRIVATE)
    }
    var enabled by remember {
        mutableStateOf(prefs.getBoolean(Prefs.ENABLED, true))
    }
    val versionName = remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull().orEmpty()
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
                        title = "启用修复",
                        summary = "把二级详情面板的 bt 小磁贴 spec 换掉（使用 hotspot），避开 bt 动画问题",
                        endActions = {
                            Switch(
                                checked = enabled,
                                onCheckedChange = { checked ->
                                    enabled = checked
                                    prefs.edit().putBoolean(Prefs.ENABLED, checked).apply()
                                },
                            )
                        },
                    )
                    BasicComponent(
                        title = "作用域",
                        summary = "已内置：系统界面组件（miui.systemui.plugin）/ 系统界面",
                    )
                }

                Card {
                    BasicComponent(
                        title = "生效方式",
                        summary = "切换后需重启系统界面生效；安装或更新模块后同样需要重启系统界面",
                    )
                    BasicComponent(
                        title = "说明",
                        summary = "只改副面板里硬编码创建的那一张 bt 小磁贴的 spec，主面板的蓝牙卡片不受影响。适用于 HyperOS 3 系统界面组件 18.3.x。",
                    )
                    BasicComponent(
                        title = "版本",
                        summary = versionName,
                    )
                }
            }
        }
    }
}
