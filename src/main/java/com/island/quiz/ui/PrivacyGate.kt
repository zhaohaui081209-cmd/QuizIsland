package com.island.quiz.ui

import android.app.Activity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 首启隐私同意门禁（应用商店合规硬要求）：
 * - 未同意前，MainActivity 不启动局域网服务、不申请通知权限、不进任何页面
 * - 「不同意并退出」直接结束进程，绝不后台驻留
 * - 同意状态存 quiz_settings / privacy_agreed
 */
@Composable
fun PrivacyGate(onAgree: () -> Unit) {
    val context = LocalContext.current
    var showFull by remember { mutableStateOf(false) }

    if (showFull) {
        PrivacyPolicyPage(onBack = { showFull = false }, highlightBack = true)
        return
    }

    val entrance = remember { MutableTransitionState(false).apply { targetState = true } }
    AnimatedVisibility(
        visibleState = entrance,
        enter = fadeIn(tween(420, easing = EaseNav)) +
                slideInVertically(tween(460, easing = EaseNav)) { it / 14 }
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(56.dp))
            // 品牌区：岛灵形象 + 欢迎语（与登录页同一套视觉）
            BuddyFigure(Modifier.size(84.dp))
            Spacer(Modifier.height(18.dp))
            Text("欢迎使用刷题岛", color = TextPrimary, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text("在开始前，请阅读并同意以下条款", color = TextSecondary, fontSize = 13.sp)
            Spacer(Modifier.height(22.dp))

            GlassCard(Modifier.fillMaxWidth(), corner = 24.dp, innerPadding = 20.dp) {
                Text(
                    "为了向你提供刷题、学习统计与 AI 答疑服务，我们需要：",
                    color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(12.dp))
                PolicyBullet("将题库、答题记录、收藏与学习进度保存在你的设备本地")
                PolicyBullet("在你登录后，将题库与刷题记录同步到你的云端账号")
                PolicyBullet("使用麦克风权限进行语音提问（识别默认在本机完成）")
                PolicyBullet("保存你自行填写的 API Key，仅存于本机、绝不上传")
                Spacer(Modifier.height(12.dp))
                Text(
                    "本应用不含广告、不集成任何第三方统计 SDK、不向任何无关方出售或共享你的数据。",
                    color = TextSecondary, fontSize = 12.sp, lineHeight = 18.sp
                )
            }
            Spacer(Modifier.height(14.dp))
            Text(
                "查看完整《刷题岛隐私政策》",
                color = AccentBlue, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.clickable { showFull = true }
            )
            Spacer(Modifier.height(26.dp))

            // 同意：主按钮样式与登录页一致
            GlassCard(
                Modifier.fillMaxWidth().height(52.dp), corner = 16.dp,
                baseAlpha = 0.14f, innerPadding = 0.dp, onClick = onAgree
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("同意并继续", color = AccentBlue, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Spacer(Modifier.height(10.dp))
            GlassCard(
                Modifier.fillMaxWidth().height(46.dp), corner = 16.dp,
                baseAlpha = 0.04f, innerPadding = 0.dp,
                onClick = { (context as? Activity)?.finishAffinity() }
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("不同意并退出", color = TextSecondary, fontSize = 14.sp)
                }
            }
            Spacer(Modifier.height(40.dp))
        }
    }
}

@Composable
private fun PolicyBullet(text: String) {
    Text(
        "·  $text",
        color = TextSecondary, fontSize = 13.sp, lineHeight = 20.sp,
        modifier = Modifier.padding(vertical = 3.dp)
    )
}

/** 完整隐私政策页：门禁的「查看完整政策」和设置的入口共用一份文案 */
@Composable
fun PrivacyPolicyPage(onBack: () -> Unit, highlightBack: Boolean = false) {
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(20.dp))
        TopBar(if (highlightBack) "隐私政策" else "隐私政策", onBack)
        Spacer(Modifier.height(16.dp))
        PrivacyPolicyBody()
        Spacer(Modifier.height(40.dp))
    }
}

@Composable
private fun PrivacyPolicyBody() {
    // TODO 上架前：把「联系我们」里的邮箱换成你的真实联系邮箱
    Text("《刷题岛隐私政策》", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(4.dp))
    Text(
        "更新日期：2026年11月8日",
        color = TextSecondary.copy(alpha = 0.7f), fontSize = 11.sp
    )
    Spacer(Modifier.height(16.dp))

    PolicySection("一、我们收集哪些信息")
    PolicyPara("1. 本地数据：你导入的题库、答题记录、收藏、学习统计、课本阅读进度、偏好设置，全部保存在你的设备本地（应用私有存储空间）。")
    PolicyPara("2. 账号信息：你注册时提供的电子邮箱地址，仅用于账号识别与云端同步，不用于任何营销用途。")
    PolicyPara("3. 服务配置：你自行填写的大模型 API 地址与 API Key、语音识别服务地址，仅保存在本机应用私有目录，不随题库同步、不写入任何日志、不上传到我们的服务器。")

    PolicySection("二、语音功能如何处理你的声音")
    PolicyPara("语音提问的识别默认在你设备上离线完成（内置离线识别引擎），音频不会离开手机。仅当你主动配置云端识别服务时，相关音频数据才会发送至你自己指定的服务，与开发者无关。麦克风权限仅在你主动长按岛灵时使用，平时不录音。")

    PolicySection("三、云端同步")
    PolicyPara("仅在你注册并登录后，你主动触发同步时，题库与刷题记录才会加密传输至云端存储。你随时可以停止同步，卸载应用即可清除全部本地数据。")

    PolicySection("四、局域网控制台")
    PolicyPara("应用提供「电脑端管理题库」能力：仅在手机与电脑处于同一局域网、且你已确认配对绑定的情况下，被绑定的电脑才能管理题库。配对完全在本地网络进行，不经过任何第三方服务器。")

    PolicySection("五、权限用途")
    PolicyPara("· 录音权限（RECORD_AUDIO）：仅用于语音提问。")
    PolicyPara("· 通知权限（POST_NOTIFICATIONS）：仅用于在通知栏显示刷题进度。")
    PolicyPara("· 网络权限（INTERNET）：用于云端同步、AI 问答与你配置的识别服务。")

    PolicySection("六、我们不做什么")
    PolicyPara("本应用不含任何广告；不集成任何第三方统计或追踪 SDK；不收集设备标识符用于画像；不向任何无关第三方出售、出租或共享你的任何数据。")

    PolicySection("七、数据删除")
    PolicyPara("卸载应用即可删除全部本地数据。如需删除云端数据，可在登录状态下通过云端服务的账号管理功能删除，或联系我们协助处理。")

    PolicySection("八、政策更新")
    PolicyPara("我们可能适时修订本政策，修订后会在应用内提示。继续使用即视为接受修订后的内容。")

    PolicySection("九、联系我们")
    PolicyPara("对本政策有任何疑问，可通过开发者邮箱联系：island.quiz@outlook.com（上架前替换为有效邮箱）。")
}

@Composable
private fun PolicySection(title: String) {
    Spacer(Modifier.height(10.dp))
    Text(title, color = TextPrimary, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
    Spacer(Modifier.height(6.dp))
}

@Composable
private fun PolicyPara(text: String) {
    Text(text, color = TextSecondary, fontSize = 12.5.sp, lineHeight = 20.sp)
}
