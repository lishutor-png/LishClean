package com.example.ui.components

import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.model.DuplicateItem
import com.example.model.FileCategory
import com.example.scanner.VideoThumbnailLoader
import com.example.ui.screens.getCategoryIcon

@Composable
fun DuplicateMediaThumbnail(
    item: DuplicateItem,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    targetWidthPx: Int = 240,
    showDurationBadge: Boolean = true,
    contentScale: ContentScale = ContentScale.Crop
) {
    val context = LocalContext.current
    val shape = RoundedCornerShape(10.dp)

    when (item.category) {
        FileCategory.IMAGES -> {
            if (item.contentUriString != null || item.file.exists()) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(item.contentUriString?.let { Uri.parse(it) } ?: item.file)
                        .crossfade(true)
                        .build(),
                    contentDescription = item.name,
                    contentScale = contentScale,
                    modifier = modifier
                        .size(size)
                        .clip(shape)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), shape)
                )
            } else {
                FallbackCategoryTile(item.category, modifier.size(size), shape)
            }
        }

        FileCategory.VIDEOS -> {
            val videoData by produceState<VideoThumbnailLoader.VideoPreviewData?>(
                initialValue = VideoThumbnailLoader.getCached(item.path, item.contentUriString, targetWidthPx),
                key1 = item.path,
                key2 = item.contentUriString
            ) {
                if (value == null) {
                    value = VideoThumbnailLoader.load(
                        context = context,
                        path = item.path,
                        contentUriString = item.contentUriString,
                        targetWidthPx = targetWidthPx
                    )
                }
            }

            Box(
                modifier = modifier
                    .size(size)
                    .clip(shape)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), shape),
                contentAlignment = Alignment.Center
            ) {
                val bmp = videoData?.bitmap
                if (bmp != null && !bmp.isRecycled) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Thumbnail video ${item.name}",
                        contentScale = contentScale,
                        modifier = Modifier.fillMaxSize()
                    )
                    // Subtle center play badge
                    Box(
                        modifier = Modifier
                            .size(if (size >= 80.dp) 40.dp else 22.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.55f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(if (size >= 80.dp) 24.dp else 14.dp)
                        )
                    }
                } else {
                    Icon(
                        imageVector = getCategoryIcon(FileCategory.VIDEOS),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                }

                val duration = videoData?.formattedDuration.orEmpty()
                if (showDurationBadge && duration.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(3.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color.Black.copy(alpha = 0.72f))
                            .padding(horizontal = 4.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = duration,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        else -> FallbackCategoryTile(item.category, modifier.size(size), shape)
    }
}

@Composable
private fun FallbackCategoryTile(
    category: FileCategory,
    modifier: Modifier,
    shape: RoundedCornerShape
) {
    Box(
        modifier = modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = getCategoryIcon(category),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp)
        )
    }
}
