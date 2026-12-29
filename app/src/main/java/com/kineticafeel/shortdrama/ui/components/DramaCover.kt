package com.kineticafeel.shortdrama.ui.components

import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import coil.request.ImageRequest

/** 封面占位底色（图片加载中 / 失败时露出的颜色）。 */
private val CoverPlaceholder = Color(0xFF1A1A1A)

/**
 * 统一的网络封面图（Coil）。所有短剧封面/轮播/播放背景都走这里，
 * 自带占位底色与淡入，URL 为空时只显示底色。
 */
@Composable
fun DramaCover(
    url: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    alignment: Alignment = Alignment.Center,
) {
    AsyncImage(
        model = ImageRequest.Builder(LocalContext.current)
            .data(url.ifBlank { null })
            .crossfade(true)
            .build(),
        contentDescription = contentDescription,
        modifier = modifier.background(CoverPlaceholder),
        contentScale = contentScale,
        alignment = alignment,
    )
}
