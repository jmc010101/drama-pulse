package com.kineticafeel.shortdrama.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.kineticafeel.shortdrama.R

/** 封面占位底色（图片加载中 / 失败时露出的颜色）。 */
private val CoverPlaceholder = Color(0xFF29191A)

/**
 * 统一的网络封面图（Coil）。所有短剧封面/轮播/播放背景都走这里，
 * 自带占位底色与淡入，失败时显示电影图标。
 */
@Composable
fun DramaCover(
    url: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    alignment: Alignment = Alignment.Center,
) {
    Box(modifier.background(CoverPlaceholder), contentAlignment = Alignment.Center) {
        var failed by remember(url) { mutableStateOf(false) }
        if (failed || url.isBlank()) {
            Image(painterResource(R.drawable.sunset_missing), contentDescription, Modifier.size(48.dp))
        } else {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data(url.ifBlank { null })
                    .crossfade(true)
                    .build(),
                contentDescription = contentDescription,
                modifier = Modifier.fillMaxSize(),
                onError = { failed = true },
                contentScale = contentScale,
                alignment = alignment,
            )
        }
    }
}
