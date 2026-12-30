package com.kineticafeel.shortdrama.ad.renderer

import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.LayoutRes
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.i18n.appLocalizedContext
import com.remax.ads.NativeLayout
import com.remax.ads.NativeRenderer

/** 复用带广告标识槽的宿主布局，各平台适配器负责素材、点击区域和平台原生视图绑定。 */
internal object RemaxAdRenderers {
    /** 首页和播放器共用原来的 72dp 紧凑卡片。 */
    val compact = renderer(R.layout.layout_native_ads)

    /** 插屏改道的原生页保留媒体区与底部操作栏。 */
    val fullscreen = renderer(R.layout.layout_fullscreen_native_ad)

    private fun renderer(@LayoutRes layout: Int) = NativeRenderer { context ->
        val root = LayoutInflater.from(context).cloneInContext(context.appLocalizedContext())
            .inflate(layout, null) as ViewGroup
        // 无父容器 inflate 会丢失根节点尺寸，交给各平台包装前恢复卡片或全屏高度。
        val height = if (layout == R.layout.layout_native_ads) {
            ViewGroup.LayoutParams.WRAP_CONTENT
        } else {
            ViewGroup.LayoutParams.MATCH_PARENT
        }
        root.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height)
        NativeLayout(
            root = root,
            title = root.findViewById(R.id.tv_ad_title),
            description = root.findViewById(R.id.tv_ad_description),
            icon = root.findViewById(R.id.iv_ad_icon),
            // 紧凑卡片不挂载媒体区，适配器据此跳过媒体绑定，防止撑高广告条。
            media = root.findViewById<FrameLayout>(R.id.fl_ad_media) ?: FrameLayout(context),
            action = root.findViewById(R.id.btn_ad_cta),
            logoContainer = root.findViewById(R.id.fl_ad_logo),
        )
    }
}
