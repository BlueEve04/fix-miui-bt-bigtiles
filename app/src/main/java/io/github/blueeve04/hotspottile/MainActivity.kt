package io.github.blueeve04.hotspottile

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
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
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
            }
        }
    }
}
